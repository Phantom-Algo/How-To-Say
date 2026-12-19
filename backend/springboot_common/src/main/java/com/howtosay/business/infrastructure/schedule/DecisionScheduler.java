package com.howtosay.business.infrastructure.schedule;

import com.howtosay.business.infrastructure.db.DatabaseClock;
import com.howtosay.business.modules.decision.app.cmd.DecisionJobService;
import com.howtosay.business.modules.decision.infrastructure.client.DecisionWorker;
import com.howtosay.business.modules.round.app.cmd.RoundCommandService;
import com.howtosay.business.modules.round.domain.repository.RoundDeadlinePort;
import com.howtosay.business.modules.round.domain.value.DueRound;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "hts.decision.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class DecisionScheduler {
    private static final Logger log = LoggerFactory.getLogger(DecisionScheduler.class);
    private static final int MAX_DISPATCH_PER_TICK = 4;

    private final RoundDeadlinePort deadlines;
    private final RoundCommandService rounds;
    private final DecisionJobService jobs;
    private final DecisionWorker worker;
    private final ThreadPoolTaskExecutor executor;
    private final DatabaseClock clock;

    public DecisionScheduler(RoundDeadlinePort deadlines, RoundCommandService rounds,
                             DecisionJobService jobs, DecisionWorker worker,
                             ThreadPoolTaskExecutor decisionExecutor, DatabaseClock clock) {
        this.deadlines = deadlines;
        this.rounds = rounds;
        this.jobs = jobs;
        this.worker = worker;
        this.executor = decisionExecutor;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 1000)
    public void scanDeadlines() {
        try {
            List<DueRound> due = deadlines.findDue(clock.now());
            for (DueRound round : due) {
                try {
                    rounds.closeIfDue(round.roomId(), round.roundId());
                } catch (RuntimeException error) {
                    log.warn("deadline close failed roomId={} roundId={} type={}",
                            round.roomId(), round.roundId(), error.getClass().getSimpleName());
                }
            }
        } catch (RuntimeException error) {
            log.warn("deadline scan failed type={}", error.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelay = 1000)
    public void expireLeases() {
        try {
            jobs.expireLeases();
        } catch (RuntimeException error) {
            log.warn("lease expiry failed type={}", error.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelay = 1000)
    public void dispatch() {
        for (int i = 0; i < MAX_DISPATCH_PER_TICK; i++) {
            try {
                executor.execute(worker::runOnce);
            } catch (RejectedExecutionException rejected) {
                return;
            }
        }
    }
}
