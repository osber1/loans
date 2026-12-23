package io.osvaldas.backoffice.infra.exception

import static io.osvaldas.backoffice.infra.exception.ApiExceptionHandler.DATABASE_UNAVAILABLE
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

import java.time.Duration

import org.spockframework.spring.SpringBean
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc

import net.ttddyy.observation.boot.autoconfigure.DataSourceNameResolver
import tools.jackson.databind.ObjectMapper

import io.osvaldas.backoffice.AbstractSpec
import io.osvaldas.backoffice.AdminRequestsConfig

/** The properties after the URL let the application start without a database. */
@ActiveProfiles('test')
@AutoConfigureMockMvc
@Import(AdminRequestsConfig)
@SpringBootTest(properties = [
    'spring.datasource.url=jdbc:postgresql://localhost:1/loans',
    'spring.datasource.hikari.initialization-fail-timeout=-1',
    'spring.liquibase.enabled=false',
    'spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect',
    'spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false',
])
class DatabaseOutageSpec extends AbstractSpec {

    /** The default one waits for a connection, which slows the start down. */
    @SpringBean
    DataSourceNameResolver nameResolver = Stub()

    @Autowired
    MockMvc mockMvc

    @Autowired
    ObjectMapper objectMapper

    void 'should answer quickly that the service is unavailable when the database is down'() {
        given:
            long start = System.nanoTime()
        when:
            MockHttpServletResponse response = mockMvc.perform(get('/api/v1/clients')).andReturn().response
        then:
            response.status == SERVICE_UNAVAILABLE.value()
            response.contentType.startsWith('application/problem+json')
            objectMapper.readValue(response.contentAsString, Map).detail == DATABASE_UNAVAILABLE
        and:
            Duration.ofNanos(System.nanoTime() - start) < Duration.ofSeconds(5)
    }

}
