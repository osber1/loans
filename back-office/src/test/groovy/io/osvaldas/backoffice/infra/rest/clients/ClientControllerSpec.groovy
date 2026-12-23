package io.osvaldas.backoffice.infra.rest.clients

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import static com.github.tomakehurst.wiremock.client.WireMock.post as stubPost
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import static com.github.tomakehurst.wiremock.client.WireMock.put as stubPut
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor
import static com.github.tomakehurst.wiremock.client.WireMock.serverError
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import static io.osvaldas.api.clients.Status.ACTIVE
import static io.osvaldas.api.clients.Status.DELETED
import static io.osvaldas.api.clients.Status.REGISTERED
import static java.util.concurrent.TimeUnit.SECONDS
import static org.springframework.http.HttpStatus.BAD_REQUEST
import static org.springframework.http.HttpStatus.CONFLICT
import static org.springframework.http.HttpStatus.NOT_FOUND
import static org.springframework.http.HttpStatus.NO_CONTENT
import static org.springframework.http.HttpStatus.OK
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE
import static org.springframework.http.MediaType.APPLICATION_JSON
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder

import com.zaxxer.hikari.HikariDataSource

import javax.sql.DataSource

import io.osvaldas.api.clients.ClientRegisterRequest
import io.osvaldas.api.clients.ClientResponse
import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec
import io.osvaldas.backoffice.repositories.entities.NotificationOutbox

import spock.util.concurrent.PollingConditions

class ClientControllerSpec extends AbstractControllerSpec {

    static final String LOGIN_EMAIL_URI = '/api/v1/clients/{id}/login-email'

    static final String INVALID_PHONE_NUMBER = 'Phone number must be 11 digits length and start with country code.'

    static final Map<String, Object> VALID_REGISTRATION = [
        firstName   : NAME,
        lastName    : SURNAME,
        personalCode: CLIENT_PERSONAL_CODE,
        email       : CLIENT_EMAIL,
        phoneNumber : CLIENT_PHONE_NUMBER,
    ]

    static final Map<String, Object> VALID_UPDATE = [
        id         : CLIENT_ID,
        firstName  : 'editedName',
        lastName   : 'editedSurname',
        email      : 'edited@mail.com',
        phoneNumber: '37060000000',
        version    : 0,
    ]

    @Autowired
    DataSource dataSource

    PollingConditions conditions = new PollingConditions(timeout: 10)

    void 'should register new client without exposing the activation token'() {
        given:
            ClientRegisterRequest clientRequest = buildRegisterClientRequest()
        when:
            MockHttpServletResponse response = sendRegistrationClientRequest(clientRequest)
        then:
            response.status == OK.value()
        and:
            with(objectMapper.readValue(response.contentAsString, ClientResponse)) {
                firstName() == clientRequest.firstName()
                lastName() == clientRequest.lastName()
                personalCode() == clientRequest.personalCode()
                email() == clientRequest.email()
                phoneNumber() == clientRequest.phoneNumber()
                status() == REGISTERED
            }
        and:
            !response.contentAsString.contains('ctivation')
    }

    void 'should relay the activation email and forget its token when registering a client'() {
        when:
            MockHttpServletResponse response = sendRegistrationClientRequest(buildRegisterClientRequest())
        then:
            conditions.eventually {
                List<NotificationOutbox> outbox = notificationOutboxRepository.findAll()
                assert outbox.size() == 1
                with(outbox.first()) {
                    assert clientId == objectMapper.readValue(response.contentAsString, ClientResponse).id()
                    assert fullName == 'Name Surname'
                    assert email == CLIENT_EMAIL
                    assert publishedAt != null
                    assert activationToken == null
                }
            }
    }

    void 'should register more clients at the same time than there are database connections'() {
        given:
            int clients = dataSource.unwrap(HikariDataSource).maximumPoolSize * 2
            ExecutorService executor = Executors.newFixedThreadPool(clients)
            CountDownLatch start = new CountDownLatch(1)
        when:
            List<Future<Integer>> statuses = (1..clients).collect { int number ->
                executor.submit({
                    start.await()
                    String personalCode = 10000000000 + number
                    send(post('/api/v1/clients'), VALID_REGISTRATION + [personalCode: personalCode]).status
                } as Callable<Integer>)
            }
            start.countDown()
        then:
            statuses*.get(10, SECONDS).every { it == OK.value() }
        and:
            conditions.eventually {
                assert notificationOutboxRepository.countByPublishedAtIsNull() == 0
            }
        cleanup:
            executor.shutdownNow()
            executor.awaitTermination(40, SECONDS)
    }

