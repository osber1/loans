package io.osvaldas.backoffice.infra.rest.loans

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse
import static com.github.tomakehurst.wiremock.client.WireMock.containing
import static com.github.tomakehurst.wiremock.client.WireMock.notFound
import static com.github.tomakehurst.wiremock.client.WireMock.ok
import static com.github.tomakehurst.wiremock.client.WireMock.okJson
import static com.github.tomakehurst.wiremock.client.WireMock.serverError
import static com.github.tomakehurst.wiremock.client.WireMock.serviceUnavailable
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import static com.github.tomakehurst.wiremock.http.Fault.CONNECTION_RESET_BY_PEER
import static com.github.tomakehurst.wiremock.http.Fault.MALFORMED_RESPONSE_CHUNK
import static com.github.tomakehurst.wiremock.http.Fault.RANDOM_DATA_THEN_CLOSE
import static io.osvaldas.api.clients.Status.ACTIVE
import static io.osvaldas.api.clients.Status.DELETED
import static io.osvaldas.api.clients.Status.INACTIVE
import static io.osvaldas.api.clients.Status.REGISTERED
import static io.osvaldas.api.loans.Status.NOT_EVALUATED
import static io.osvaldas.api.loans.Status.OPEN
import static io.osvaldas.api.loans.Status.REJECTED
import static java.time.Instant.parse
import static org.springframework.http.HttpHeaders.CONTENT_TYPE
import static org.springframework.http.HttpStatus.ACCEPTED
import static org.springframework.http.HttpStatus.BAD_GATEWAY
import static org.springframework.http.HttpStatus.BAD_REQUEST
import static org.springframework.http.HttpStatus.NOT_FOUND
import static org.springframework.http.HttpStatus.OK
import static org.springframework.http.MediaType.APPLICATION_JSON
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

import org.springframework.mock.web.MockHttpServletResponse

import com.github.tomakehurst.wiremock.client.WireMock
import com.github.tomakehurst.wiremock.stubbing.StubMapping

import groovy.json.JsonBuilder
import io.osvaldas.api.loans.LoanRequest
import io.osvaldas.api.loans.LoanResponse
import io.osvaldas.api.risk.validation.RiskRejectionReason
import io.osvaldas.api.risk.validation.RiskValidationResponse
import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec
import io.osvaldas.backoffice.repositories.entities.Loan
import spock.lang.Shared

class LoansControllerSpec extends AbstractControllerSpec {

    @Shared
    LoanRequest loanRequest = buildLoanRequest(100.00)

    void 'should throw an exception when loan not found'() {
        when:
            MockHttpServletResponse response = mockMvc.perform(get('/api/v1/loans/{id}', LOAN_ID)
                .contentType(APPLICATION_JSON))
                .andReturn().response
        then:
            response.status == NOT_FOUND.value()
        and:
            response.contentAsString.contains(LOAN_NOT_FOUND.formatted(LOAN_ID))
    }

    void 'should answer not found when loans of an unknown client are #action'() {
        when:
            MockHttpServletResponse response = mockMvc.perform(request
                .param('clientId', CLIENT_ID)
                .content(new JsonBuilder(loanRequest) as String)
                .contentType(APPLICATION_JSON))
                .andReturn().response
        then:
            response.status == NOT_FOUND.value()
        and:
            response.contentAsString.contains(CLIENT_NOT_FOUND)
        where:
            action  | request
            'read'  | get('/api/v1/loans')
            'taken' | post('/api/v1/loans')
    }

    void 'should fail when loan limit is exceeded'() {
        given:
            clientRepository.save(activeClientWithId)
        and:
            RiskValidationResponse validationResponse =
                RiskValidationResponse.rejected(RiskRejectionReason.LOAN_LIMIT_EXCEEDS, LOAN_LIMIT_EXCEEDS)
            stubWireMockResponse(validationResponse)
        when:
            MockHttpServletResponse response = postLoanRequest(loanRequest, CLIENT_ID)
        then:
            response.status == BAD_REQUEST.value()
        and:
            response.contentAsString.contains(LOAN_LIMIT_EXCEEDS)
        and:
            loanRepository.findAll()*.status == [REJECTED]
    }

    void 'should reject a loan of #amount for #term months because of #field'() {
        given:
            clientRepository.save(activeClientWithId)
        when:
            MockHttpServletResponse response = postLoanRequest(new LoanRequest(amount, term), CLIENT_ID)
        then:
            response.status == BAD_REQUEST.value()
            response.contentType.startsWith('application/problem+json')
        and:
            objectMapper.readValue(response.contentAsString, Map).errors.every { it.startsWith("${field}: ") }
        and:
            loanRepository.findAll().empty
        where:
            amount | term || field
            100.0  | 361  || 'termInMonths'
            100.0  | 0    || 'termInMonths'
            100.0  | null || 'termInMonths'
            0.99   | 12   || 'amount'
            null   | 12   || 'amount'
    }

    void 'should not give a loan to a client that is #status'() {
        given:
            clientRepository.save(buildClient(CLIENT_ID, [] as Set, status))
        when:
            MockHttpServletResponse response = postLoanRequest(loanRequest, CLIENT_ID)
        then:
            response.status == BAD_REQUEST.value()
        and:
            response.contentAsString.contains(CLIENT_NOT_ACTIVE)
        and:
            loanRepository.findAll().empty
        where:
            status << [REGISTERED, INACTIVE, DELETED]
    }

