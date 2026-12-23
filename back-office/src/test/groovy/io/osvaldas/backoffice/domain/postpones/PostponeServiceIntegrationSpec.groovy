package io.osvaldas.backoffice.domain.postpones

import static io.osvaldas.api.loans.Status.CLOSED
import static java.util.concurrent.TimeUnit.SECONDS
import static org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED

import java.time.Clock
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

import org.spockframework.spring.SpringBean
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.transaction.annotation.Transactional

import io.osvaldas.backoffice.PublishedEvents
import io.osvaldas.backoffice.domain.clients.ClientService
import io.osvaldas.backoffice.domain.loans.LoanService
import io.osvaldas.backoffice.domain.loans.RiskCheckerClient
import io.osvaldas.backoffice.domain.logins.LoginService
import io.osvaldas.backoffice.domain.notifications.NotificationOutboxService
import io.osvaldas.backoffice.infra.configuration.PropertiesConfig
import io.osvaldas.backoffice.repositories.AbstractDatabaseSpec
import io.osvaldas.backoffice.repositories.LoanRepository
import io.osvaldas.backoffice.repositories.entities.LoanPostpone
import spock.lang.Rollup
import spock.lang.Subject

@Import([PostponeService, LoanService, ClientService, PublishedEvents])
@Transactional(propagation = NOT_SUPPORTED)
class PostponeServiceIntegrationSpec extends AbstractDatabaseSpec {

    static final int PARALLEL_REQUESTS = 2

    @SpringBean
    Clock clock = Stub()

    @SpringBean
    PropertiesConfig config = Stub {
        interestIncrementFactor >> 1.5
        postponeDays >> 7
    }

    @SpringBean
    RiskCheckerClient riskCheckerClient = Stub()

    @SpringBean
    NotificationOutboxService notificationOutbox = Stub()

    @SpringBean
    LoginService loginService = Stub()

    @Subject
    @Autowired
    PostponeService postponeService

    @Autowired
    LoanRepository loanRepository

    @Autowired
    PublishedEvents published

    ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_REQUESTS)

    long loanId

    void setup() {
        published.events.clear()
        loanId = loanRepository.save(loan.tap { returnDate = DATE.plusMonths(10) }).id
    }

    void cleanup() {
        executor.shutdownNow()
        loanRepository.deleteAll()
    }

    void 'should answer a repeated key with its first postpone'() {
        when:
            List<LoanPostpone> answers = ['a', 'b', 'a'].collect { postponeService.postponeLoan(loanId, it) }
        then:
            answers*.id == [answers[0].id, answers[1].id, answers[0].id]
            answers*.interestRate == [15.00, 22.50, 15.00]
            answers[2].returnDate.toInstant() == answers[0].returnDate.toInstant()
        and:
            savedInterestRates() == [15.00, 22.50] as Set
            published.events.size() == 2
    }

    void 'should answer a repeated key with its first postpone when the loan is closed since'() {
        given:
            long firstId = postponeService.postponeLoan(loanId, 'a').id
            loanRepository.save(loanRepository.findWithPostponesById(loanId).get().tap { status = CLOSED })
        expect:
            postponeService.postponeLoan(loanId, 'a').id == firstId
            savedInterestRates() == [15.00] as Set
    }

    @Rollup
    void 'should postpone once when the same key is sent twice at the same moment'() {
        given:
            CountDownLatch start = new CountDownLatch(1)
        when:
            List<Future<Long>> requests = (1..PARALLEL_REQUESTS).collect {
                executor.submit({
                    start.await()
                    postponeService.postponeLoan(loanId, 'a').id
                } as Callable<Long>)
            }
            start.countDown()
        then:
            requests*.get(30, SECONDS).toSet().size() == 1
        and:
            savedInterestRates() == [15.00] as Set
            published.events == [new LoanPostponedEvent()]
        where:
            attempt << (1..10)
    }

    private Set<BigDecimal> savedInterestRates() {
        loanRepository.findWithPostponesById(loanId).get().loanPostpones*.interestRate as Set
    }

}
