package com.howtosay.business.infrastructure.schedule;

import com.howtosay.business.modules.decision.infrastructure.client.GrpcDecisionGateway;
import com.howtosay.business.modules.room.domain.repository.RoomRepository;
import io.grpc.StatusRuntimeException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("'${agent.mode}' == 'grpc' && ${hts.decision.scheduler.enabled:true}")
public class HistoryCleanup {
    private static final Logger log = LoggerFactory.getLogger(HistoryCleanup.class);
    private final RoomRepository rooms;
    private final GrpcDecisionGateway gateway;
    private final ThreadPoolTaskExecutor executor;
    private final AtomicBoolean running = new AtomicBoolean();

    public HistoryCleanup(RoomRepository rooms, GrpcDecisionGateway gateway, ThreadPoolTaskExecutor decisionExecutor) {
        this.rooms = rooms;
        this.gateway = gateway;
        this.executor = decisionExecutor;
    }

    @Scheduled(fixedDelay = 2000)
    public void dispatch() {
        if (!running.compareAndSet(false, true)) return;
        try {
            executor.execute(() -> {
                try {
                    runOnce();
                } finally {
                    running.set(false);
                }
            });
        } catch (RejectedExecutionException busy) {
            running.set(false);
        }
    }

    public void runOnce() {
        for (String sessionId : rooms.pendingCleanup()) {
            try {
                gateway.clearHistory(sessionId);
                rooms.finishCleanup(sessionId);
            } catch (StatusRuntimeException unavailable) {
                log.warn("history cleanup deferred code={}", unavailable.getStatus().getCode());
            }
        }
    }
}
