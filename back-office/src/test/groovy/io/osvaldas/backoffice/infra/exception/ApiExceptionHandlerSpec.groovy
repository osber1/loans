package io.osvaldas.backoffice.infra.exception

import static org.springframework.http.HttpStatus.BAD_GATEWAY
import static org.springframework.http.HttpStatus.CONFLICT
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE

import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.ProblemDetail

import feign.FeignException
import io.osvaldas.backoffice.AbstractSpec
import spock.lang.Subject

class ApiExceptionHandlerSpec extends AbstractSpec {

    static final String DUPLICATE_PERSONAL_CODE = 'violates unique constraint "uk_client_personal_code"'

    static final String NOT_NULL_VIOLATION = 'null value in column "first_name" violates not-null constraint'

    @Subject
    ApiExceptionHandler handler = new ApiExceptionHandler()

    void 'should map data integrity violation to conflict with detail #detail'() {
        given:
            IllegalStateException databaseError = new IllegalStateException(cause as String)
        when:
            ProblemDetail problem = handler.handleDataIntegrityViolation(
                new DataIntegrityViolationException('could not execute statement', databaseError))
        then:
            problem.status == CONFLICT.value()
            problem.detail == detail
        where:
            cause                   || detail
            DUPLICATE_PERSONAL_CODE || CLIENT_ALREADY_EXIST
            NOT_NULL_VIOLATION      || ApiExceptionHandler.DATA_CONFLICT
            null                    || ApiExceptionHandler.DATA_CONFLICT
    }

    void 'should map feign exception with status #feignStatus to #expectedStatus'() {
        when:
            ProblemDetail problem = handler.handleFeignException(
                new FeignException(feignStatus, 'failed') { })
        then:
            problem.status == expectedStatus.value()
        where:
            feignStatus || expectedStatus
            500         || BAD_GATEWAY
            400         || BAD_GATEWAY
            -1          || SERVICE_UNAVAILABLE
    }

}
