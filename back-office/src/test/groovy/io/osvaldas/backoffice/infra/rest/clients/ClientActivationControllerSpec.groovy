package io.osvaldas.backoffice.infra.rest.clients

import static io.osvaldas.api.clients.Status.ACTIVE
import static io.osvaldas.api.clients.Status.DELETED
import static io.osvaldas.api.clients.Status.REGISTERED
import static io.osvaldas.api.util.ExceptionMessages.ACTIVATION_LINK_INVALID
import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.CONFIRMATION_PAGE
import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.EXPIRED_LINK_PAGE
import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.INVALID_LINK_PAGE
import static org.springframework.http.HttpHeaders.ACCEPT
import static org.springframework.http.HttpMethod.GET
import static org.springframework.http.HttpMethod.POST
import static org.springframework.http.HttpStatus.BAD_REQUEST
import static org.springframework.http.HttpStatus.NOT_ACCEPTABLE
import static org.springframework.http.HttpStatus.NOT_FOUND
import static org.springframework.http.HttpStatus.OK
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request

import java.time.Clock
import java.time.ZonedDateTime

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpMethod
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder

import io.osvaldas.api.clients.Status
import io.osvaldas.backoffice.domain.clients.ActivationTokens
import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec

class ClientActivationControllerSpec extends AbstractControllerSpec {

    static final String TOKEN = 'activation-token'

    static final String BROWSER_ACCEPT = 'text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8'

    static final String PROBLEM_JSON = 'application/problem+json'

    @Autowired
    Clock clock

    void 'should show the confirmation page when a browser opens a valid link'() {
        given:
            saveClient(REGISTERED, TOKEN, 1)
        when:
            MockHttpServletResponse response = send(GET, CLIENT_ID, TOKEN, BROWSER_ACCEPT)
        then:
            response.status == OK.value()
            response.contentAsString == CONFIRMATION_PAGE
        and:
            clientRepository.findById(CLIENT_ID).get().status == REGISTERED
    }

    void 'should show the invalid link page on #method when a browser uses a link with #reason'() {
        given:
            saveClient(status, storedToken, daysToExpiry)
            clientRepository.save(buildClient('otherClient', [] as Set, REGISTERED).tap {
                personalCode = '99999999999'
                activationTokenHash = ActivationTokens.hash('other-client-token')
                activationTokenExpiresAt = ZonedDateTime.now(clock).plusDays(1)
            })
        when:
            MockHttpServletResponse response = send(method, id, token, BROWSER_ACCEPT)
        then:
            response.status == BAD_REQUEST.value()
            response.contentType.startsWith('text/html')
            response.contentAsString == INVALID_LINK_PAGE
        and:
            clientRepository.findById(CLIENT_ID).get().status == status
        where:
            [method, [reason, id, token, status, storedToken, daysToExpiry]] << [
                [GET, POST],
                [['an unknown token', CLIENT_ID, 'wrong', REGISTERED, TOKEN, 1],
                 ['an unknown token after expiry', CLIENT_ID, 'wrong', REGISTERED, TOKEN, -1],
                 ['a token of another client', CLIENT_ID, 'other-client-token', REGISTERED, TOKEN, 1],
                 ['a malformed token', CLIENT_ID, '<script>alert(1)</script>', REGISTERED, TOKEN, 1],
                 ['an empty token', CLIENT_ID, '', REGISTERED, TOKEN, 1],
                 ['no token', CLIENT_ID, null, REGISTERED, TOKEN, 1],
                 ['an unknown client', 'unknown', TOKEN, REGISTERED, TOKEN, 1],
                 ['an already active client', CLIENT_ID, TOKEN, ACTIVE, null, 0],
                 ['a deleted client', CLIENT_ID, TOKEN, DELETED, TOKEN, 1]],
            ].combinations()
    }

    void 'should show the invalid link page on #method when the link was already used'() {
        given:
            saveClient(REGISTERED, TOKEN, 1)
        and:
            send(POST, CLIENT_ID, TOKEN, BROWSER_ACCEPT)
        when:
            MockHttpServletResponse response = send(method, CLIENT_ID, TOKEN, BROWSER_ACCEPT)
        then:
            response.status == BAD_REQUEST.value()
            response.contentAsString == INVALID_LINK_PAGE
        and:
            clientRepository.findById(CLIENT_ID).get().status == ACTIVE
        where:
            method << [GET, POST]
    }

    void 'should show the expired link page on #method when the token is right but too old'() {
        given:
            saveClient(REGISTERED, TOKEN, -1)
        when:
            MockHttpServletResponse response = send(method, CLIENT_ID, TOKEN, BROWSER_ACCEPT)
        then:
            response.status == BAD_REQUEST.value()
            response.contentType.startsWith('text/html')
            response.contentAsString == EXPIRED_LINK_PAGE
        and:
            clientRepository.findById(CLIENT_ID).get().status == REGISTERED
        where:
            method << [GET, POST]
    }

    void 'should keep the problem response on #method when accept is #accept and the link has #reason'() {
        given:
            saveClient(REGISTERED, TOKEN, daysToExpiry)
        when:
            MockHttpServletResponse response = send(method, id, token, accept)
        then:
            response.status == status.value()
            response.contentType.startsWith(PROBLEM_JSON)
            objectMapper.readValue(response.contentAsString, Map).detail == detail
        where:
            [method, accept, [reason, id, token, daysToExpiry, status, detail]] << [
                [GET, POST],
                [null, '*/*', 'application/json, text/html;q=0.5'],
                [['a wrong token', CLIENT_ID, 'wrong', 1, BAD_REQUEST, ACTIVATION_LINK_INVALID],
                 ['expired', CLIENT_ID, TOKEN, -1, BAD_REQUEST, ACTIVATION_LINK_INVALID],
                 ['no token', CLIENT_ID, null, 1, BAD_REQUEST, "Required parameter 'token' is not present."],
                 ['an unknown client', 'unknown', TOKEN, 1, NOT_FOUND, 'Client with id unknown does not exist.']],
            ].combinations()
    }

    void 'should answer #method with a problem response when only json is accepted'() {
        given:
            saveClient(REGISTERED, TOKEN, 1)
        when:
            MockHttpServletResponse response = send(method, CLIENT_ID, 'wrong', 'application/json')
        then:
            response.status == NOT_ACCEPTABLE.value()
            response.contentType.startsWith(PROBLEM_JSON)
        where:
            method << [GET, POST]
    }

    private void saveClient(Status clientStatus, String token, int daysToExpiry) {
        clientRepository.save(buildClient(CLIENT_ID, [] as Set, clientStatus).tap {
            activationTokenHash = token == null ? null : ActivationTokens.hash(token)
            activationTokenExpiresAt = token == null ? null : ZonedDateTime.now(clock).plusDays(daysToExpiry)
        })
    }

    private MockHttpServletResponse send(HttpMethod method, String id, String token, String accept) {
        MockHttpServletRequestBuilder activation = request(method, '/api/v1/clients/{id}/activation', id)
        if (token != null) {
            activation.param('token', token)
        }
        if (accept != null) {
            activation.header(ACCEPT, accept)
        }
        mockMvc.perform(activation).andReturn().response
    }

}
