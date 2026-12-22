package io.osvaldas.backoffice.infra.rest.revisions

import static io.osvaldas.api.clients.Status.ACTIVE
import static io.osvaldas.api.clients.Status.INACTIVE
import static io.osvaldas.api.loans.Status.CLOSED
import static io.osvaldas.api.loans.Status.OPEN
import static org.springframework.http.HttpStatus.OK
import static org.springframework.http.MediaType.APPLICATION_JSON
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

import org.springframework.mock.web.MockHttpServletResponse

import io.osvaldas.api.clients.ClientResponse
import io.osvaldas.api.loans.LoanResponse
import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec
import io.osvaldas.backoffice.repositories.entities.Client
import io.osvaldas.backoffice.repositories.entities.Loan
import spock.lang.Shared

class RevisionsControllerSpec extends AbstractControllerSpec {

    @Shared
    String id = 'revisionClientId'

    void 'should return client revisions when they exist'() {
        given:
            Client savedClient = clientRepository.save(buildClient(id, [buildLoanWithoutId(100.0)] as Set, ACTIVE))
            savedClient.status = INACTIVE
            clientRepository.save(savedClient)
        when:
            MockHttpServletResponse response = mockMvc
                .perform(get('/api/v1/revisions/clients/{clientId}', savedClient.id)
                    .contentType(APPLICATION_JSON))
                .andReturn().response
        then:
            response.status == OK.value()
        and:
            List.of(objectMapper.readValue(response.contentAsString, ClientResponse[]))*.status() == [ACTIVE, INACTIVE]
    }

    void 'should return loan revisions with postpones when open-in-view is disabled'() {
        given:
            Loan loan = buildLoanWithoutId(10.0, OPEN)
            loan.postponeLoan(7, 1.5)
            Loan savedLoan = loanRepository.save(loan)
            savedLoan.status = CLOSED
            loanRepository.save(savedLoan)
        when:
            MockHttpServletResponse response = mockMvc
                .perform(get('/api/v1/revisions/loans/{loanId}', savedLoan.id))
                .andReturn().response
        then:
            response.status == OK.value()
        and:
            List<LoanResponse> revisions = List.of(objectMapper.readValue(response.contentAsString, LoanResponse[]))
            revisions*.status() == [OPEN, CLOSED]
            revisions.collect { it.loanPostpones()*.interestRate() } == [[15.00], [15.00]]
    }

}
