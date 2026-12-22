package io.osvaldas.risk.infra.rest.validation

import static io.osvaldas.api.risk.validation.RiskRejectionReason.AMOUNT_EXCEEDS as AMOUNT_EXCEEDS_REASON
import static io.osvaldas.api.risk.validation.RiskRejectionReason.FORBIDDEN_TIME
import static io.osvaldas.api.risk.validation.RiskRejectionReason.LOAN_LIMIT_EXCEEDS as LOAN_LIMIT_EXCEEDS_REASON
import static io.osvaldas.api.util.ExceptionMessages.AMOUNT_EXCEEDS
import static io.osvaldas.api.util.ExceptionMessages.LOAN_LIMIT_EXCEEDS
import static io.osvaldas.api.util.ExceptionMessages.RISK_TOO_HIGH
import static java.time.Clock.fixed
import static java.time.Instant.parse
import static java.time.ZoneId.of
import static org.springframework.http.HttpStatus.BAD_REQUEST
import static org.springframework.http.HttpStatus.OK
import static org.springframework.http.MediaType.APPLICATION_JSON
import static org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

import java.time.Clock

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc

import tools.jackson.databind.ObjectMapper

import groovy.json.JsonBuilder
import io.osvaldas.api.risk.validation.RiskValidationResponse
import spock.lang.Specification

@SpringBootTest
@AutoConfigureMockMvc
class RiskValidationControllerSpec extends Specification {

    static final String DAY = '2022-10-12T10:10:10Z'

    static final String NIGHT = '2022-10-12T04:10:10Z'

    static final String NIGHT_FORBIDDEN = RISK_TOO_HIGH.formatted('00:00', '06:00')

    @Autowired
    MockMvc mockMvc

    @Autowired
    ObjectMapper objectMapper

    void 'should accept a loan of #amount requested at #requestedAt'() {
        when:
            MockHttpServletResponse response = postValidationRequest(buildRequest(amount, 1, requestedAt))
        then:
            response.status == OK.value()
            readValidationResponse(response) == RiskValidationResponse.passed()
        where:
            amount | requestedAt
            100.00 | null
            100.00 | DAY
            50.00  | NIGHT
    }

    void 'should reject with #reason when #amount is requested at #requestedAt after #loansTakenToday other loans'() {
        when:
            MockHttpServletResponse response = postValidationRequest(buildRequest(amount, loansTakenToday, requestedAt))
        then:
            response.status == OK.value()
            readValidationResponse(response) == RiskValidationResponse.rejected(reason, message)
        where:
            amount | loansTakenToday | requestedAt || reason                    | message
            100.01 | 1               | DAY         || AMOUNT_EXCEEDS_REASON     | AMOUNT_EXCEEDS
            100.00 | 1               | NIGHT       || FORBIDDEN_TIME            | NIGHT_FORBIDDEN
            50.00  | 2               | DAY         || LOAN_LIMIT_EXCEEDS_REASON | LOAN_LIMIT_EXCEEDS
            100.01 | 2               | DAY         || AMOUNT_EXCEEDS_REASON     | AMOUNT_EXCEEDS
    }

    void 'should return bad request when request is invalid: #description'() {
        when:
            MockHttpServletResponse response = postValidationRequest(body)
        then:
            response.status == BAD_REQUEST.value()
            MediaType.parseMediaType(response.contentType).isCompatibleWith(APPLICATION_PROBLEM_JSON)
        and:
            objectMapper.readValue(response.contentAsString, Map).status == BAD_REQUEST.value()
        where:
            body                                               | description
            [loanId: 1, amount: 50, loansTakenToday: 0]        | 'missing client id'
            [loanId: 1, clientId: '', amount: 50, loansTakenToday: 0] | 'empty client id'
            [clientId: 'c', amount: 50, loansTakenToday: 0]    | 'missing loan id'
            [loanId: 1, clientId: 'c', loansTakenToday: 0]     | 'missing amount'
            [loanId: 1, clientId: 'c', amount: 0, loansTakenToday: 0] | 'zero amount'
            [loanId: 1, clientId: 'c', amount: 50]             | 'missing loans taken today'
            [loanId: 1, clientId: 'c', amount: 50, loansTakenToday: -1] | 'negative loans taken today'
            '{not json'                                        | 'malformed body'
    }

    private static Map buildRequest(BigDecimal amount, long loansTakenToday, String requestedAt) {
        [loanId: 1, clientId: 'clientId', amount: amount, loansTakenToday: loansTakenToday, requestedAt: requestedAt]
    }

    private MockHttpServletResponse postValidationRequest(Object body) {
        mockMvc.perform(post('/api/v1/validation')
            .content(body instanceof String ? body : new JsonBuilder(body) as String)
            .contentType(APPLICATION_JSON))
            .andReturn().response
    }

    private RiskValidationResponse readValidationResponse(MockHttpServletResponse response) {
        objectMapper.readValue(response.contentAsString, RiskValidationResponse)
    }

    @TestConfiguration
    static class TestClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            fixed(parse(DAY), of('UTC'))
        }

    }

}
