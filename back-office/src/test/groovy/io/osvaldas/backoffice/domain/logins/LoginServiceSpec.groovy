package io.osvaldas.backoffice.domain.logins

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse
import static com.github.tomakehurst.wiremock.client.WireMock.badRequest
import static com.github.tomakehurst.wiremock.client.WireMock.created
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import static com.github.tomakehurst.wiremock.client.WireMock.get
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import static com.github.tomakehurst.wiremock.client.WireMock.okJson
import static com.github.tomakehurst.wiremock.client.WireMock.post
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import static com.github.tomakehurst.wiremock.client.WireMock.put
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor
import static com.github.tomakehurst.wiremock.client.WireMock.serverError
import static com.github.tomakehurst.wiremock.client.WireMock.temporaryRedirect
import static com.github.tomakehurst.wiremock.client.WireMock.unauthorized
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import static com.github.tomakehurst.wiremock.http.Fault.CONNECTION_RESET_BY_PEER
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED
import static java.util.concurrent.TimeUnit.SECONDS
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get as getPage

import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.Semaphore

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.web.client.RestClientException

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.read.ListAppender

import io.osvaldas.api.exceptions.ApiRequestException
import io.osvaldas.backoffice.infra.configuration.KeycloakProperties
import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec
import io.osvaldas.backoffice.repositories.entities.Client

class LoginServiceSpec extends AbstractControllerSpec {

    static final String CREATE_RACE = 'create race'

    static final String SECRET = 'back-office-secret'

    static final List<String> LOGGERS =
        ['io.osvaldas', 'org.springframework.http', 'org.springframework.web', 'jdk.httpclient']

    static final ResponseDefinitionBuilder REFUSED_EMAIL = badRequest()
        .withBody(/{"errorMessage":"error-invalid-email","params":["email","${CLIENT_EMAIL}"]}/)

    static final ResponseDefinitionBuilder UNEXPECTED_JSON = okJson(/["${CLIENT_EMAIL}"]/)

    static final Closure<Void> CREATE = { LoginService service, Client client -> service.create(client) }

    static final Closure<Void> UPDATE = { LoginService service, Client client -> service.update(client) }

    @Autowired
    LoginService loginService

    void 'should create a login with the client role and send one password email'() {
        given:
            Client client = activeClientWithId.tap { email = clientEmail }
        when:
            loginService.create(client)
        then:
            wireMock.verify(1, postRequestedFor(urlPathEqualTo(LOGINS_PATH)).withRequestBody(equalToJson("""{
                "username": "${CLIENT_ID}",
                "email": "${clientEmail}",
                "emailVerified": true,
                "enabled": true,
                "firstName": "${NAME}",
                "lastName": "${SURNAME}",
                "requiredActions": ["UPDATE_PASSWORD"]
            }""")))
        and:
            roleIsGivenAndEmailIsSentOnce()
        where:
            clientEmail << [CLIENT_EMAIL, 'John.Doe+Loans@Mail.com']
    }

    void 'should look the login up by the exact username'() {
        when:
            loginService.create(activeClientWithId)
        then:
            wireMock.verify(1, getRequestedFor(urlPathEqualTo(LOGINS_PATH))
                .withQueryParam('exact', equalTo('true'))
                .withQueryParam('username', equalTo(CLIENT_ID)))
    }

    void 'should bring an existing login of the client up to date and reuse it'() {
        given:
            keycloakFindsLogins()
        when:
            loginService.create(activeClientWithId)
        then:
            wireMock.verify(0, postRequestedFor(urlPathEqualTo(LOGINS_PATH)))
            wireMock.verify(1, putRequestedFor(urlPathEqualTo(LOGIN_PATH)).withRequestBody(equalToJson(
                """{"email":"${CLIENT_EMAIL}","enabled":true,"firstName":"${NAME}","lastName":"${SURNAME}"}""")))
        and:
            roleIsGivenAndEmailIsSentOnce()
    }

    void 'should reuse a login that somebody else created in the meantime'() {
        given:
            loginCreationIsRefused()
            wireMock.stubFor(get(urlPathEqualTo(LOGINS_PATH)).inScenario(CREATE_RACE)
                .whenScenarioStateIs(STARTED).willReturn(okJson('[]')).willSetStateTo('created'))
            wireMock.stubFor(get(urlPathEqualTo(LOGINS_PATH)).inScenario(CREATE_RACE)
                .whenScenarioStateIs('created').willReturn(okJson(/[{"id":"${LOGIN_ID}"}]/)))
        when:
            loginService.create(activeClientWithId)
        then:
            roleIsGivenAndEmailIsSentOnce()
    }

