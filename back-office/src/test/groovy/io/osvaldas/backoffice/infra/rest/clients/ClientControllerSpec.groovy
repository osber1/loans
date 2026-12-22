package io.osvaldas.backoffice.infra.rest.clients

import static io.osvaldas.api.clients.Status.ACTIVE
import static io.osvaldas.api.clients.Status.DELETED
import static io.osvaldas.api.clients.Status.REGISTERED
import static org.springframework.http.HttpStatus.BAD_REQUEST
import static org.springframework.http.HttpStatus.CONFLICT
import static org.springframework.http.HttpStatus.NOT_FOUND
import static org.springframework.http.HttpStatus.OK
import static org.springframework.http.MediaType.APPLICATION_JSON
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put

import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder

import io.osvaldas.api.clients.ClientRegisterRequest
import io.osvaldas.api.clients.ClientResponse
import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec
import io.osvaldas.backoffice.repositories.entities.NotificationOutbox

class ClientControllerSpec extends AbstractControllerSpec {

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

    void 'should store and relay the activation email when registering a client'() {
        when:
            MockHttpServletResponse response = sendRegistrationClientRequest(buildRegisterClientRequest())
        then:
            List<NotificationOutbox> outbox = notificationOutboxRepository.findAll()
            outbox.size() == 1
            with(outbox.first()) {
                clientId == objectMapper.readValue(response.contentAsString, ClientResponse).id()
                fullName == 'Name Surname'
                email == CLIENT_EMAIL
                publishedAt != null
            }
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
            [phoneNumber: '11111111111']      || ['phoneNumber: Invalid phone number provided.']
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
