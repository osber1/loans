package io.osvaldas.backoffice.infra.rest

import static com.github.tomakehurst.wiremock.client.WireMock.created
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo
import static com.github.tomakehurst.wiremock.client.WireMock.get
import static com.github.tomakehurst.wiremock.client.WireMock.matching
import static com.github.tomakehurst.wiremock.client.WireMock.noContent
import static com.github.tomakehurst.wiremock.client.WireMock.okJson
import static com.github.tomakehurst.wiremock.client.WireMock.post
import static com.github.tomakehurst.wiremock.client.WireMock.put
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import static io.osvaldas.backoffice.infra.configuration.AsyncConfig.NOTIFICATION_RELAY_EXECUTOR
import static java.time.Clock.fixed
import static java.time.Instant.parse
import static java.time.ZoneId.of
import static org.springframework.http.HttpHeaders.AUTHORIZATION
import static org.springframework.http.HttpHeaders.LOCATION
import static org.springframework.http.MediaType.APPLICATION_JSON
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post as sendPost

import java.time.Clock

import org.springframework.amqp.core.Binding
import org.springframework.amqp.core.BindingBuilder
import org.springframework.amqp.core.DirectExchange
import org.springframework.amqp.core.Queue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.cache.CacheManager
import org.springframework.context.annotation.Bean
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.web.servlet.MockMvc
import org.testcontainers.containers.GenericContainer
import org.testcontainers.rabbitmq.RabbitMQContainer
import org.wiremock.spring.ConfigureWireMock
import org.wiremock.spring.EnableWireMock
import org.wiremock.spring.InjectWireMock

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder

import tools.jackson.databind.ObjectMapper

import io.osvaldas.api.clients.ClientRegisterRequest
import io.osvaldas.api.loans.LoanRequest
import io.osvaldas.api.risk.validation.RiskValidationResponse
import io.osvaldas.backoffice.AbstractSpec
import io.osvaldas.backoffice.AdminRequestsConfig
import io.osvaldas.backoffice.SharedPostgres
import io.osvaldas.backoffice.repositories.ClientRepository
import io.osvaldas.backoffice.repositories.LoanRepository
import io.osvaldas.backoffice.repositories.NotificationOutboxRepository
import spock.util.concurrent.PollingConditions

@ActiveProfiles('test')
@AutoConfigureMockMvc
@EnableWireMock([@ConfigureWireMock(baseUrlProperties = ['risk.checker.url', 'keycloak.url'])])
@ContextConfiguration(classes = [TestClockConfig, TestRabbitTopologyConfig, AdminRequestsConfig])
@SpringBootTest(properties = 'spring.main.allow-bean-definition-overriding=true')
abstract class AbstractControllerSpec extends AbstractSpec {

    static final String RISK_CHECKER_PATH = '/api/v1/validation'

    static final String KEYCLOAK_TOKEN_PATH = '/realms/loans/protocol/openid-connect/token'

    static final String LOGINS_PATH = '/admin/realms/loans/users'

    static final String CLIENT_ROLE_PATH = '/admin/realms/loans/roles/client'

    static final String LOGIN_ID = 'login-id'

    static final String LOGIN_PATH = "${LOGINS_PATH}/${LOGIN_ID}"

    static final String LOGIN_ROLES_PATH = "${LOGIN_PATH}/role-mappings/realm"

    static final String PASSWORD_EMAIL_PATH = "${LOGIN_PATH}/execute-actions-email"

    static final String SERVICE_ACCOUNT_TOKEN = 'service-account-token'

    static final String CLIENT_ROLE = '{"id":"role-id","name":"client"}'

    @ServiceConnection
    static RabbitMQContainer rabbitMQContainer = new RabbitMQContainer('rabbitmq:4.4.2-management-alpine')

    @ServiceConnection
    static GenericContainer redis = new GenericContainer<>('redis:8.12.2-alpine').withExposedPorts(6379)

    @ServiceConnection
    static GenericContainer postgres = SharedPostgres.INSTANCE

    @InjectWireMock
    WireMockServer wireMock

    @Autowired
    MockMvc mockMvc

    @Autowired
    ObjectMapper objectMapper

    @Autowired
    ClientRepository clientRepository

    @Autowired
    LoanRepository loanRepository

    @Autowired
    NotificationOutboxRepository notificationOutboxRepository

