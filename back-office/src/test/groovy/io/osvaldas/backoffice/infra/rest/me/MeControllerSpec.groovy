package io.osvaldas.backoffice.infra.rest.me

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse
import static com.github.tomakehurst.wiremock.client.WireMock.okJson
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import static io.osvaldas.api.clients.Status.ACTIVE
import static io.osvaldas.api.clients.Status.DELETED
import static io.osvaldas.api.clients.Status.INACTIVE
import static io.osvaldas.api.clients.Status.REGISTERED
import static io.osvaldas.api.loans.Status.NOT_EVALUATED
import static io.osvaldas.api.loans.Status.OPEN
import static io.osvaldas.api.loans.Status.REJECTED
import static org.springframework.http.HttpStatus.ACCEPTED
import static org.springframework.http.HttpStatus.BAD_REQUEST
import static org.springframework.http.HttpStatus.FORBIDDEN
import static org.springframework.http.HttpStatus.NOT_FOUND
import static org.springframework.http.HttpStatus.OK
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE
import static org.springframework.http.MediaType.APPLICATION_JSON
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder
import com.github.tomakehurst.wiremock.client.WireMock

import io.osvaldas.api.clients.ClientResponse
import io.osvaldas.api.loans.LoanRequest
import io.osvaldas.api.loans.LoanResponse
import io.osvaldas.api.postpones.LoanPostponeResponse
import io.osvaldas.api.risk.validation.RiskRejectionReason
import io.osvaldas.api.risk.validation.RiskValidationResponse
import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec
import io.osvaldas.backoffice.repositories.entities.Loan

class MeControllerSpec extends AbstractControllerSpec {

    static final String ME = '/api/v1/me'

    static final String MY_LOANS = '/api/v1/me/loans'

    static final String MY_LOAN = '/api/v1/me/loans/{loanId}'

    static final String MY_EXTENSIONS = '/api/v1/me/loans/{loanId}/extensions'

    static final String STAFF_LOAN = '/api/v1/loans/{loanId}'

    static final String OTHER_CLIENT_ID = 'otherClientId'

    static final String OTHER_PERSONAL_CODE = '10987654321'

    static final String KEY_HEADER = 'Idempotency-Key'

    static final String LONGEST_KEY = 'k' * 64

    static final long UNKNOWN_LOAN_ID = 5555

    static final String CLIENT_ROLE = 'client'

    Loan ownLoan

    Loan othersLoan

    void setup() {
        ownLoan = saveClientWithLoan(CLIENT_ID, CLIENT_PERSONAL_CODE)
        othersLoan = saveClientWithLoan(OTHER_CLIENT_ID, OTHER_PERSONAL_CODE)
    }

    void 'should show only the details of the client in the token'() {
        when:
            MockHttpServletResponse response = send(get(ME)
                .param('id', OTHER_CLIENT_ID)
                .param('clientId', OTHER_CLIENT_ID))
        then:
            response.status == OK.value()
            with(objectMapper.readValue(response.contentAsString, ClientResponse)) {
                id() == CLIENT_ID
                personalCode() == CLIENT_PERSONAL_CODE
                status() == ACTIVE
            }
    }

    void 'should list only the loans of the client in the token'() {
        when:
            MockHttpServletResponse response = send(get(MY_LOANS).param('clientId', OTHER_CLIENT_ID))
        then:
            response.status == OK.value()
        and:
            List<LoanResponse> loans = List.of(objectMapper.readValue(response.contentAsString, LoanResponse[]))
            loans*.id() == [ownLoan.id]
            loans.first().loanPostpones()*.interestRate() == [15.00]
    }

    void 'should show a loan of the client in the token'() {
        when:
            MockHttpServletResponse response = send(get(MY_LOAN, ownLoan.id))
        then:
            response.status == OK.value()
            with(objectMapper.readValue(response.contentAsString, LoanResponse)) {
                id() == ownLoan.id
                amount() == ownLoan.amount
                loanPostpones()*.interestRate() == [15.00]
            }
    }

    void 'should answer the same for a loan of another client as for an unknown one when it is #action'() {
        given:
            requestLoanAsStaff(othersLoan.id)
        expect: 'the loan is in the cache'
            cacheManager.getCache('LoanResponse').get(othersLoan.id) != null
        when:
            MockHttpServletResponse unknown = send(request.call(UNKNOWN_LOAN_ID))
            MockHttpServletResponse others = send(request.call(othersLoan.id))
        then:
            unknown.status == NOT_FOUND.value()
            unknown.contentAsString.contains(LOAN_NOT_FOUND.formatted(UNKNOWN_LOAN_ID))
        and:
            others.status == unknown.status
            others.contentType == unknown.contentType
            others.contentAsString == unknown.contentAsString.replace("${UNKNOWN_LOAN_ID}", "${othersLoan.id}")
        and:
            requestLoanAsStaff(othersLoan.id).loanPostpones().size() == 1
            loanRepository.findWithPostponesById(othersLoan.id).get().loanPostpones.size() == 1
        where:
            action      | request
            'read'      | { long id -> get(MY_LOAN, id) }
            'postponed' | { long id -> post(MY_EXTENSIONS, id) }
    }

