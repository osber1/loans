package io.osvaldas.backoffice.infra.tracing

import static com.github.tomakehurst.wiremock.client.WireMock.badRequest
import static com.github.tomakehurst.wiremock.client.WireMock.get
import static com.github.tomakehurst.wiremock.client.WireMock.noContent
import static com.github.tomakehurst.wiremock.client.WireMock.okJson
import static com.github.tomakehurst.wiremock.client.WireMock.put
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import static io.opentelemetry.api.trace.SpanKind.CLIENT
import static io.opentelemetry.api.trace.SpanKind.SERVER
import static io.opentelemetry.api.trace.StatusCode.ERROR
import static java.util.concurrent.CompletableFuture.supplyAsync
import static org.springframework.http.HttpStatus.CONFLICT
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE
import static org.springframework.http.MediaType.APPLICATION_JSON
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

import java.util.concurrent.CompletableFuture

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.support.TransactionTemplate

import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import io.opentelemetry.sdk.trace.SpanProcessor
import io.opentelemetry.sdk.trace.data.SpanData
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec
import spock.util.concurrent.PollingConditions

@ContextConfiguration(classes = TestSpanConfig)
@TestPropertySource(properties = 'management.tracing.export.enabled=true')
class QueryTracingSpec extends AbstractControllerSpec {

    static final AttributeKey<String> SQL = AttributeKey.stringKey('jdbc.query[0]')

    static final String BLOCKED_QUERIES = "select count(*) from pg_stat_activity where wait_event_type = 'Lock'"

    @Autowired
    InMemorySpanExporter spanExporter

    @Autowired
    TransactionTemplate transactionTemplate

    @Autowired
    JdbcTemplate jdbcTemplate

    void setup() {
        spanExporter.reset()
    }

    void 'should export the queries of a request in its trace without personal data'() {
        when:
            MockHttpServletResponse response = registerClient()
            waitForNotificationRelay()
        then:
            response.status < 300
        and:
            List<SpanData> spans = spanExporter.finishedSpanItems
            SpanData requestSpan = spans.find { it.kind == SERVER }
            List<SpanData> querySpans = spans.findAll { it.name == 'query' }
            querySpans.any { it.attributes.get(SQL).startsWith('insert into client ') }
            querySpans.every {
                it.attributes.get(SQL) && it.endEpochNanos > it.startEpochNanos && it.traceId == requestSpan.traceId
            }
        and: 'no connection, result set or generated keys'
            spans.findAll { it.attributes.asMap().keySet().any { key -> key.key.startsWith('jdbc.') } } == querySpans
        and:
            hasNoPersonalData(spans)
    }

    void 'should not export the steps of Spring Security'() {
        when:
            registerClient()
        then:
            spanExporter.finishedSpanItems.any { it.kind == SERVER }
            !spanExporter.finishedSpanItems.any { it.name =~ /security|authenticate|authorize/ }
    }

    void 'should not export the queries outside a request'() {
        when:
            clientRepository.existsByPersonalCode(CLIENT_PERSONAL_CODE)
        then:
            spanExporter.finishedSpanItems.empty
    }

    void 'should export a unique constraint violation without personal data'() {
        when: 'the same client is registered while another transaction has not committed it yet'
            CompletableFuture<MockHttpServletResponse> registration = transactionTemplate.execute {
                clientRepository.saveAndFlush(registeredClientWithId)
                CompletableFuture<MockHttpServletResponse> blocked = supplyAsync { registerClient() }
                new PollingConditions(timeout: 10).eventually {
                    assert jdbcTemplate.queryForObject(BLOCKED_QUERIES, Long) == 1
                }
                blocked
            }
            MockHttpServletResponse response = registration.join()
        then:
            response.status == CONFLICT.value()
            response.contentAsString.contains(CLIENT_ALREADY_EXIST)
        and:
            List<SpanData> spans = spanExporter.finishedSpanItems
            SpanData failedQuery = spans.find { it.name == 'query' && it.status.statusCode == ERROR }
            failedQuery.attributes.get(SQL).startsWith('insert into client ')
            describe(failedQuery).contains('uk_client_personal_code')
        and:
            hasNoPersonalData(spans)
    }

    void 'should export the calls to Keycloak without personal data or the token when one #problem'() {
        given:
            clientRepository.save(activeClientWithId)
            wireMock.stubFor(call.willReturn(answer))
        when:
            MockHttpServletResponse response = mockMvc.perform(post('/api/v1/clients/{id}/login-email', CLIENT_ID))
                .andReturn().response
        then:
            response.status == SERVICE_UNAVAILABLE.value()
        and:
            List<SpanData> spans = spanExporter.finishedSpanItems
            List<SpanData> calls = spans.findAll { it.kind == CLIENT && it.name.startsWith('http ') }
            calls.size() == count
            calls.every { !describe(it).contains(CLIENT_ID) && !describe(it).contains(LOGIN_ID) }
            hasNoPersonalData(spans)
            spans.every {
                !describe(it).contains(SERVICE_ACCOUNT_TOKEN) && !describe(it).contains('back-office-secret')
            }
        where:
            problem         | call                                     | answer                             || count
            'is refused'    | put(urlPathEqualTo(PASSWORD_EMAIL_PATH)) | badRequest().withBody(CLIENT_EMAIL) || 6
            'is too slow'   | put(urlPathEqualTo(PASSWORD_EMAIL_PATH)) | noContent().withFixedDelay(2000)   || 6
            'is unreadable' | get(urlPathEqualTo(LOGINS_PATH))         | okJson(/["${CLIENT_EMAIL}"]/)       || 2
    }

    private static boolean hasNoPersonalData(List<SpanData> spans) {
        spans.every { !describe(it).contains(CLIENT_PERSONAL_CODE) && !describe(it).contains(CLIENT_EMAIL) }
    }

    private static String describe(SpanData span) {
        [span.name, span.attributes, span.events*.name, span.events*.attributes, span.status].toString()
    }

    private MockHttpServletResponse registerClient() {
        mockMvc.perform(post('/api/v1/clients')
            .content(objectMapper.writeValueAsString(
                buildClientRequest(NAME, SURNAME, CLIENT_PERSONAL_CODE, CLIENT_EMAIL, CLIENT_PHONE_NUMBER)))
            .contentType(APPLICATION_JSON))
            .andReturn().response
    }

    @TestConfiguration
    static class TestSpanConfig {

        @Bean
        InMemorySpanExporter inMemorySpanExporter() {
            InMemorySpanExporter.create()
        }

        @Bean
        SpanProcessor inMemorySpanProcessor(InMemorySpanExporter inMemorySpanExporter) {
            SimpleSpanProcessor.create(inMemorySpanExporter)
        }

    }

}
