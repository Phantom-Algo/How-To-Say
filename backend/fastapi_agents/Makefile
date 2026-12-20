PY := .venv/bin/python

.PHONY: setup proto test run trial migrate db-check
setup:
	uv sync --locked
	$(MAKE) proto

proto:
	mkdir -p app/generated
	$(PY) -m grpc_tools.protoc -Iapp/generated=../../docs/infra --python_out=. --pyi_out=. --grpc_python_out=. ../../docs/infra/decision.proto

test: proto
	$(PY) -m pytest -q

migrate:
	$(PY) -m alembic upgrade head

db-check:
	$(PY) -m alembic current --check-heads
	$(PY) -m alembic check

run: proto
	$(PY) -m uvicorn app.main:create_app --factory --host 127.0.0.1 --port 8100 --workers 1 --no-access-log

trial:
	$(PY) -m uvicorn trial.server:create_trial --factory --host 127.0.0.1 --port 8110 --no-access-log
