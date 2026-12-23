package io.osvaldas.backoffice.repositories

import static io.osvaldas.api.clients.Status.ACTIVE
import static io.osvaldas.api.loans.Status.OPEN
import static org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace.NONE

import java.time.ZonedDateTime

import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.cache.CacheManager
import org.springframework.cache.annotation.EnableCaching
import org.springframework.cache.concurrent.ConcurrentMapCacheManager
import org.springframework.context.annotation.Bean
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration
import org.testcontainers.containers.GenericContainer

import io.osvaldas.backoffice.SharedPostgres
import io.osvaldas.backoffice.repositories.entities.Client
import io.osvaldas.backoffice.repositories.entities.Loan
import spock.lang.Specification

@DataJpaTest
@ActiveProfiles('test')
@AutoConfigureTestDatabase(replace = NONE)
@ContextConfiguration(classes = TestCacheConfig)
abstract class AbstractDatabaseSpec extends Specification {

    @ServiceConnection
    static GenericContainer postgreSQLContainer = SharedPostgres.INSTANCE

    static final ZonedDateTime DATE = ZonedDateTime.parse('2022-01-05T10:00:00Z')

    static final String INVALID_CLIENT_ID = 'invalidClientId'

    static final String VALID_CLIENT_ID = 'validClientId'

    static final String VALID_PERSONAL_CODE = '12345678911'

    static final String INVALID_PERSONAL_CODE = '12345678910'

    Client client = createClient()

    Loan loan = createLoan()

    private static Loan createLoan() {
        new Loan().tap {
            amount = 10.00
            interestRate = 10.00
            termInMonths = 10
            createdAt = DATE
            status = OPEN
        }
    }

    private static Client createClient() {
        new Client().tap {
            id = VALID_CLIENT_ID
            firstName = 'Test'
            lastName = 'User'
            email = 'user@mail.com'
            phoneNumber = '+37062541365'
            personalCode = VALID_PERSONAL_CODE
            status = ACTIVE
        }
    }

    @EnableCaching
    @TestConfiguration
    static class TestCacheConfig {

        @Bean
        CacheManager cacheManager() {
            new ConcurrentMapCacheManager('LoanResponse')
        }

    }

}
