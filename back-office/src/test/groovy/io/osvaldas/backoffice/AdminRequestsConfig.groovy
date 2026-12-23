package io.osvaldas.backoffice

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.security.core.authority.SimpleGrantedAuthority

/** Logs in every request of the autowired MockMvc as an admin. */
@TestConfiguration
class AdminRequestsConfig {

    @Bean
    MockMvcBuilderCustomizer adminRequests() {
        return { builder ->
            builder.defaultRequest(get('/').with(jwt().authorities(new SimpleGrantedAuthority('ROLE_admin'))))
        }
    }

}
