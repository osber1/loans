package io.osvaldas.backoffice.infra.configuration;

import static jakarta.servlet.DispatcherType.ERROR;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.security.config.Customizer.withDefaults;
import static org.springframework.security.config.http.SessionCreationPolicy.STATELESS;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
public class SecurityConfig {

    private static final String ACTIVATION = "/api/v1/clients/{id}/activation";

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors,
                                                   @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer) {
        AuthenticationEntryPoint entryPoint = problemEntryPoint(errors);
        return withoutSessions(http)
            .authorizeHttpRequests(requests -> requests
                .dispatcherTypeMatchers(ERROR).permitAll()
                .requestMatchers(POST, "/api/v1/clients", ACTIVATION).permitAll()
                .requestMatchers(GET, ACTIVATION).permitAll()
                .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**", "/v3/api-docs.yaml").permitAll()
                .requestMatchers("/login-demo.html").permitAll()
                .requestMatchers("/", "/app/**").permitAll()
                .requestMatchers("/actuator/**").permitAll()
                .requestMatchers("/api/v1/me/**").hasRole("client")
                .anyRequest().hasRole("admin"))
            .oauth2ResourceServer(server -> server
                .jwt(withDefaults())
                .protectedResourceMetadata(metadata -> metadata
                    .protectedResourceMetadataCustomizer(resource -> resource.authorizationServer(issuer)))
                .authenticationEntryPoint(entryPoint)
                .accessDeniedHandler(problemAccessDeniedHandler(errors))
                .withObjectPostProcessor(handleEveryFailureWith(entryPoint)))
            .build();
    }

    // CSRF attacks need a login cookie, and back-office has none: every request carries its own token
    @SuppressWarnings("java:S4502")
    private static HttpSecurity withoutSessions(HttpSecurity http) {
        return http
            .csrf(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .sessionManagement(sessions -> sessions.sessionCreationPolicy(STATELESS));
    }

    private static AuthenticationEntryPoint problemEntryPoint(HandlerExceptionResolver errors) {
        AuthenticationEntryPoint bearer = new BearerTokenAuthenticationEntryPoint();
        return (request, response, e) -> {
            if (!(e instanceof AuthenticationServiceException)) {
                bearer.commence(request, response, e);
            }
            errors.resolveException(request, response, null, e);
        };
    }

    private static AccessDeniedHandler problemAccessDeniedHandler(HandlerExceptionResolver errors) {
        AccessDeniedHandler bearer = new BearerTokenAccessDeniedHandler();
        return (request, response, e) -> {
            bearer.handle(request, response, e);
            errors.resolveException(request, response, null, e);
        };
    }

    // By default the filter rethrows the failure to fetch Keycloak's keys, which ends in a 500
    private static ObjectPostProcessor<BearerTokenAuthenticationFilter> handleEveryFailureWith(AuthenticationEntryPoint entryPoint) {
        return new ObjectPostProcessor<>() {
            @Override
            public <O extends BearerTokenAuthenticationFilter> O postProcess(O filter) {
                filter.setAuthenticationFailureHandler(entryPoint::commence);
                return filter;
            }
        };
    }

}
