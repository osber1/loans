package io.osvaldas.backoffice.domain.metrics;

import static io.osvaldas.api.loans.Status.OPEN;
import static org.springframework.transaction.event.TransactionPhase.AFTER_COMMIT;

import java.util.Locale;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.osvaldas.api.risk.validation.RiskRejectionReason;
import io.osvaldas.backoffice.domain.clients.ClientActivatedEvent;
import io.osvaldas.backoffice.domain.clients.ClientRegisteredEvent;
import io.osvaldas.backoffice.domain.loans.LoanEvaluatedEvent;
import io.osvaldas.backoffice.domain.loans.LoanRequestedEvent;
import io.osvaldas.backoffice.domain.postpones.LoanPostponedEvent;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
public class BusinessMetricsListener {

    private static final String OPENED = "opened";

    private static final String REJECTED = "rejected";

    private static final String NO_REASON = "none";

    private static final String UNKNOWN_REASON = "unknown";

    private final MeterRegistry registry;

    private final Counter clientsRegistered;

    private final Counter clientsActivated;

    private final Counter loansRequested;

    private final Counter loansPostponed;

    // Everything is registered up front, because Prometheus increase() misses the first event of a new series
    public BusinessMetricsListener(MeterRegistry registry) {
        this.registry = registry;
        clientsRegistered = registry.counter("clients.registered");
        clientsActivated = registry.counter("clients.activated");
        loansRequested = registry.counter("loans.requested");
        loansPostponed = registry.counter("loans.postponed");
        evaluatedCounter(OPENED, NO_REASON);
        evaluatedCounter(REJECTED, UNKNOWN_REASON);
        for (RiskRejectionReason reason : RiskRejectionReason.values()) {
            evaluatedCounter(REJECTED, rejectionTag(reason));
        }
        evaluationTimer(OPENED);
        evaluationTimer(REJECTED);
    }

    @TransactionalEventListener(phase = AFTER_COMMIT, fallbackExecution = true)
    public void onClientRegistered(ClientRegisteredEvent event) {
        recordSafely(clientsRegistered::increment);
    }

    @TransactionalEventListener(phase = AFTER_COMMIT, fallbackExecution = true)
    public void onClientActivated(ClientActivatedEvent event) {
        recordSafely(clientsActivated::increment);
    }

    @TransactionalEventListener(phase = AFTER_COMMIT, fallbackExecution = true)
    public void onLoanRequested(LoanRequestedEvent event) {
        recordSafely(loansRequested::increment);
    }

    // LoanService.validate has no transaction, so without the fallback this event would be dropped
    @TransactionalEventListener(phase = AFTER_COMMIT, fallbackExecution = true)
    public void onLoanEvaluated(LoanEvaluatedEvent event) {
        recordSafely(() -> {
            boolean opened = event.status() == OPEN;
            String outcome = opened ? OPENED : REJECTED;
            evaluatedCounter(outcome, opened ? NO_REASON : rejectionTag(event.reason())).increment();
            evaluationTimer(outcome).record(event.evaluationTime());
        });
    }

    @TransactionalEventListener(phase = AFTER_COMMIT, fallbackExecution = true)
    public void onLoanPostponed(LoanPostponedEvent event) {
        recordSafely(loansPostponed::increment);
    }

    private Counter evaluatedCounter(String outcome, String reason) {
        return registry.counter("loans.evaluated", "outcome", outcome, "reason", reason);
    }

    private Timer evaluationTimer(String outcome) {
        return registry.timer("loans.evaluation.time", "outcome", outcome);
    }

    private static String rejectionTag(RiskRejectionReason reason) {
        return reason == null ? UNKNOWN_REASON : reason.name().toLowerCase(Locale.ROOT);
    }

    private static void recordSafely(Runnable recording) {
        try {
            recording.run();
        } catch (RuntimeException e) {
            log.warn("Failed to record a business metric", e);
        }
    }

}