    void 'should return loan with postpones when open-in-view is disabled'() {
        given:
            Loan savedLoan = saveClientWithPostponedLoan()
        when:
            MockHttpServletResponse response = mockMvc.perform(get('/api/v1/loans/{loanId}', savedLoan.id))
                .andReturn().response
        then:
            response.status == OK.value()
        and:
            with(objectMapper.readValue(response.contentAsString, LoanResponse)) {
                id() == savedLoan.id
                amount() == savedLoan.amount
                interestRate() == savedLoan.interestRate
                termInMonths() == savedLoan.termInMonths
                returnDate().toInstant() == savedLoan.returnDate.toInstant()
                loanPostpones()*.interestRate() == [15.00]
            }
    }

    void 'should return client loans with postpones when open-in-view is disabled'() {
        given:
            Loan savedLoan = saveClientWithPostponedLoan()
        when:
            MockHttpServletResponse response = mockMvc.perform(get('/api/v1/loans')
                .param('clientId', CLIENT_ID)
                .contentType(APPLICATION_JSON))
                .andReturn().response
        then:
            response.status == OK.value()
        and:
            List<LoanResponse> loans = List.of(objectMapper.readValue(response.contentAsString, LoanResponse[]))
            loans*.id() == [savedLoan.id]
            loans.first().loanPostpones()*.interestRate() == [15.00]
    }

    void 'should open taken loan and keep client untouched'() {
        given:
            long clientVersion = clientRepository.save(activeClientWithId).version
        and:
            stubWireMockResponse(RiskValidationResponse.passed())
        when:
            MockHttpServletResponse response = postLoanRequest(loanRequest, CLIENT_ID)
        then:
            response.status == OK.value()
        and:
            LoanResponse loanResponse = objectMapper.readValue(response.contentAsString, LoanResponse)
            loanResponse.status() == OPEN
            loanResponse.amount() == loanRequest.amount()
            loanResponse.termInMonths() == loanRequest.termInMonths()
            loanResponse.interestRate() == 10
            loanResponse.returnDate().toInstant() == parse('2022-10-12T10:10:10Z')
            loanRepository.findById(loanResponse.id()).get().status == OPEN
        and:
            clientRepository.findById(CLIENT_ID).get().version == clientVersion
    }

    void 'should keep the loan to be evaluated later and accept the request when risk checker #problem'() {
        given:
            clientRepository.save(activeClientWithId)
        and:
            wireMock.stubFor(WireMock.post(urlPathEqualTo('/api/v1/validation'))
                .willReturn(answer))
        when:
            MockHttpServletResponse response = postLoanRequest(loanRequest, CLIENT_ID)
        then:
            response.status == ACCEPTED.value()
        and:
            LoanResponse loanResponse = objectMapper.readValue(response.contentAsString, LoanResponse)
            loanResponse.status() == NOT_EVALUATED
            loanRepository.findById(loanResponse.id()).get().status == NOT_EVALUATED
        where:
            problem           | answer
            'fails'           | serverError()
            'is unavailable'  | serviceUnavailable()
            'gives no answer' | aResponse().withFault(CONNECTION_RESET_BY_PEER)
            'sends garbage'   | aResponse().withFault(RANDOM_DATA_THEN_CLOSE)
    }

    void 'should keep the loan to be evaluated later when risk checker does not answer in time'() {
        given:
            clientRepository.save(activeClientWithId)
        and:
            wireMock.stubFor(WireMock.post(urlPathEqualTo('/api/v1/validation'))
                .willReturn(aResponse()
                    .withHeader(CONTENT_TYPE, APPLICATION_JSON.toString())
                    .withFixedDelay(2000)
                    .withBody(toJson(RiskValidationResponse.passed()))))
        when:
            MockHttpServletResponse response = postLoanRequest(loanRequest, CLIENT_ID)
        then:
            response.status == ACCEPTED.value()
        and:
            loanRepository.findAll()*.status == [NOT_EVALUATED]
    }

    void 'should answer bad gateway and keep the loan when risk checker #problem'() {
        given:
            clientRepository.save(activeClientWithId)
        and:
            wireMock.stubFor(WireMock.post(urlPathEqualTo('/api/v1/validation'))
                .willReturn(answer))
        when:
            MockHttpServletResponse response = postLoanRequest(loanRequest, CLIENT_ID)
        then:
            response.status == BAD_GATEWAY.value()
            response.contentAsString.contains('A downstream service failed to process the request. Try again later.')
        and:
            loanRepository.findAll()*.status == [NOT_EVALUATED]
        where:
            problem                      | answer
            'rejects the request itself' | aResponse().withStatus(BAD_REQUEST.value())
            'does not know the address'  | notFound()
            'sends broken JSON'          | okJson('{"success":')
            'sends a page'               | ok('<html>').withHeader(CONTENT_TYPE, 'text/html')
            'stops while answering'      | aResponse().withFault(MALFORMED_RESPONSE_CHUNK)
    }

    private Loan saveClientWithPostponedLoan() {
        Loan loan = buildLoanWithoutId(100.0)
        loan.postponeLoan(7, 1.5)
        clientRepository.save(buildClient(CLIENT_ID, [loan] as Set, ACTIVE)).loans.first()
    }

    private StubMapping stubWireMockResponse(RiskValidationResponse response) {
        wireMock.stubFor(WireMock.post(urlPathEqualTo('/api/v1/validation'))
            .withRequestBody(containing(CLIENT_ID))
            .willReturn(aResponse()
                .withHeader(CONTENT_TYPE, APPLICATION_JSON.toString())
                .withStatus(200)
                .withBody(toJson(response))))
    }

    private MockHttpServletResponse postLoanRequest(LoanRequest request, String id) {
        mockMvc.perform(post('/api/v1/loans')
            .param('clientId', id)
            .content(new JsonBuilder(request) as String)
            .contentType(APPLICATION_JSON))
            .andReturn().response
    }

    private String toJson(Object object) {
        objectMapper.writeValueAsString(object)
    }

}
