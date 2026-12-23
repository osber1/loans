package io.osvaldas.backoffice.domain.metrics

import static com.github.tomakehurst.wiremock.client.WireMock.okJson
import static com.github.tomakehurst.wiremock.client.WireMock.post
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import static io.osvaldas.api.clients.Status.REGISTERED
import static io.osvaldas.api.loans.Status.NOT_EVALUATED
import static io.osvaldas.api.loans.Status.OPEN
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

import java.time.ZonedDateTime

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.orm.ObjectOptimisticLockingFailureException
import org.springframework.transaction.support.TransactionTemplate

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import io.osvaldas.api.exceptions.ValidationRuleException
import io.osvaldas.api.loans.Status
import io.osvaldas.api.risk.validation.RiskRejectionReason
import io.osvaldas.api.risk.validation.RiskValidationResponse
import io.osvaldas.backoffice.domain.clients.ActivationTokens
import io.osvaldas.backoffice.domain.clients.ClientService
import io.osvaldas.backoffice.domain.loans.LoanService
import io.osvaldas.backoffice.domain.postpones.PostponeService
import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec
import io.osvaldas.backoffice.repositories.entities.Client
import io.osvaldas.backoffice.repositories.entities.Loan

class BusinessMetricsIntegrationSpec extends AbstractControllerSpec {

    static final String TOKEN = 'activation-token'

    @Autowired
    MeterRegistry registry

    @Autowired
    TransactionTemplate transactionTemplate

    @Autowired
    ClientService clientService

    @Autowired
    LoanService loanService

    @Autowired
    PostponeService postponeService

    void 'should count #counter only when the transaction commits'() {
        given:
            Closure<?> action = "$prepare"()
            Map<List<?>, Double> before = counts()
        when:
            transactionTemplate.executeWithoutResult { transaction ->
                action()
                transaction.setRollbackOnly()
            }
        then:
            increasesSince(before) == [:]
        when:
            action()
        then:
            increasesSince(before) == [([counter, [:]]): 1d]
        where:
            counter              | prepare
            'clients.registered' | 'registration'
            'clients.activated'  | 'activation'
            'loans.requested'    | 'loanRequest'
            'loans.postponed'    | 'postpone'
    }

    void 'should count an opened loan'() {
        given:
            Loan notEvaluated = saveLoan(NOT_EVALUATED)
            riskCheckerAnswers(RiskValidationResponse.passed())
            Map<List<?>, Double> before = counts()
        when:
            loanService.validate(notEvaluated, CLIENT_ID)
        then:
            increasesSince(before) == [(['loans.evaluated', [outcome: 'opened', reason: 'none']]): 1d]
    }

    void 'should count a rejected loan with its reason'() {
        given:
            Loan notEvaluated = saveLoan(NOT_EVALUATED)
            riskCheckerAnswers(RiskValidationResponse.rejected(RiskRejectionReason.AMOUNT_EXCEEDS, 'Rejected.'))
            Map<List<?>, Double> before = counts()
        when:
            loanService.validate(notEvaluated, CLIENT_ID)
        then:
            thrown(ValidationRuleException)
        and:
            increasesSince(before) == [(['loans.evaluated', [outcome: 'rejected', reason: 'amount_exceeds']]): 1d]
    }

    void 'should not count an evaluation that loses to a concurrent one'() {
        given:
            long loanId = saveLoan(NOT_EVALUATED).id
            Loan staleCopy = loanRepository.findById(loanId).get()
            riskCheckerAnswers(RiskValidationResponse.passed())
            loanService.validate(loanRepository.findById(loanId).get(), CLIENT_ID)
            Map<List<?>, Double> before = counts()
        when:
            loanService.validate(staleCopy, CLIENT_ID)
        then:
            thrown(ObjectOptimisticLockingFailureException)
        and:
            increasesSince(before) == [:]
    }

    void 'should publish response time buckets'() {
        given:
            mockMvc.perform(get('/api/v1/loans').param('clientId', CLIENT_ID))
        when:
            String metrics = mockMvc.perform(get('/actuator/prometheus')).andReturn().response.contentAsString
        then:
            metrics =~ /http_server_requests_seconds_bucket\{.*uri="\/api\/v1\/loans".*le="10.0"/
    }

    Closure<?> registration() {
        return { clientService.registerClient(buildClient('', [] as Set, REGISTERED)) }
    }

    Closure<?> activation() {
        clientRepository.save(registeredClientWithId.tap {
            activationTokenHash = ActivationTokens.hash(TOKEN)
            activationTokenExpiresAt = ZonedDateTime.parse('2021-10-13T10:10:10Z')
        })
        return { clientService.activateClient(CLIENT_ID, TOKEN) }
    }

    Closure<?> loanRequest() {
        clientRepository.save(activeClientWithId)
        return { loanService.addLoan(buildLoanWithoutId(100.0, NOT_EVALUATED), CLIENT_ID, null) }
    }

    Closure<?> postpone() {
        long loanId = saveLoan(OPEN).id
        return { postponeService.postponeLoan(loanId, null) }
    }

    private Loan saveLoan(Status status) {
        Client savedClient = clientRepository.save(activeClientWithId)
        loanRepository.save(buildLoanWithoutId(100.0, status).tap {
            client = savedClient
        })
    }

    private void riskCheckerAnswers(RiskValidationResponse response) {
        wireMock.stubFor(post(urlPathEqualTo('/api/v1/validation'))
            .willReturn(okJson(objectMapper.writeValueAsString(response))))
    }

    private Map<List<?>, Double> counts() {
        registry.meters
            .findAll { it instanceof Counter && it.id.name ==~ /(clients|loans)\..*/ }
            .collectEntries { Counter counter ->
                [([counter.id.name, counter.id.tags.collectEntries { [it.key, it.value] }]): counter.count()]
            }
    }

    private Map<List<?>, Double> increasesSince(Map<List<?>, Double> before) {
        counts()
            .collectEntries { id, count -> [(id): count - before.getOrDefault(id, 0d)] }
            .findAll { it.value != 0d }
    }

}