    void 'should not register a second client with the same personal code'() {
        given:
            sendRegistrationClientRequest(buildRegisterClientRequest())
        when:
            MockHttpServletResponse response = sendRegistrationClientRequest(buildRegisterClientRequest())
        then:
            response.status == BAD_REQUEST.value()
            readProblem(response).detail == CLIENT_ALREADY_EXIST
        and:
            clientRepository.count() == 1
            notificationOutboxRepository.count() == 1
    }

    void 'should describe the invalid fields when registering a client with #invalid'() {
        when:
            MockHttpServletResponse response = send(post('/api/v1/clients'), VALID_REGISTRATION + invalid)
        then:
            response.status == BAD_REQUEST.value()
            response.contentType.startsWith('application/problem+json')
            readProblem(response).errors as Set == errors as Set
        and:
            clientRepository.count() == 0
        where:
            invalid                           || errors
            [firstName: null]                 || ['firstName: First name must be not empty.']
            [lastName: ' ']                   || ['lastName: Last name must be not empty.']
            [personalCode: null]              || ['personalCode: Personal code must be not empty.']
            [personalCode: '123456789']       || ['personalCode: Personal code must be 11 digits length.']
            [personalCode: '123456789as']     || ['personalCode: Personal code must contain only digits.']
            [email: null]                     || ['email: Email must be not empty.']
            [email: 'test']                   || ['email: must be a well-formed email address']
            [phoneNumber: '11111111111']      || ["phoneNumber: ${INVALID_PHONE_NUMBER}".toString()]
            [firstName: null, lastName: null] || ['firstName: First name must be not empty.',
                                                  'lastName: Last name must be not empty.']
    }

    void 'should describe the invalid fields when updating a client with #invalid'() {
        given:
            clientRepository.save(registeredClientWithId)
        when:
            MockHttpServletResponse response = send(put('/api/v1/clients'), VALID_UPDATE + invalid)
        then:
            response.status == BAD_REQUEST.value()
            readProblem(response).errors == errors*.toString()
        and:
            clientRepository.findById(CLIENT_ID).get().firstName == NAME
        where:
            invalid                      || errors
            [id: null]                   || ['id: Id must be not empty.']
            [firstName: '']              || ['firstName: First name must be not empty.']
            [lastName: '']               || ['lastName: Last name must be not empty.']
            [email: 'test']              || ['email: must be a well-formed email address']
            [phoneNumber: '11111111111'] || ["phoneNumber: ${INVALID_PHONE_NUMBER}"]
            [version: null]              || ['version: Version must be not empty.']
    }

    void 'should return client when it exists'() {
        given:
            clientRepository.save(registeredClientWithId)
        when:
            MockHttpServletResponse response = send(get('/api/v1/clients/{id}', CLIENT_ID))
        then:
            response.status == OK.value()
        and:
            with(objectMapper.readValue(response.contentAsString, ClientResponse)) {
                id() == CLIENT_ID
                firstName() == NAME
                lastName() == SURNAME
                personalCode() == CLIENT_PERSONAL_CODE
                email() == CLIENT_EMAIL
                phoneNumber() == CLIENT_PHONE_NUMBER
            }
    }

    void 'should change client status to deleted when deleting a client'() {
        given:
            clientRepository.save(registeredClientWithId)
        when:
            MockHttpServletResponse response = send(delete('/api/v1/clients/{id}', CLIENT_ID))
        then:
            response.status == OK.value()
        and:
            clientRepository.findById(CLIENT_ID).get().status == DELETED
    }

    void 'should return conflict when updating client with incorrect version'() {
        given:
            clientRepository.save(registeredClientWithId)
        and:
            send(put('/api/v1/clients'), VALID_UPDATE)
        when:
            MockHttpServletResponse response = send(put('/api/v1/clients'), VALID_UPDATE + [firstName: 'other'])
        then:
            response.status == CONFLICT.value()
            readProblem(response).detail == 'The resource was modified by another request. Reload it and try again.'
        and:
            with(clientRepository.findById(CLIENT_ID).get()) {
                firstName == 'editedName'
                version == 1L
            }
    }

