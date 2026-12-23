package io.osvaldas.backoffice.infra.rest.clients

import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.INVALID_LINK_PAGE
import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.UNAVAILABLE_PAGE
import static org.springframework.http.HttpStatus.BAD_REQUEST
import static org.springframework.http.HttpStatus.CONFLICT
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE
import static org.springframework.http.MediaType.ALL
import static org.springframework.http.MediaType.TEXT_HTML
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup

import jakarta.servlet.ServletException

import org.apache.tomcat.util.http.InvalidParameterException
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.orm.ObjectOptimisticLockingFailureException
import org.springframework.test.web.servlet.MockMvc
import org.springframework.transaction.CannotCreateTransactionException

import io.osvaldas.backoffice.AbstractSpec
import io.osvaldas.backoffice.domain.clients.ClientService
import io.osvaldas.backoffice.repositories.entities.Client

class ActivationExceptionHandlerSpec extends AbstractSpec {

    ClientService service = Stub()

    MockMvc mockMvc = standaloneSetup(new ClientActivationController(service))
        .setControllerAdvice(new ActivationExceptionHandler())
        .build()

    void 'should show the invalid link page with #status on #exception.class.simpleName'() {
        given:
            service.activateClient(CLIENT_ID, 'token') >> { throw exception }
        when:
            MockHttpServletResponse response = activate(TEXT_HTML)
        then:
            response.status == status.value()
            response.contentType.startsWith('text/html')
            response.contentAsString == INVALID_LINK_PAGE
        where:
            exception                                                     || status
            new ObjectOptimisticLockingFailureException(Client, CLIENT_ID) || CONFLICT
            new InvalidParameterException('Character decoding failed.')   || BAD_REQUEST
    }

    void 'should answer #contentType when the database is down and #accept is accepted'() {
        given:
            service.activateClient(CLIENT_ID, 'token') >> { throw new CannotCreateTransactionException('failed') }
        when:
            MockHttpServletResponse response = activate(accept)
        then:
            response.status == SERVICE_UNAVAILABLE.value()
            response.contentType.startsWith(contentType)
            (response.contentAsString == UNAVAILABLE_PAGE) == showsPage
        where:
            accept    || contentType                | showsPage
            TEXT_HTML || 'text/html'                | true
            ALL       || 'application/problem+json' | false
    }

    void 'should leave an undecodable token to the default error handling when html is not asked for'() {
        given:
            InvalidParameterException exception = new InvalidParameterException('Character decoding failed.')
            service.activateClient(CLIENT_ID, 'token') >> { throw exception }
        when:
            activate(ALL)
        then:
            ServletException e = thrown()
            e.cause.is(exception)
    }

    private MockHttpServletResponse activate(MediaType accept) {
        mockMvc.perform(post('/api/v1/clients/{id}/activation', CLIENT_ID).param('token', 'token').accept(accept))
            .andReturn().response
    }

}
