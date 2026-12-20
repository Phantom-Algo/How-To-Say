import asyncio
import hmac
from collections import Counter
from time import monotonic

import grpc
from google.protobuf.empty_pb2 import Empty
from google.protobuf.json_format import MessageToDict, ParseDict, ParseError, SerializeToJsonError
from pydantic import ValidationError

from app.common.config import DEFAULT_DECISION_SECONDS
from app.generated import decision_pb2 as pb
from app.generated import decision_pb2_grpc
from app.infrastructure.stats import RunStats

from .engine import DecisionEngine, DecisionOutputError, RunUsage
from .history import History, InvalidParent
from .models import DecisionInput, Proposal


def decode_request(message: pb.DecisionRequest) -> DecisionInput:
    # proto3 omits default values. Empty entries must survive the transport.
    data = MessageToDict(
        message, preserving_proto_field_name=True, always_print_fields_with_no_presence=True
    )
    return DecisionInput.model_validate(data)


class DecisionService(decision_pb2_grpc.DecisionServiceServicer):
    def __init__(
        self,
        token: str,
        engine: DecisionEngine,
        stats: RunStats,
        history: History | None = None,
        decision_seconds: int = DEFAULT_DECISION_SECONDS,
    ):
        self.authorization = "Bearer " + token
        self.engine = engine
        self.stats = stats
        self.history = history
        self.decision_seconds = decision_seconds
        self.active: Counter[str] = Counter()

    async def authenticate(self, context: grpc.aio.ServicerContext):
        credentials = [v for k, v in context.invocation_metadata() if k == "authorization"]
        if len(credentials) != 1 or not hmac.compare_digest(credentials[0], self.authorization):
            await context.abort(grpc.StatusCode.UNAUTHENTICATED, "authentication failed")

    async def ClearHistory(
        self, request: pb.ClearHistoryRequest, context: grpc.aio.ServicerContext
    ):
        await self.authenticate(context)
        session_id = request.session_id
        if not session_id.strip() or len(session_id) > 64:
            await context.abort(grpc.StatusCode.INVALID_ARGUMENT, "invalid session")
        if self.history is None or self.active[session_id]:
            await context.abort(grpc.StatusCode.UNAVAILABLE, "history unavailable or busy")
        try:
            await self.history.clear(session_id)
        except Exception:  # noqa: BLE001
            await context.abort(grpc.StatusCode.UNAVAILABLE, "history cleanup failed")
        return Empty()

    async def Decide(self, request: pb.DecisionRequest, context: grpc.aio.ServicerContext):
        started = monotonic()
        await self.authenticate(context)
        try:
            decision = decode_request(request)
        except (ValueError, OverflowError, SerializeToJsonError):
            await context.abort(grpc.StatusCode.INVALID_ARGUMENT, "invalid decision input")

        usage = RunUsage()
        code = grpc.StatusCode.UNAVAILABLE
        remaining = context.time_remaining()
        budget = self.decision_seconds - (monotonic() - started)
        if remaining is not None:
            budget = min(budget, remaining)
        self.active[decision.session_id] += 1
        try:
            if budget <= 0:
                raise TimeoutError
            async with asyncio.timeout(budget):
                output = await self.engine.decide(decision, usage)
                proposal = Proposal.model_validate(output)
                result = pb.DecisionResult(job_id=decision.job_id)
                ParseDict(proposal.model_dump(mode="json"), result.proposal)
                code = grpc.StatusCode.OK
                return result
        except asyncio.CancelledError:
            code = grpc.StatusCode.CANCELLED
            raise
        except InvalidParent:
            code = grpc.StatusCode.INVALID_ARGUMENT
        except TimeoutError:
            code = grpc.StatusCode.DEADLINE_EXCEEDED
        except (ValidationError, ParseError, DecisionOutputError):
            code = grpc.StatusCode.DATA_LOSS
        except Exception:  # noqa: BLE001 - isolate external failures without logging payloads
            # Never forward provider text, URLs, validation inputs or metadata.
            code = grpc.StatusCode.UNAVAILABLE
        finally:
            self.active[decision.session_id] -= 1
            if not self.active[decision.session_id]:
                del self.active[decision.session_id]
            self.stats.record(
                decision.job_id, code.name, int((monotonic() - started) * 1000), usage
            )
        await context.abort(code, "decision failed")