    void 'should update only the editable fields of a client'() {
        given:
            clientRepository.save(activeClientWithId)
        when:
            MockHttpServletResponse response =
                send(put('/api/v1/clients'), VALID_UPDATE + [status: DELETED, personalCode: '99999999999'])
        then:
            response.status == OK.value()
        and:
            with(objectMapper.readValue(response.contentAsString, ClientResponse)) {
                firstName() == 'editedName'
                createdAt() != null
                updatedAt() != null
                version() == 1L
            }
        and:
            with(clientRepository.findById(CLIENT_ID).get()) {
                firstName == 'editedName'
                lastName == 'editedSurname'
                email == 'edited@mail.com'
                phoneNumber == '37060000000'
                status == ACTIVE
                personalCode == CLIENT_PERSONAL_CODE
            }
    }

    void 'should change the login when the name and email of a client change'() {
        given:
            clientRepository.save(activeClientWithId)
            keycloakFindsLogins()
        when:
            MockHttpServletResponse response = send(put('/api/v1/clients'), VALID_UPDATE)
        then:
            response.status == OK.value()
        and:
            wireMock.verify(1, putRequestedFor(urlPathEqualTo(LOGIN_PATH)).withRequestBody(equalToJson(
                '{"email":"edited@mail.com","firstName":"editedName","lastName":"editedSurname"}')))
    }

    void 'should not save a changed client when Keycloak answers #status to its login'() {
        given:
            clientRepository.save(activeClientWithId)
            keycloakFindsLogins()
            wireMock.stubFor(stubPut(urlPathEqualTo(LOGIN_PATH)).willReturn(aResponse().withStatus(status.value())))
        when:
            MockHttpServletResponse response = send(put('/api/v1/clients'), VALID_UPDATE)
        then:
            response.status == BAD_REQUEST.value()
            readProblem(response).detail == detail
        and:
            clientRepository.findById(CLIENT_ID).get().email == CLIENT_EMAIL
        where:
            status      || detail
            CONFLICT    || 'Another login already uses this email.'
            BAD_REQUEST || "The login service doesn't accept this client's name or email."
    }

    void 'should save nothing when a client is #action while Keycloak is down'() {
        given:
            clientRepository.save(activeClientWithId)
            wireMock.stubFor(stubPost(urlPathEqualTo(KEYCLOAK_TOKEN_PATH)).willReturn(serverError()))
        when:
            MockHttpServletResponse response = send(request, body)
        then:
            response.status == SERVICE_UNAVAILABLE.value()
            readProblem(response).detail == 'The login service is unavailable. Try again later.'
        and:
            with(clientRepository.findById(CLIENT_ID).get()) {
                email == CLIENT_EMAIL
                status == ACTIVE
                version == 0L
            }
        where:
            action    | request                                   | body
            'updated' | put('/api/v1/clients')                    | VALID_UPDATE
            'deleted' | delete('/api/v1/clients/{id}', CLIENT_ID) | null
            'emailed' | post(LOGIN_EMAIL_URI, CLIENT_ID)          | null
    }

    void 'should switch the login off when deleting a client'() {
        given:
            clientRepository.save(activeClientWithId)
            keycloakFindsLogins()
        when:
            MockHttpServletResponse response = send(delete('/api/v1/clients/{id}', CLIENT_ID))
        then:
            response.status == OK.value()
            wireMock.verify(1, putRequestedFor(urlPathEqualTo(LOGIN_PATH))
                .withRequestBody(equalToJson('{"enabled":false}')))
    }

    void 'should send the password email to an active client with logins #logins'() {
        given:
            clientRepository.save(activeClientWithId)
            keycloakFindsLogins(logins)
        when:
            MockHttpServletResponse response = send(post(LOGIN_EMAIL_URI, CLIENT_ID))
        then:
            response.status == NO_CONTENT.value()
            response.contentAsString.empty
        and:
            wireMock.verify(created, postRequestedFor(urlPathEqualTo(LOGINS_PATH)))
            wireMock.verify(1, putRequestedFor(urlPathEqualTo(PASSWORD_EMAIL_PATH)))
        where:
            logins                || created
            '[]'                  || 1
            '[{"id":"login-id"}]' || 0
    }