    void 'should report the email as used when Keycloak refuses it and the client has no login'() {
        given:
            loginCreationIsRefused()
        when:
            loginService.create(activeClientWithId)
        then:
            thrown(EmailInUseException)
            wireMock.verify(0, putRequestedFor(urlPathEqualTo(PASSWORD_EMAIL_PATH)))
    }

    void 'should report Keycloak as unavailable when #path #problem, and recover afterwards'() {
        given:
            wireMock.stubFor(call.willReturn(answer))
        when:
            loginService.create(activeClientWithId)
        then:
            LoginServiceUnavailableException e = thrown()
            e.message == 'The login service is unavailable. Try again later.'
            e.cause == null
        when:
            keycloakAcceptsEverything()
            loginService.create(activeClientWithId)
        then:
            noExceptionThrown()
        where:
            [[path, call], [problem, answer]] << [
                [[KEYCLOAK_TOKEN_PATH, post(urlPathEqualTo(KEYCLOAK_TOKEN_PATH))],
                 [LOGINS_PATH, get(urlPathEqualTo(LOGINS_PATH))],
                 [PASSWORD_EMAIL_PATH, put(urlPathEqualTo(PASSWORD_EMAIL_PATH))]],
                [['gives no answer', aResponse().withFault(CONNECTION_RESET_BY_PEER)],
                 ['fails', serverError()],
                 ['refuses the secret or token', unauthorized()],
                 ['redirects', temporaryRedirect('/elsewhere')],
                 ['is too slow', aResponse().withStatus(200).withFixedDelay(2000)]],
            ].combinations()
    }

    void 'should report Keycloak as unavailable when the answer of #path is #answer'() {
        given:
            wireMock.stubFor(call.willReturn(okJson(answer)))
        when:
            loginService.create(activeClientWithId)
        then:
            LoginServiceUnavailableException e = thrown()
            e.cause == null
        where:
            path                | call                                      | answer
            KEYCLOAK_TOKEN_PATH | post(urlPathEqualTo(KEYCLOAK_TOKEN_PATH)) | '{"access_token":'
            KEYCLOAK_TOKEN_PATH | post(urlPathEqualTo(KEYCLOAK_TOKEN_PATH)) | '[]'
            LOGINS_PATH         | get(urlPathEqualTo(LOGINS_PATH))          | '<html>'
            CLIENT_ROLE_PATH    | get(urlPathEqualTo(CLIENT_ROLE_PATH))     | '"client"'
    }

    void 'should report Keycloak as unavailable when it does not tell the id of the new login'() {
        given:
            wireMock.stubFor(post(urlPathEqualTo(LOGINS_PATH)).willReturn(created()))
        when:
            loginService.create(activeClientWithId)
        then:
            thrown(LoginServiceUnavailableException)
    }

    void 'should leave Keycloak alone when a client without a login is #action'() {
        when:
            change(loginService, activeClientWithId)
        then:
            wireMock.verify(0, putRequestedFor(urlPathEqualTo(LOGIN_PATH)))
            wireMock.verify(0, postRequestedFor(urlPathEqualTo(LOGINS_PATH)))
        where:
            action         | change
            'changed'      | UPDATE
            'switched off' | { LoginService service, Client client -> service.disable(client.id) }
    }

    void 'should report the name or email as refused when Keycloak does not accept it for #login'() {
        given:
            keycloakFindsLogins(logins)
            wireMock.stubFor(refusedCall.willReturn(badRequest()))
        when:
            change(loginService, activeClientWithId)
        then:
            LoginDetailsRefusedException e = thrown()
            e.message == "The login service doesn't accept this client's name or email."
            e.cause == null
        where:
            login               | logins                | refusedCall                       | change
            'a new login'       | '[]'                  | post(urlPathEqualTo(LOGINS_PATH)) | CREATE
            'an existing login' | '[{"id":"login-id"}]' | put(urlPathEqualTo(LOGIN_PATH))   | CREATE
            'a changed login'   | '[{"id":"login-id"}]' | put(urlPathEqualTo(LOGIN_PATH))   | UPDATE
    }

    void 'should report Keycloak as unavailable when it refuses to switch a login off'() {
        given:
            keycloakFindsLogins()
            wireMock.stubFor(put(urlPathEqualTo(LOGIN_PATH)).willReturn(badRequest()))
        when:
            loginService.disable(CLIENT_ID)
        then:
            thrown(LoginServiceUnavailableException)
    }

