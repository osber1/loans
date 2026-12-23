package io.osvaldas.backoffice.infra.exception

import static org.springframework.http.HttpStatus.BAD_GATEWAY
import static org.springframework.http.HttpStatus.CONFLICT
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE

import java.sql.SQLException
import java.sql.SQLTransientConnectionException

import org.hibernate.TransactionException
import org.springframework.core.NestedRuntimeException
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.redis.RedisConnectionFailureException
import org.springframework.http.ProblemDetail
import org.springframework.jdbc.CannotGetJdbcConnectionException
import org.springframework.orm.jpa.JpaSystemException
import org.springframework.transaction.CannotCreateTransactionException
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClientException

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

    void 'should map #exception.class.simpleName to #expectedStatus'() {
        when:
            ProblemDetail problem = handler.handleRestClientException(exception)
        then:
            problem.status == expectedStatus.value()
        where:
            exception                             || expectedStatus
            new RestClientException('failed')     || BAD_GATEWAY
            new ResourceAccessException('failed') || SERVICE_UNAVAILABLE
    }

    void 'should map #type.simpleName caused by #cause to service unavailable'() {
        when:
            ProblemDetail problem = handler.handleDatabaseFailure(databaseFailure(type, cause))
        then:
            problem.status == SERVICE_UNAVAILABLE.value()
            problem.detail == ApiExceptionHandler.DATABASE_UNAVAILABLE
        where:
            type                               | cause
            CannotCreateTransactionException   | new SQLTransientConnectionException('timed out')
            CannotGetJdbcConnectionException   | new SQLTransientConnectionException('timed out')
            DataAccessResourceFailureException | new SQLException('connection failure', '08006')
            DataAccessResourceFailureException | new SQLException('admin shutdown', '57P01')
            JpaSystemException                 | new SQLException('admin shutdown', '57P01')
            JpaSystemException                 | new TransactionException('rollback', new SQLException('closed'))
    }

    void 'should leave #type.simpleName caused by #cause to the default error handling'() {
        given:
            NestedRuntimeException exception = databaseFailure(type, cause)
        when:
            handler.handleDatabaseFailure(exception)
        then:
            NestedRuntimeException e = thrown()
            e.is(exception)
        where:
            type                               | cause
            RedisConnectionFailureException    | new ConnectException('refused')
            DataAccessResourceFailureException | new SQLException('disk full', '53100')
            JpaSystemException                 | new SQLException('internal error', 'XX000')
            JpaSystemException                 | new SQLException('no state')
            JpaSystemException                 | new TransactionException('marked for rollback')
    }

    private static NestedRuntimeException databaseFailure(Class type, Exception cause) {
        type == JpaSystemException
            ? new JpaSystemException(new RuntimeException(cause))
            : type.newInstance('failed', cause)
    }

}
