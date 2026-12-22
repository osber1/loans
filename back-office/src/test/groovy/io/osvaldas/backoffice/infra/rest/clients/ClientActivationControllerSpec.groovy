package io.osvaldas.backoffice.infra.rest.clients

import static io.osvaldas.api.clients.Status.ACTIVE
import static io.osvaldas.api.clients.Status.REGISTERED
import static io.osvaldas.api.util.ExceptionMessages.ACTIVATION_LINK_INVALID
import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.ACTIVATED_PAGE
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

import io.osvaldas.backoffice.domain.clients.ActivationTokens
import io.osvaldas.backoffice.domain.clients.ClientService
import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec

class ClientActivationControllerSpec extends AbstractControllerSpec {

    static final String TOKEN = 'activation-token'

    static final String BROWSER_ACCEPT = 'text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8'

    static final String PROBLEM_JSON = 'application/problem+json'

    @Autowired
    Clock clock

    @Autowired
    ClientService clientService

    void 'should activate the client only when the emailed link is confirmed and only once'() {
        given:
            clientService.registerClient(registeredClientWithoutId)
            String id = registeredClientWithoutId.id
            String token = notificationOutboxRepository.findAll().first().activationToken
        when: 'the link is opened'
            MockHttpServletResponse opened = send(GET, id, token, accept)
        then:
            opened.status == OK.value()
            opened.contentType.startsWith('text/html')
            opened.contentAsString == CONFIRMATION_PAGE
            clientRepository.findById(id).get().status == REGISTERED
        when: 'the activation is confirmed'
            MockHttpServletResponse confirmed = send(POST, id, token, accept)
        then:
            confirmed.status == OK.value()
            confirmed.contentType.startsWith('text/html')
            confirmed.contentAsString == ACTIVATED_PAGE
            clientRepository.findById(id).get().status == ACTIVE
        when: 'the link is used again'
            MockHttpServletResponse repeated = send(POST, id, token, accept)
        then:
            repeated.status == BAD_REQUEST.value()
        where:
            accept << [BROWSER_ACCEPT, null]
    }

    void 'should show the invalid link page on #method when a browser uses a link with #reason'() {
        given:
            saveRegisteredClient(1)
        when:
            MockHttpServletResponse response = send(method, id, token, BROWSER_ACCEPT)
        then:
            response.status == BAD_REQUEST.value()
            response.contentType.startsWith('text/html')
            response.contentAsString == INVALID_LINK_PAGE
        and:
            clientRepository.findById(CLIENT_ID).get().status == REGISTERED
        where:
            [method, [reason, id, token]] << [
                [GET, POST],
                [['a wrong token', CLIENT_ID, 'wrong'],
                 ['no token', CLIENT_ID, null],
                 ['an unknown client', 'unknown', TOKEN]],
            ].combinations()
    }

    void 'should show the expired link page on #method when the token is right but too old'() {
        given:
            saveRegisteredClient(-1)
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

    void 'should keep the problem response when accept is #accept and the link has #reason'() {
        given:
            saveRegisteredClient(daysToExpiry)
        when:
            MockHttpServletResponse response = send(POST, id, token, accept)
        then:
            response.status == status.value()
            response.contentType.startsWith(PROBLEM_JSON)
            objectMapper.readValue(response.contentAsString, Map).detail == detail
        where:
            [accept, [reason, id, token, daysToExpiry, status, detail]] << [
                [null, '*/*', 'application/json, text/html;q=0.5'],
                [['a wrong token', CLIENT_ID, 'wrong', 1, BAD_REQUEST, ACTIVATION_LINK_INVALID],
                 ['expired', CLIENT_ID, TOKEN, -1, BAD_REQUEST, ACTIVATION_LINK_INVALID],
                 ['no token', CLIENT_ID, null, 1, BAD_REQUEST, "Required parameter 'token' is not present."],
                 ['an unknown client', 'unknown', TOKEN, 1, NOT_FOUND, 'Client with id unknown does not exist.']],
            ].combinations()
    }

    void 'should answer #method with a problem response when only json is accepted'() {
        given:
            saveRegisteredClient(1)
        when:
            MockHttpServletResponse response = send(method, CLIENT_ID, 'wrong', 'application/json')
        then:
            response.status == NOT_ACCEPTABLE.value()
            response.contentType.startsWith(PROBLEM_JSON)
        where:
            method << [GET, POST]
    }

    private void saveRegisteredClient(int daysToExpiry) {
        clientRepository.save(registeredClientWithId.tap {
            activationTokenHash = ActivationTokens.hash(TOKEN)
            activationTokenExpiresAt = ZonedDateTime.now(clock).plusDays(daysToExpiry)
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
