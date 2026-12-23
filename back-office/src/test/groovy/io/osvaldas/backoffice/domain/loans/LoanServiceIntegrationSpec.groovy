package io.osvaldas.backoffice.domain.loans

import static io.osvaldas.api.clients.Status.ACTIVE
import static io.osvaldas.api.loans.Status.CLOSED
import static io.osvaldas.api.loans.Status.NOT_EVALUATED
import static io.osvaldas.api.loans.Status.OPEN
import static io.osvaldas.api.loans.Status.REJECTED
import static io.osvaldas.api.util.ExceptionMessages.LOAN_LIMIT_EXCEEDS
import static java.time.ZoneOffset.UTC
import static java.util.concurrent.TimeUnit.SECONDS
import static org.springframework.http.HttpStatus.ACCEPTED
import static org.springframework.http.HttpStatus.OK
import static org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT
import static org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED

import java.sql.Timestamp
import java.time.Clock
import java.time.ZonedDateTime
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeoutException

import org.spockframework.spring.SpringBean
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.orm.ObjectOptimisticLockingFailureException
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.ResourceAccessException

import io.osvaldas.api.exceptions.ApiRequestException
import io.osvaldas.api.exceptions.RequestChangedException
import io.osvaldas.api.exceptions.ValidationRuleException
import io.osvaldas.api.loans.LoanRequest
import io.osvaldas.api.loans.LoanResponse
import io.osvaldas.api.loans.Status
import io.osvaldas.api.risk.validation.RiskValidationRequest
import io.osvaldas.api.risk.validation.RiskRejectionReason
import io.osvaldas.api.risk.validation.RiskValidationResponse
import io.osvaldas.backoffice.PublishedEvents
import io.osvaldas.backoffice.domain.clients.ClientService
import io.osvaldas.backoffice.domain.logins.LoginService
import io.osvaldas.backoffice.domain.notifications.NotificationOutboxService
import io.osvaldas.backoffice.infra.configuration.PropertiesConfig
import io.osvaldas.backoffice.infra.rest.loans.LoanTaker
import io.osvaldas.backoffice.repositories.AbstractDatabaseSpec
import io.osvaldas.backoffice.repositories.ClientRepository
import io.osvaldas.backoffice.repositories.LoanRepository
import io.osvaldas.backoffice.repositories.entities.Client
import io.osvaldas.backoffice.repositories.entities.Loan
import io.osvaldas.backoffice.repositories.mapper.LoanMapperImpl
import spock.lang.Rollup
import spock.lang.Subject

@Import([LoanService, ClientService, LoanTaker, LoanMapperImpl, PublishedEvents])
@Transactional(propagation = NOT_SUPPORTED)
class LoanServiceIntegrationSpec extends AbstractDatabaseSpec {

    static final int LOAN_LIMIT = 2

    static final int PARALLEL_REQUESTS = 6

    static final String KEY = 'key'

    static final LoanRequest REQUEST = new LoanRequest(50.50, 12)

    static final ZonedDateTime NOON = ZonedDateTime.parse('2022-03-15T12:00:00Z')

    static final String VILNIUS_MORNING = '2022-07-15T08:00:00+03:00[Europe/Vilnius]'

    static final List<String> UTC_LOANS =
        ['2022-03-13T23:59:59Z', '2022-03-14T00:00:00Z', '2022-03-14T23:59:59Z', '2022-03-15T00:00:00Z']

    static final List<String> ZONE_LOANS = ['2022-07-14T20:59:59Z', '2022-07-14T21:00:00Z', '2022-07-15T21:00:00Z']

    @SpringBean
    Clock clock = Stub()

    @SpringBean
    PropertiesConfig config = Stub {
        interestRate >> 10.0
    }

    @SpringBean
    RiskCheckerClient riskCheckerClient = Mock()

    @SpringBean
    NotificationOutboxService notificationOutbox = Mock()

    @SpringBean
    LoginService loginService = Mock()

    @Subject
    @Autowired
    LoanService loanService

    @Autowired
    LoanTaker loanTaker

    @Autowired
    PublishedEvents published

    @Autowired
    ClientRepository clientRepository

    @Autowired
    LoanRepository loanRepository