    void 'should refuse a fifth operation at once, and take four again after they #end'() {
        given:
            Semaphore entered = new Semaphore(0)
            Semaphore finish = new Semaphore(0)
            KeycloakClient waitingKeycloak = [
                getToken  : { String credentials, Map<String, ?> form ->
                    entered.release()
                    finish.tryAcquire(10, SECONDS)
                    answer()
                },
                findLogins: { String token, String username -> [] },
            ] as KeycloakClient
            LoginService limited = new LoginService(waitingKeycloak, new KeycloakProperties(clientSecret: SECRET))
            ExecutorService executor = Executors.newFixedThreadPool(4)
        expect:
            2.times {
                List<Future<?>> running = (1..4).collect { executor.submit { limited.disable(CLIENT_ID) } }
                assert entered.tryAcquire(4, 10, SECONDS)
                assert isRefusedAtOnce(limited, entered)
                finish.release(4)
                running.each { waitFor(it) }
            }
        cleanup:
            executor.shutdownNow()
        where:
            end       | answer
            'succeed' | { new KeycloakClient.Token(SERVICE_ACCOUNT_TOKEN) }
            'fail'    | { throw new RestClientException('failed') }
            'break'   | { throw new IllegalStateException('failed') }
    }

    void 'should log neither personal data nor secrets when the failure is #failure'() {
        given:
            wireMock.stubFor(call.willReturn(answer))
        and:
            ListAppender<ILoggingEvent> logged = new ListAppender<>().tap { start() }
            List<Logger> loggers = LOGGERS.collect { LoggerFactory.getLogger(it) as Logger }
            loggers.each {
                it.level = Level.DEBUG
                it.addAppender(logged)
            }
        when:
            loginService.create(activeClientWithId)
        then:
            ApiRequestException e = thrown()
            e.class == (failure ? LoginServiceUnavailableException : LoginDetailsRefusedException)
            !e.message.contains(CLIENT_EMAIL)
        and:
            String log = logged.list
                .collect { it.formattedMessage + ThrowableProxyUtil.asString(it.throwableProxy) }
                .join('\n')
            log.contains('Keycloak call failed') == (failure != null)
            failure == null || log.contains(failure)
            [CLIENT_EMAIL, SURNAME, SECRET, SERVICE_ACCOUNT_TOKEN].every { !log.contains(it) }
        cleanup:
            loggers.each {
                it.detachAppender(logged)
                it.level = null
            }
        where:
            call                                     | answer          || failure
            post(urlPathEqualTo(LOGINS_PATH))        | REFUSED_EMAIL   || null
            put(urlPathEqualTo(PASSWORD_EMAIL_PATH)) | REFUSED_EMAIL   || 'status 400 (BadRequest)'
            get(urlPathEqualTo(LOGINS_PATH))         | UNEXPECTED_JSON || '(MismatchedInputException)'
    }

    void 'should not show the secret on #uri'() {
        given:
            loginService.create(activeClientWithId)
        when:
            String content = mockMvc.perform(getPage(uri)).andReturn().response.contentAsString
        then:
            content.contains(setting)
            [CLIENT_EMAIL, SURNAME, SECRET, SERVICE_ACCOUNT_TOKEN, LOGIN_ID].every { !content.contains(it) }
        where:
            uri                     | setting
            '/actuator/env'         | 'keycloak.client-secret'
            '/actuator/configprops' | 'clientSecret'
            '/actuator/prometheus'  | 'http_client'
    }

    private static boolean isRefusedAtOnce(LoginService service, Semaphore entered) {
        try {
            service.disable(CLIENT_ID)
            false
        } catch (LoginServiceUnavailableException ignored) {
            entered.availablePermits() == 0
        }
    }

    private static void waitFor(Future<?> operation) {
        try {
            operation.get(10, SECONDS)
        } catch (ExecutionException ignored) {
        }
    }

    private void loginCreationIsRefused() {
        wireMock.stubFor(post(urlPathEqualTo(LOGINS_PATH))
            .willReturn(aResponse().withStatus(409).withBody('{"errorMessage":"User exists with same email"}')))
    }

    private void roleIsGivenAndEmailIsSentOnce() {
        wireMock.verify(1, postRequestedFor(urlPathEqualTo(LOGIN_ROLES_PATH))
            .withRequestBody(equalToJson("[${CLIENT_ROLE}]")))
        wireMock.verify(1, putRequestedFor(urlPathEqualTo(PASSWORD_EMAIL_PATH))
            .withQueryParam('client_id', equalTo('loans-web'))
            .withQueryParam('redirect_uri', equalTo('http://localhost:8080/login-demo.html'))
            .withQueryParam('lifespan', equalTo('86400'))
            .withRequestBody(equalToJson('["UPDATE_PASSWORD"]')))
    }

}