    void 'should not send the password email to a client who is #clientStatus'() {
        given:
            clientRepository.save(buildClient(CLIENT_ID, [] as Set, clientStatus))
        when:
            MockHttpServletResponse response = send(post(LOGIN_EMAIL_URI, CLIENT_ID))
        then:
            response.status == BAD_REQUEST.value()
            readProblem(response).detail == CLIENT_NOT_ACTIVE
            wireMock.verify(0, putRequestedFor(urlPathEqualTo(PASSWORD_EMAIL_PATH)))
        where:
            clientStatus << [REGISTERED, DELETED]
    }

    void 'should return page #page of #url sorted by last name in descending order'() {
        given:
            clientRepository.saveAll([
                buildClient('a', [] as Set, ACTIVE).tap { lastName = 'A'; personalCode = '10000000001' },
                buildClient('b', [] as Set, REGISTERED).tap { lastName = 'B'; personalCode = '10000000002' },
                buildClient('c', [] as Set, ACTIVE).tap { lastName = 'C'; personalCode = '10000000003' },
            ])
        when:
            MockHttpServletResponse response = send(get(url).param('page', page).param('size', '1'))
        then:
            response.status == OK.value()
            List.of(objectMapper.readValue(response.contentAsString, ClientResponse[]))*.id() == ids
            response.getHeader('X-Total-Count') == totalCount
        where:
            url                                     | page || ids   | totalCount
            '/api/v1/clients'                       | '0'  || ['c'] | '3'
            '/api/v1/clients'                       | '1'  || ['b'] | '3'
            '/api/v1/clients/status?status=ACTIVE'  | '1'  || ['a'] | '2'
            '/api/v1/clients/status?status=DELETED' | '0'  || []    | '0'
    }

    void 'should return every client once when clients share a last name'() {
        given:
            ['c', 'a', 'd', 'b'].eachWithIndex { String id, int index ->
                clientRepository.save(buildClient(id, [] as Set, ACTIVE).tap { personalCode = "1000000000${index}" })
            }
        expect:
            (0..3).collectMany { int page ->
                MockHttpServletResponse response =
                    send(get('/api/v1/clients').param('page', "${page}").param('size', '1'))
                List.of(objectMapper.readValue(response.contentAsString, ClientResponse[]))*.id()
            } == ['a', 'b', 'c', 'd']
    }

    void 'should reject #parameter #value when listing clients from #url'() {
        when:
            MockHttpServletResponse response = send(get(url).param(parameter, value))
        then:
            response.status == BAD_REQUEST.value()
            response.contentType.startsWith('application/problem+json')
            readProblem(response).errors.every { it.startsWith("${parameter}: ") }
        where:
            [url, [parameter, value]] << [
                ['/api/v1/clients', '/api/v1/clients/status?status=ACTIVE'],
                [['size', '0'], ['size', '1001'], ['page', '-1']],
            ].combinations()
    }

    void 'should answer not found when an unknown client is #action'() {
        when:
            MockHttpServletResponse response = send(request, body)
        then:
            response.status == NOT_FOUND.value()
            readProblem(response).detail == CLIENT_NOT_FOUND
        where:
            action    | request                                 | body
            'read'    | get('/api/v1/clients/{id}', CLIENT_ID)    | null
            'deleted' | delete('/api/v1/clients/{id}', CLIENT_ID) | null
            'updated' | put('/api/v1/clients')                    | VALID_UPDATE
            'emailed' | post(LOGIN_EMAIL_URI, CLIENT_ID)          | null
    }

    private MockHttpServletResponse sendRegistrationClientRequest(ClientRegisterRequest request) {
        send(post('/api/v1/clients'), request)
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, Object body = null) {
        if (body != null) {
            request.content(objectMapper.writeValueAsString(body)).contentType(APPLICATION_JSON)
        }
        mockMvc.perform(request).andReturn().response
    }

    private Map readProblem(MockHttpServletResponse response) {
        objectMapper.readValue(response.contentAsString, Map)
    }

    private ClientRegisterRequest buildRegisterClientRequest() {
        buildClientRequest(NAME, SURNAME, CLIENT_PERSONAL_CODE, CLIENT_EMAIL, CLIENT_PHONE_NUMBER)
    }

}