    void 'should postpone a loan and show it to staff who had read it before'() {
        expect:
            requestLoanAsStaff(ownLoan.id).loanPostpones().size() == 1
        when:
            MockHttpServletResponse response = send(post(MY_EXTENSIONS, ownLoan.id))
        then:
            response.status == OK.value()
            objectMapper.readValue(response.contentAsString, LoanPostponeResponse).interestRate() == 22.50
        and:
            requestLoanAsStaff(ownLoan.id).loanPostpones()*.interestRate() as Set == [15.00, 22.50] as Set
    }

    void 'should not postpone a loan that is not open'() {
        given:
            loanRepository.save(ownLoan.tap { status = REJECTED })
        when:
            MockHttpServletResponse response = send(post(MY_EXTENSIONS, ownLoan.id))
        then:
            response.status == BAD_REQUEST.value()
            response.contentAsString.contains("Loan with id ${ownLoan.id} is not open.")
    }

    void 'should give a new loan to the client in the token'() {
        given:
            stubRiskChecker(okJson(objectMapper.writeValueAsString(RiskValidationResponse.passed())))
        when:
            MockHttpServletResponse response = send(takeLoan().param('clientId', OTHER_CLIENT_ID))
        then:
            response.status == OK.value()
        and:
            LoanResponse taken = objectMapper.readValue(response.contentAsString, LoanResponse)
            taken.status() == OPEN
            loanIdsOf(CLIENT_ID) == [ownLoan.id, taken.id()] as Set
            loanIdsOf(OTHER_CLIENT_ID) == [othersLoan.id] as Set
    }

    void 'should reject a new loan when the risk checker does'() {
        given:
            RiskValidationResponse rejected =
                RiskValidationResponse.rejected(RiskRejectionReason.LOAN_LIMIT_EXCEEDS, LOAN_LIMIT_EXCEEDS)
            stubRiskChecker(okJson(objectMapper.writeValueAsString(rejected)))
        when:
            MockHttpServletResponse response = send(takeLoan())
        then:
            response.status == BAD_REQUEST.value()
            response.contentAsString.contains(LOAN_LIMIT_EXCEEDS)
    }

    void 'should accept a new loan to be evaluated later when the risk checker is unavailable'() {
        given:
            stubRiskChecker(aResponse().withStatus(SERVICE_UNAVAILABLE.value()))
        when:
            MockHttpServletResponse response = send(takeLoan())
        then:
            response.status == ACCEPTED.value()
            objectMapper.readValue(response.contentAsString, LoanResponse).status() == NOT_EVALUATED
    }

    void 'should not give a loan for too many months'() {
        when:
            MockHttpServletResponse response = send(takeLoan(new LoanRequest(100.0, 361)))
        then:
            response.status == BAD_REQUEST.value()
            objectMapper.readValue(response.contentAsString, Map).errors.every { it.startsWith('termInMonths: ') }
        and:
            loanIdsOf(CLIENT_ID) == [ownLoan.id] as Set
    }

    void 'should give one loan for a repeated key and a new one without a key'() {
        given:
            stubRiskChecker(okJson(objectMapper.writeValueAsString(RiskValidationResponse.passed())))
        when:
            List<MockHttpServletResponse> responses =
                [takeLoan().header(KEY_HEADER, LONGEST_KEY), takeLoan().header(KEY_HEADER, LONGEST_KEY), takeLoan()]
                    .collect { send(it) }
        then:
            responses*.status == [OK.value()] * 3
            responses.every { !it.contentAsString.contains(LONGEST_KEY) }
        and:
            List<Long> ids = responses.collect { objectMapper.readValue(it.contentAsString, LoanResponse).id() }
            ids[1] == ids[0]
            loanIdsOf(CLIENT_ID) == [ownLoan.id, ids[0], ids[2]] as Set
            loanRepository.findAllById([ids[0], ids[2]])*.idempotencyKey as Set == [LONGEST_KEY, null] as Set
    }

    void 'should postpone once for a repeated key and again without a key'() {
        when:
            List<MockHttpServletResponse> responses = [
                post(MY_EXTENSIONS, ownLoan.id).header(KEY_HEADER, LONGEST_KEY),
                post(MY_EXTENSIONS, ownLoan.id).header(KEY_HEADER, LONGEST_KEY),
                post(MY_EXTENSIONS, ownLoan.id),
            ].collect { send(it) }
        then:
            responses*.status == [OK.value()] * 3
            responses.every { !it.contentAsString.contains(LONGEST_KEY) }
        and:
            responses.collect { objectMapper.readValue(it.contentAsString, LoanPostponeResponse).interestRate() } ==
                [22.50, 22.50, 33.75]
    }

