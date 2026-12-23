package io.osvaldas.backoffice.domain.metrics

import static io.osvaldas.api.loans.Status.OPEN
import static io.osvaldas.api.loans.Status.REJECTED
import static io.osvaldas.api.risk.validation.RiskRejectionReason.AMOUNT_EXCEEDS
import static io.osvaldas.api.risk.validation.RiskRejectionReason.FORBIDDEN_TIME
import static io.osvaldas.api.risk.validation.RiskRejectionReason.LOAN_LIMIT_EXCEEDS
import static java.util.concurrent.TimeUnit.SECONDS

import java.time.Duration

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.Meter
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.osvaldas.backoffice.domain.clients.ClientActivatedEvent
import io.osvaldas.backoffice.domain.clients.ClientRegisteredEvent
import io.osvaldas.backoffice.domain.loans.LoanEvaluatedEvent
import io.osvaldas.backoffice.domain.loans.LoanRequestedEvent
import io.osvaldas.backoffice.domain.postpones.LoanPostponedEvent
import spock.lang.Specification
import spock.lang.Subject

class BusinessMetricsListenerSpec extends Specification {

    MeterRegistry registry = new SimpleMeterRegistry()

    @Subject
    BusinessMetricsListener listener = new BusinessMetricsListener(registry)

    void 'should register every valid tag combination at zero on startup'() {
        expect:
            registry.meters*.id.collect { id -> [id.name, id.tags.collectEntries { [it.key, it.value] }] } as Set == [
                ['clients.registered', [:]],
                ['clients.activated', [:]],
                ['loans.requested', [:]],
                ['loans.postponed', [:]],
                ['loans.evaluated', [outcome: 'opened', reason: 'none']],
                ['loans.evaluated', [outcome: 'rejected', reason: 'amount_exceeds']],
                ['loans.evaluated', [outcome: 'rejected', reason: 'forbidden_time']],
                ['loans.evaluated', [outcome: 'rejected', reason: 'loan_limit_exceeds']],
                ['loans.evaluated', [outcome: 'rejected', reason: 'unknown']],
                ['loans.evaluation.time', [outcome: 'opened']],
                ['loans.evaluation.time', [outcome: 'rejected']],
            ] as Set
        and:
            registry.meters.every { it.measure().every { measurement -> measurement.value == 0d } }
    }

    void 'should count #event.class.simpleName as #counter'() {
        when:
            listener."$handler"(event)
        then:
            registry.get(counter).counter().count() == 1d
        where:
            event                       | handler              || counter
            new ClientRegisteredEvent() | 'onClientRegistered' || 'clients.registered'
            new ClientActivatedEvent()  | 'onClientActivated'  || 'clients.activated'
            new LoanRequestedEvent()    | 'onLoanRequested'    || 'loans.requested'
            new LoanPostponedEvent()    | 'onLoanPostponed'    || 'loans.postponed'
    }

    void 'should count and time a loan evaluated as #status with reason #reason'() {
        given:
            int registeredMeters = registry.meters.size()
        when:
            listener.onLoanEvaluated(new LoanEvaluatedEvent(status, reason, Duration.ofSeconds(3)))
        then:
            registry.get('loans.evaluated').tags('outcome', outcome, 'reason', reasonTag).counter().count() == 1d
        and:
            Timer timer = registry.get('loans.evaluation.time').tag('outcome', outcome).timer()
            timer.count() == 1
            timer.totalTime(SECONDS) == 3d
        and:
            registry.meters.size() == registeredMeters
        where:
            status   | reason             || outcome    | reasonTag
            OPEN     | null               || 'opened'   | 'none'
            REJECTED | AMOUNT_EXCEEDS     || 'rejected' | 'amount_exceeds'
            REJECTED | FORBIDDEN_TIME     || 'rejected' | 'forbidden_time'
            REJECTED | LOAN_LIMIT_EXCEEDS || 'rejected' | 'loan_limit_exceeds'
            REJECTED | null               || 'rejected' | 'unknown'
    }

    void 'should not fail the request when counting fails in #handler'() {
        given:
            Counter brokenCounter = Mock()
            BusinessMetricsListener brokenListener = new BusinessMetricsListener(new SimpleMeterRegistry() {

                @Override
                protected Counter newCounter(Meter.Id id) {
                    brokenCounter
                }

            })
        when:
            brokenListener."$handler"(event)
        then:
            1 * brokenCounter.increment() >> { throw new IllegalStateException('registry is broken') }
        and:
            noExceptionThrown()
        where:
            handler              | event
            'onClientRegistered' | new ClientRegisteredEvent()
            'onClientActivated'  | new ClientActivatedEvent()
            'onLoanRequested'    | new LoanRequestedEvent()
            'onLoanPostponed'    | new LoanPostponedEvent()
            'onLoanEvaluated'    | new LoanEvaluatedEvent(OPEN, null, Duration.ZERO)
    }

}