    @Autowired
    JdbcTemplate jdbcTemplate

    @Autowired
    TransactionTemplate transactionTemplate

    ZonedDateTime today = ZonedDateTime.now(UTC)

    RiskValidationRequest sentRequest

    ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_REQUESTS)

    void setup() {
        published.events.clear()
    }

    void cleanup() {
        executor.shutdownNow()
        loanRepository.deleteAll()
        clientRepository.deleteAll()
    }

    void 'should count only active loans of the client taken before the evaluated loan'() {
        given:
            stopClockAt(NOON.plusHours(1))
            Client owner = clientRepository.save(client)
            Client otherClient = clientRepository.save(buildOtherClient())
            [OPEN, NOT_EVALUATED, REJECTED, CLOSED].each { saveLoan(owner, it) }
            saveLoan(otherClient, OPEN)
            Loan evaluatedLoan = saveLoan(owner, NOT_EVALUATED)
            saveLoan(owner, OPEN)
        when:
            loanService.validate(evaluatedLoan, VALID_CLIENT_ID)
        then:
            1 * riskCheckerClient.validate(_ as RiskValidationRequest) >> { RiskValidationRequest request ->
                sentRequest = request
                passedValidation()
            }
        and:
            sentRequest.loansTakenToday() == 2
    }

    void 'should count loans of the business day of the request when it is #description'() {
        given:
            stopClockAt(ZonedDateTime.parse(evaluatedAt))
            Client owner = clientRepository.save(client)
            otherLoans.each { saveLoan(owner, OPEN, ZonedDateTime.parse(it)) }
            Loan evaluatedLoan = saveLoan(owner, NOT_EVALUATED, ZonedDateTime.parse(requestedAt))
        when:
            loanService.validate(evaluatedLoan, VALID_CLIENT_ID)
        then:
            1 * riskCheckerClient.validate(_ as RiskValidationRequest) >> { RiskValidationRequest request ->
                sentRequest = request
                passedValidation()
            }
        and:
            sentRequest.loansTakenToday() == count
            sentRequest.requestedAt().toInstant() == ZonedDateTime.parse(requestedAt).toInstant()
        where:
            description                | requestedAt            | evaluatedAt            | otherLoans || count
            'evaluated after midnight' | '2022-03-14T23:58:00Z' | '2022-03-15T00:10:00Z' | UTC_LOANS  || 2
            'made ahead of UTC'        | '2022-07-14T22:30:00Z' | VILNIUS_MORNING        | ZONE_LOANS || 1
    }

    void 'should not overwrite a loan that was evaluated by someone else in the meantime'() {
        given:
            stopClockAt(NOON)
            riskCheckerClient.validate(_ as RiskValidationRequest) >> passedValidation()
            Client owner = clientRepository.save(client)
            Long loanId = saveLoan(owner, NOT_EVALUATED).id
            Loan firstCopy = loanRepository.findById(loanId).get()
            Loan secondCopy = loanRepository.findById(loanId).get()
        when:
            loanService.validate(firstCopy, VALID_CLIENT_ID)
            loanService.validate(secondCopy, VALID_CLIENT_ID)
        then:
            thrown(ObjectOptimisticLockingFailureException)
        and:
            loanRepository.findById(loanId).get().status == OPEN
    }

    void 'should make parallel loan request of the same client wait until earlier one is committed'() {
        given:
            CountDownLatch firstLoanLocked = new CountDownLatch(1)
            CountDownLatch firstLoanReleased = new CountDownLatch(1)
            clock.instant() >> {
                firstLoanLocked.countDown()
                firstLoanReleased.await(10, SECONDS)
                today.toInstant()
            } >> today.toInstant()
            clock.zone >> today.zone
            clientRepository.save(client)
        when:
            Future<Loan> firstLoan = executor.submit({ takeLoan() } as Callable<Loan>)
            firstLoanLocked.await(10, SECONDS)
            Future<Loan> secondLoan = executor.submit({ takeLoan() } as Callable<Loan>)
            secondLoan.get(1, SECONDS)
        then:
            thrown(TimeoutException)
        when:
            firstLoanReleased.countDown()
        then:
            firstLoan.get(10, SECONDS).id < secondLoan.get(10, SECONDS).id
    }

    @Rollup
    void 'should open no more loans than daily limit when same client requests them in parallel'() {
        given:
            stopClockAt(today)
            riskCheckerClient.validate(_ as RiskValidationRequest) >> { RiskValidationRequest request ->
                checkLoanLimit(request)
            }
            clientRepository.save(client)
            CountDownLatch start = new CountDownLatch(1)
        when:
            List<Future<Status>> requests = (1..PARALLEL_REQUESTS).collect {
                executor.submit({
                    start.await()
                    takeAndValidateLoan()
                } as Callable<Status>)
            }
            start.countDown()
        then:
            requests*.get(30, SECONDS).count(OPEN) == LOAN_LIMIT
        and:
            loanRepository.findAll()*.status.count(OPEN) == LOAN_LIMIT
        where:
            attempt << (1..10)
    }

    void 'should answer #answer with the first loan when it is #status and the request is repeated'() {
        given:
            stopClockAt(NOON)
            clientRepository.save(client)
        when:
            LoanResponse first = loanTaker.takeLoan(VALID_CLIENT_ID, REQUEST, KEY).body
            changeStatus(first.id(), status)
            ResponseEntity<LoanResponse> repeated =
                loanTaker.takeLoan(VALID_CLIENT_ID, new LoanRequest(50.5, 12), KEY)
        then:
            1 * riskCheckerClient.validate(_ as RiskValidationRequest) >> { riskAnswer() }
        and:
            repeated.statusCode == answer
            repeated.body.id() == first.id()
            repeated.body.status() == status
        and:
            loanRepository.count() == 1
            published.events == [new LoanRequestedEvent()]
        where:
            status        | riskAnswer                                      || answer
            OPEN          | { passedValidation() }                          || OK
            CLOSED        | { passedValidation() }                          || OK
            NOT_EVALUATED | { throw new ResourceAccessException('failed') } || ACCEPTED
    }

    void 'should accept a repeated request while the first one waits for the risk checker'() {
        given:
            stopClockAt(NOON)
            clientRepository.save(client)
            ResponseEntity<LoanResponse> repeated = null
        when:
            ResponseEntity<LoanResponse> first = loanTaker.takeLoan(VALID_CLIENT_ID, REQUEST, KEY)
        then:
            1 * riskCheckerClient.validate(_ as RiskValidationRequest) >> {
                repeated = loanTaker.takeLoan(VALID_CLIENT_ID, REQUEST, KEY)
                passedValidation()
            }
        and:
            first.statusCode == OK
            repeated.statusCode == ACCEPTED
            repeated.body.id() == first.body.id()
    }

    void 'should refuse a repeated request with the reason of the first time'() {
        given:
            stopClockAt(NOON)
            clientRepository.save(client)
        when:
            List<ApiRequestException> refusals = (1..2).collect { refusalOf(REQUEST) }
        then:
            1 * riskCheckerClient.validate(_ as RiskValidationRequest)
                >> RiskValidationResponse.rejected(RiskRejectionReason.LOAN_LIMIT_EXCEEDS, LOAN_LIMIT_EXCEEDS)
        and:
            refusals*.message == [LOAN_LIMIT_EXCEEDS] * 2
            refusals[1].httpStatus == refusals[0].httpStatus
        and:
            loanRepository.findAll()*.status == [REJECTED]
    }

    void 'should refuse a used key for #amount and #term months'() {
        given:
            stopClockAt(NOON)
            clientRepository.save(client)
        when:
            loanTaker.takeLoan(VALID_CLIENT_ID, new LoanRequest(50.0, 12), KEY)
            loanTaker.takeLoan(VALID_CLIENT_ID, new LoanRequest(amount, term), KEY)
        then:
            1 * riskCheckerClient.validate(_ as RiskValidationRequest) >> passedValidation()
        and:
            RequestChangedException e = thrown()
            e.httpStatus == UNPROCESSABLE_CONTENT
            e.message == 'You already sent this request with another amount or term. Check your loans first.'
        and:
            loanRepository.count() == 1
        where:
            amount | term
            60.0   | 12
            50.0   | 6
    }

    void 'should give every client an own loan for the same key'() {
        given:
            stopClockAt(NOON)
            clientRepository.saveAll([client, buildOtherClient()])
        when:
            List<LoanResponse> loans = [VALID_CLIENT_ID, INVALID_CLIENT_ID].collect {
                loanTaker.takeLoan(it, REQUEST, KEY).body
            }
        then:
            2 * riskCheckerClient.validate(_ as RiskValidationRequest) >> passedValidation()
        and:
            loans*.id().toSet().size() == 2
            loanRepository.findAllWithPostponesByClientId(INVALID_CLIENT_ID)*.id == [loans[1].id()]
    }

    void 'should give a new loan for every request without a key'() {
        given:
            stopClockAt(NOON)
            clientRepository.save(client)
        when:
            List<LoanResponse> loans = [KEY, null, null].collect {
                loanTaker.takeLoan(VALID_CLIENT_ID, REQUEST, it).body
            }
        then:
            3 * riskCheckerClient.validate(_ as RiskValidationRequest) >> passedValidation()
        and:
            loans*.id().toSet().size() == 3
            loanRepository.count() == 3
    }

    @Rollup
    void 'should give one loan when the same key is sent twice at the same moment'() {
        given:
            stopClockAt(NOON)
            riskCheckerClient.validate(_ as RiskValidationRequest) >> passedValidation()
            clientRepository.save(client)
            CountDownLatch start = new CountDownLatch(1)
        when:
            List<Future<Long>> requests = (1..2).collect {
                executor.submit({
                    start.await()
                    loanTaker.takeLoan(VALID_CLIENT_ID, REQUEST, KEY).body.id()
                } as Callable<Long>)
            }
            start.countDown()
        then:
            requests*.get(30, SECONDS).toSet() == loanRepository.findAll()*.id as Set
        and:
            loanRepository.count() == 1
            published.events == [new LoanRequestedEvent()]
        where:
            attempt << (1..10)
    }

    private void stopClockAt(ZonedDateTime time) {
        clock.instant() >> time.toInstant()
        clock.zone >> time.zone
    }

    private Loan takeLoan() {
        loanService.addLoan(new Loan().tap {
            amount = 100.00
            termInMonths = 12
        }, VALID_CLIENT_ID, null).loan()
    }

    private ApiRequestException refusalOf(LoanRequest request) {
        try {
            loanTaker.takeLoan(VALID_CLIENT_ID, request, KEY)
            null
        } catch (ApiRequestException e) {
            e
        }
    }

    private void changeStatus(long loanId, Status newStatus) {
        loanRepository.save(loanRepository.findWithPostponesById(loanId).get().tap { status = newStatus })
    }

    private Status takeAndValidateLoan() {
        Loan loan = takeLoan()
        try {
            loanService.validate(loan, VALID_CLIENT_ID)
        } catch (ValidationRuleException ignored) {
            return REJECTED
        }
        loan.status
    }

    private RiskValidationResponse checkLoanLimit(RiskValidationRequest request) {
        request.loansTakenToday() >= LOAN_LIMIT
            ? RiskValidationResponse.rejected(RiskRejectionReason.LOAN_LIMIT_EXCEEDS, LOAN_LIMIT_EXCEEDS)
            : passedValidation()
    }

    private RiskValidationResponse passedValidation() {
        RiskValidationResponse.passed()
    }

    private Loan saveLoan(Client loanClient, Status loanStatus, ZonedDateTime createdAt = NOON) {
        Loan saved = loanRepository.save(new Loan().tap {
            amount = 10.00
            interestRate = 10.00
            termInMonths = 10
            client = loanClient
            status = loanStatus
        })
        transactionTemplate.executeWithoutResult {
            jdbcTemplate.update(
                'update loan set created_at = ? where id = ?', Timestamp.from(createdAt.toInstant()), saved.id)
        }
        loanRepository.findById(saved.id).get()
    }

    private Client buildOtherClient() {
        new Client().tap {
            id = INVALID_CLIENT_ID
            firstName = 'Other'
            lastName = 'User'
            email = 'other@mail.com'
            phoneNumber = '+37062541366'
            personalCode = INVALID_PERSONAL_CODE
            status = ACTIVE
        }
    }

}
