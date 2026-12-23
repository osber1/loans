package io.osvaldas.backoffice.infra.exception

import static io.osvaldas.backoffice.infra.exception.ApiExceptionHandler.DATABASE_UNAVAILABLE
import static java.util.concurrent.CompletableFuture.supplyAsync
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE
import static org.springframework.http.MediaType.APPLICATION_JSON
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

import java.util.concurrent.CompletableFuture

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.transaction.support.TransactionTemplate

import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec
import spock.util.concurrent.PollingConditions

class DatabaseConnectionLossSpec extends AbstractControllerSpec {

    static final String TERMINATE_BLOCKED_CONNECTION =
        "select pg_terminate_backend(pid) from pg_stat_activity where wait_event_type = 'Lock'"

    @Autowired
    TransactionTemplate transactionTemplate

    @Autowired
    JdbcTemplate jdbcTemplate

    void 'should answer that the service is unavailable when the connection is lost in the middle of a transaction'() {
        when: 'the registration waits for another transaction with the same client'
            CompletableFuture<MockHttpServletResponse> registration = transactionTemplate.execute {
                clientRepository.saveAndFlush(registeredClientWithId)
                CompletableFuture<MockHttpServletResponse> blocked = supplyAsync { registerClient() }
                new PollingConditions(timeout: 10).eventually {
                    assert jdbcTemplate.queryForList(TERMINATE_BLOCKED_CONNECTION, Boolean) == [true]
                }
                blocked
            }
            MockHttpServletResponse response = registration.join()
        then:
            response.status == SERVICE_UNAVAILABLE.value()
            objectMapper.readValue(response.contentAsString, Map).detail == DATABASE_UNAVAILABLE
    }

    private MockHttpServletResponse registerClient() {
        mockMvc.perform(post('/api/v1/clients')
            .content(objectMapper.writeValueAsString(
                buildClientRequest(NAME, SURNAME, CLIENT_PERSONAL_CODE, CLIENT_EMAIL, CLIENT_PHONE_NUMBER)))
            .contentType(APPLICATION_JSON))
            .andReturn().response
    }

}
