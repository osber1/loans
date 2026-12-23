package io.osvaldas.backoffice.infra.configuration;

import static java.net.http.HttpClient.Version.HTTP_1_1;

import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.service.registry.ImportHttpServices;

import io.osvaldas.backoffice.domain.loans.RiskCheckerClient;
import io.osvaldas.backoffice.domain.logins.KeycloakClient;

@Configuration
@ImportHttpServices(group = "risk-checker", types = RiskCheckerClient.class)
@ImportHttpServices(group = "keycloak", types = KeycloakClient.class)
public class HttpClientsConfig {

    @Bean
    public ClientHttpRequestFactoryBuilder<?> http1Client() {
        return ClientHttpRequestFactoryBuilder.jdk().withHttpClientCustomizer(client -> client.version(HTTP_1_1));
    }

    @Bean
    public RestClientCustomizer errorsWithoutBody() {
        return builder -> builder.defaultStatusHandler(status -> !status.is2xxSuccessful(), (request, response) -> {
            HttpStatusCode status = response.getStatusCode();
            throw status.is5xxServerError()
                ? HttpServerErrorException.create(status, response.getStatusText(), response.getHeaders(), new byte[0], null)
                : HttpClientErrorException.create(status, response.getStatusText(), response.getHeaders(), new byte[0], null);
        });
    }

}