    void 'should refuse a key that is #description'() {
        when:
            List<MockHttpServletResponse> responses =
                [takeLoan(), post(MY_EXTENSIONS, ownLoan.id)].collect { send(it.header(KEY_HEADER, key)) }
        then:
            responses.every {
                it.status == BAD_REQUEST.value() &&
                    it.contentType.startsWith('application/problem+json') &&
                    objectMapper.readValue(it.contentAsString, Map).detail ==
                    'The Idempotency-Key header must have 1 to 64 characters and not be blank.'
            }
        and:
            loanIdsOf(CLIENT_ID) == [ownLoan.id] as Set
            loanRepository.findWithPostponesById(ownLoan.id).get().loanPostpones.size() == 1
        where:
            description | key
            'empty'     | ''
            'blank'     | ' '
            'too long'  | 'k' * 65
    }

    void 'should refuse a client that is #clientStatus'() {
        given:
            clientRepository.save(clientRepository.findById(CLIENT_ID).get().tap { status = clientStatus })
        expect:
            everyAddress().every { isNotActive(send(it)) }
        and:
            loanIdsOf(CLIENT_ID) == [ownLoan.id] as Set
            loanRepository.findWithPostponesById(ownLoan.id).get().loanPostpones.size() == 1
        where:
            clientStatus << [REGISTERED, INACTIVE, DELETED]
    }

    void 'should refuse a token with #roles whose username is #username'() {
        expect:
            everyAddress().every { isNotActive(send(it, username, roles)) }
        where:
            username  | roles
            'unknown' | [CLIENT_ROLE]
            null      | [CLIENT_ROLE]
            'admin'   | ['admin', CLIENT_ROLE]
    }

    void 'should let a token with both roles use both kinds of addresses'() {
        expect:
            send(get(uri), CLIENT_ID, ['admin', CLIENT_ROLE]).status == OK.value()
        where:
            uri << [ME, '/api/v1/clients']
    }

    void 'should describe the addresses without the data of the token'() {
        when:
            MockHttpServletResponse response = mockMvc.perform(get('/v3/api-docs')).andReturn().response
            Map<String, Map> paths = objectMapper.readValue(response.contentAsString, Map).paths
        then:
            paths.findAll { it.key.startsWith(ME) }.collectEntries { path, methods ->
                [path, methods.collectEntries { method, details -> [method, details.parameters*.name ?: []] }]
            } == [
                (ME)           : [get: []],
                (MY_LOANS)     : [get: [], post: [KEY_HEADER]],
                (MY_LOAN)      : [get: ['loanId']],
                (MY_EXTENSIONS): [post: ['loanId', KEY_HEADER]],
            ]
    }

    private Loan saveClientWithLoan(String clientId, String code) {
        Loan loan = buildLoanWithoutId(100.0)
        loan.postponeLoan(7, 1.5)
        clientRepository.save(buildClient(clientId, [loan] as Set, ACTIVE).tap { personalCode = code }).loans.first()
    }

    private Set<Long> loanIdsOf(String clientId) {
        loanRepository.findAllWithPostponesByClientId(clientId)*.id as Set
    }

    private LoanResponse requestLoanAsStaff(long loanId) {
        MockHttpServletResponse response = mockMvc.perform(get(STAFF_LOAN, loanId)).andReturn().response
        assert response.status == OK.value()
        objectMapper.readValue(response.contentAsString, LoanResponse)
    }

    private void stubRiskChecker(ResponseDefinitionBuilder response) {
        wireMock.stubFor(WireMock.post(urlPathEqualTo('/api/v1/validation')).willReturn(response))
    }

    private MockHttpServletRequestBuilder takeLoan(LoanRequest request = buildLoanRequest(100.00)) {
        post(MY_LOANS).content(objectMapper.writeValueAsString(request)).contentType(APPLICATION_JSON)
    }

    private List<MockHttpServletRequestBuilder> everyAddress() {
        [
            get(ME),
            get(MY_LOANS),
            get(MY_LOAN, ownLoan.id),
            get(MY_LOAN, UNKNOWN_LOAN_ID),
            takeLoan(),
            takeLoan(new LoanRequest(null, null)),
            post(MY_EXTENSIONS, ownLoan.id),
        ]
    }

    private boolean isNotActive(MockHttpServletResponse response) {
        response.status == FORBIDDEN.value() &&
            response.contentType.startsWith('application/problem+json') &&
            objectMapper.readValue(response.contentAsString, Map).detail == CLIENT_NOT_ACTIVE
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request,
                                         String username = CLIENT_ID,
                                         List<String> roles = [CLIENT_ROLE]) {
        mockMvc.perform(request.with(jwt()
            .jwt { it.claims { claims -> claims.preferred_username = username } }
            .authorities(roles.collect { new SimpleGrantedAuthority("ROLE_${it}") })))
            .andReturn().response
    }

}
