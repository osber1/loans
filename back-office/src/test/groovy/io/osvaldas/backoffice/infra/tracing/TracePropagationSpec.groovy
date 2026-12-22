package io.osvaldas.backoffice.infra.tracing

import static com.github.tomakehurst.wiremock.client.WireMock.matching
import static com.github.tomakehurst.wiremock.client.WireMock.okJson
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import static io.osvaldas.backoffice.infra.rest.AbstractControllerSpec.TestRabbitTopologyConfig.QUEUE
import static org.springframework.http.HttpStatus.OK
import static org.springframework.http.MediaType.APPLICATION_JSON
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

import org.springframework.amqp.core.Message
import org.springframework.amqp.rabbit.core.RabbitAdmin
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder

import com.github.tomakehurst.wiremock.client.WireMock

import io.osvaldas.api.risk.validation.RiskValidationResponse
import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec

class TracePropagationSpec extends AbstractControllerSpec {

    static final String TRACE_ID = '0af7651916cd43dd8448eb211c80319c'

    static final String PROXY_SPAN_ID = 'b7ad6b7169203331'

    @Autowired
    RabbitAdmin rabbitAdmin

    @Autowired
    RabbitTemplate rabbitTemplate

    void 'should continue the incoming trace on the call to risk checker when its sampled flag is #flags'() {
        given:
            clientRepository.save(activeClientWithId)
            wireMock.stubFor(WireMock.post(urlPathEqualTo('/api/v1/validation'))
                .willReturn(okJson(objectMapper.writeValueAsString(RiskValidationResponse.passed()))))
        when:
            MockHttpServletResponse response = perform(
                post('/api/v1/loans').param('clientId', CLIENT_ID), buildLoanRequest(100.0), flags)
        then:
            response.status == OK.value()
        and:
            wireMock.verify(1, postRequestedFor(urlPathEqualTo('/api/v1/validation'))
                .withHeader('traceparent', matching(continuedTrace(flags))))
        where:
            flags << ['01', '00']
    }

    void 'should start a sampled trace when the request has none'() {
        given:
            clientRepository.save(activeClientWithId)
            wireMock.stubFor(WireMock.post(urlPathEqualTo('/api/v1/validation'))
                .willReturn(okJson(objectMapper.writeValueAsString(RiskValidationResponse.passed()))))
        when:
            MockHttpServletResponse response = mockMvc.perform(post('/api/v1/loans')
                .param('clientId', CLIENT_ID)
                .content(objectMapper.writeValueAsString(buildLoanRequest(100.0)))
                .contentType(APPLICATION_JSON))
                .andReturn().response
        then:
            response.status == OK.value()
        and: 'the sampled bit is set, next to which the SDK may set the one for a random trace id'
            wireMock.verify(1, postRequestedFor(urlPathEqualTo('/api/v1/validation'))
                .withHeader('traceparent', matching('00-[0-9a-f]{32}-[0-9a-f]{16}-0[13]')))
    }

    void 'should continue the incoming trace in the notification message'() {
        given:
            rabbitAdmin.purgeQueue(QUEUE)
        when:
            MockHttpServletResponse response = perform(post('/api/v1/clients'),
                buildClientRequest(NAME, SURNAME, CLIENT_PERSONAL_CODE, CLIENT_EMAIL, CLIENT_PHONE_NUMBER), '01')
        then:
            response.status < 300
        and:
            Message message = rabbitTemplate.receive(QUEUE, 5000L)
            message.messageProperties.headers['traceparent'] ==~ continuedTrace('01')
    }

    private static String continuedTrace(String flags) {
        "00-${TRACE_ID}-(?!${PROXY_SPAN_ID})[0-9a-f]{16}-${flags}"
    }

    private MockHttpServletResponse perform(MockHttpServletRequestBuilder request, Object body, String flags) {
        mockMvc.perform(request
            .header('traceparent', "00-${TRACE_ID}-${PROXY_SPAN_ID}-${flags}")
            .content(objectMapper.writeValueAsString(body))
            .contentType(APPLICATION_JSON))
            .andReturn().response
    }

}