    @Autowired
    CacheManager cacheManager

    static {
        redis.start()
        rabbitMQContainer.start()
    }

    @Autowired
    @Qualifier(NOTIFICATION_RELAY_EXECUTOR)
    ThreadPoolTaskExecutor notificationRelayExecutor

    void setup() {
        keycloakAcceptsEverything()
    }

    void cleanup() {
        waitForNotificationRelay()
        notificationOutboxRepository.deleteAll()
        loanRepository.deleteAll()
        clientRepository.deleteAll()
        cacheManager.cacheNames.each { cacheManager.getCache(it).invalidate() }
    }

    void waitForNotificationRelay() {
        new PollingConditions(timeout: 10, delay: 0.01).eventually {
            assert notificationRelayExecutor.activeCount == 0 && notificationRelayExecutor.queueSize == 0
        }
    }

    void keycloakAcceptsEverything() {
        wireMock.stubFor(post(urlPathEqualTo(KEYCLOAK_TOKEN_PATH))
            .withBasicAuth('back-office', 'back-office-secret')
            .withFormParam('grant_type', equalTo('client_credentials'))
            .willReturn(okJson(/{"access_token":"${SERVICE_ACCOUNT_TOKEN}","expires_in":300}/)))
        keycloakFindsLogins('[]')
        [
            get(urlPathEqualTo(CLIENT_ROLE_PATH)).willReturn(okJson(CLIENT_ROLE)),
            post(urlPathEqualTo(LOGINS_PATH))
                .willReturn(created().withHeader(LOCATION, "http://keycloak${LOGIN_PATH}")),
            post(urlPathEqualTo(LOGIN_ROLES_PATH)).willReturn(noContent()),
            put(urlPathMatching("${LOGIN_PATH}.*")).willReturn(noContent()),
        ].each { wireMock.stubFor(it.withHeader(AUTHORIZATION, equalTo("Bearer ${SERVICE_ACCOUNT_TOKEN}"))) }
    }

    void keycloakFindsLogins(String logins = /[{"id":"${LOGIN_ID}"}]/) {
        wireMock.stubFor(get(urlPathEqualTo(LOGINS_PATH))
            .withHeader(AUTHORIZATION, equalTo("Bearer ${SERVICE_ACCOUNT_TOKEN}"))
            .withQueryParam('exact', equalTo('true'))
            .withQueryParam('username', matching('.+'))
            .willReturn(okJson(logins)))
    }

    void riskCheckerAnswers(RiskValidationResponse response) {
        riskCheckerAnswers(okJson(objectMapper.writeValueAsString(response)))
    }

    void riskCheckerAnswers(ResponseDefinitionBuilder response) {
        wireMock.stubFor(post(urlPathEqualTo(RISK_CHECKER_PATH)).willReturn(response))
    }

    MockHttpServletResponse registerClient() {
        mockMvc.perform(sendPost('/api/v1/clients')
            .content(objectMapper.writeValueAsString(buildClientRequest()))
            .contentType(APPLICATION_JSON))
            .andReturn().response
    }

    ClientRegisterRequest buildClientRequest() {
        new ClientRegisterRequest(NAME, SURNAME, CLIENT_EMAIL, CLIENT_PHONE_NUMBER, CLIENT_PERSONAL_CODE)
    }

    LoanRequest buildLoanRequest(BigDecimal loanAmount) {
        new LoanRequest(loanAmount, 12)
    }

    @TestConfiguration
    static class TestClockConfig {

        @Bean
        Clock clock() {
            fixed(parse('2021-10-12T10:10:10.00Z'), of('UTC'))
        }

    }

    @TestConfiguration
    static class TestRabbitTopologyConfig {

        static final String EXCHANGE = 'internal.exchange'

        static final String QUEUE = 'notification.queue'

        static final String ROUTING_KEY = 'internal.notification.routing-key'

        @Bean
        DirectExchange internalExchange() {
            new DirectExchange(EXCHANGE)
        }

        @Bean
        Queue notificationQueue() {
            new Queue(QUEUE)
        }

        @Bean
        Binding notificationBinding(DirectExchange internalExchange, Queue notificationQueue) {
            BindingBuilder.bind(notificationQueue).to(internalExchange).with(ROUTING_KEY)
        }

    }

}
