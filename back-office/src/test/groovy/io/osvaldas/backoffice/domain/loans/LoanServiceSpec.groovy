package io.osvaldas.backoffice.domain.loans

import static io.osvaldas.api.loans.Status.NOT_EVALUATED
import static io.osvaldas.api.loans.Status.OPEN
import static io.osvaldas.api.loans.Status.REJECTED
import static java.util.Optional.of
import static org.springframework.http.HttpStatus.BAD_REQUEST
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE

import java.time.Clock
import java.time.Duration

import org.springframework.cache.Cache
import org.springframework.cache.CacheManager
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.domain.Specification
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClientException

import io.osvaldas.api.exceptions.ValidationRuleException
import io.osvaldas.api.risk.validation.RiskValidationRequest
import io.osvaldas.api.risk.validation.RiskRejectionReason
import io.osvaldas.api.risk.validation.RiskValidationResponse
import io.osvaldas.backoffice.AbstractSpec
import io.osvaldas.backoffice.domain.clients.ClientService
import io.osvaldas.backoffice.infra.configuration.PropertiesConfig
import io.osvaldas.backoffice.repositories.LoanRepository
import io.osvaldas.backoffice.repositories.entities.Loan
import spock.lang.Subject

class LoanServiceSpec extends AbstractSpec {

    ClientService clientService = Stub()

    Clock clock = Clock.fixed(DATE.toInstant(), DATE.zone)

    PropertiesConfig config = Stub()

    RiskCheckerClient riskCheckerClient = Mock()

    Cache loanResponseCache = Mock()

    CacheManager cacheManager = Stub {
        getCache('LoanResponse') >> loanResponseCache
    }

    LoanRepository loanRepository = Mock()

    ApplicationEventPublisher eventPublisher = Mock()

    @Subject
    LoanService loanService = new LoanService(clientService, loanRepository, config, clock, riskCheckerClient,
        cacheManager, eventPublisher)

    void setup() {
        loan.status = NOT_EVALUATED
    }

    void 'should reject the loan when the risk checker rejects it with reason #reason'() {
        given:
            riskCheckerClient.validate(_ as RiskValidationRequest)
                >> new RiskValidationResponse(false, reason, 'Rejected.')
        when:
            loanService.validate(loan, CLIENT_ID)
        then:
            ValidationRuleException e = thrown()
            e.reason == reason
            e.message == 'Rejected.'
        and:
            loan.status == REJECTED
        where:
            reason << [RiskRejectionReason.AMOUNT_EXCEEDS, null]
    }

    void 'should publish how long the evaluation took once the decision is stored'() {
        given:
            loan.createdAt = DATE.minusSeconds(3)
            riskCheckerClient.validate(_ as RiskValidationRequest) >> RiskValidationResponse.passed()
        when:
            loanService.validate(loan, CLIENT_ID)
        then:
            1 * loanRepository.save(loan) >> loan
        then:
            1 * eventPublisher.publishEvent(new LoanEvaluatedEvent(OPEN, null, Duration.ofSeconds(3)))
    }

    void 'should use the current time when the loan has no creation time yet'() {
        when:
            loanService.validate(loan, CLIENT_ID)
        then:
            1 * loanRepository.count(_ as Specification) >> 3L
            1 * riskCheckerClient.validate(new RiskValidationRequest(LOAN_ID, CLIENT_ID, loan.amount, 3L, DATE))
                >> RiskValidationResponse.passed()
    }

    void 'should report an unavailable risk checker for #failure.class.simpleName'() {
        given:
            riskCheckerClient.validate(_ as RiskValidationRequest) >> { throw failure }
        when:
            loanService.validate(loan, CLIENT_ID)
        then:
            RiskCheckerUnavailableException e = thrown()
            e.cause.is(failure)
        and:
            loan.status == NOT_EVALUATED
        where:
            failure << [new ResourceAccessException('failed'), new HttpServerErrorException(SERVICE_UNAVAILABLE)]
    }

    void 'should keep the loan and pass on the failure on #failure.class.simpleName'() {
        given:
            riskCheckerClient.validate(_ as RiskValidationRequest) >> { throw failure }
        when:
            loanService.validate(loan, CLIENT_ID)
        then:
            RestClientException e = thrown()
            e.is(failure)
        and:
            loan.status == NOT_EVALUATED
        and:
            1 * loanResponseCache.evict(LOAN_ID)
        where:
            failure << [new HttpClientErrorException(BAD_REQUEST), new RestClientException('failed')]
    }

    void 'should not pass on what an unreadable answer of the risk checker contains'() {
        given:
            riskCheckerClient.validate(_ as RiskValidationRequest)
                >> { throw new RestClientException('failed', new IllegalStateException('answer')) }
        when:
            loanService.validate(loan, CLIENT_ID)
        then:
            RestClientException e = thrown()
            e.message == 'IllegalStateException'
            e.cause == null
    }

    void 'should return loans created before the given age'() {
        when:
            List<Loan> loans = loanService.getLoansByStatusOlderThan(NOT_EVALUATED, Duration.ofMinutes(5), 7L, 50)
        then:
            1 * loanRepository.findBatchWithClient(NOT_EVALUATED, DATE.minusMinutes(5), 7L, Limit.of(50)) >> [loan]
        and:
            loans == [loan]
    }

}
