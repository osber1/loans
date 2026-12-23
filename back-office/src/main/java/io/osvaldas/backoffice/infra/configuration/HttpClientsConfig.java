package io.osvaldas.backoffice.infra.configuration;

import static org.springframework.boot.micrometer.tracing.autoconfigure.MicrometerTracingAutoConfiguration.SENDER_TRACING_OBSERVATION_HANDLER_ORDER;

import java.io.IOException;

import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.http.client.observation.ClientRequestObservationConvention;
import org.springframework.http.client.observation.DefaultClientRequestObservationConvention;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.service.registry.ImportHttpServices;

import io.micrometer.common.KeyValues;
import io.micrometer.observation.transport.SenderContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.handler.PropagatingSenderTracingObservationHandler;
import io.micrometer.tracing.propagation.Propagator;
import io.osvaldas.backoffice.domain.loans.RiskCheckerClient;
import io.osvaldas.backoffice.domain.logins.KeycloakClient;

@Configuration
@ImportHttpServices(group = "risk-checker", types = RiskCheckerClient.class)
@ImportHttpServices(group = "keycloak", types = KeycloakClient.class)
public class HttpClientsConfig {

    private static final byte[] NO_BODY = {};

    @Bean
    public RestClientCustomizer errorHandling() {
        return builder -> builder
            .requestInterceptor(HttpClientsConfig::executeAndReadStatus)
            .defaultStatusHandler(status -> !status.is2xxSuccessful(), (request, response) -> {
                throw exceptionWithoutBody(response);
            });
    }

    @Bean
    public ClientRequestObservationConvention observationWithoutUrl() {
        return new DefaultClientRequestObservationConvention() {
            @Override
            public KeyValues getHighCardinalityKeyValues(ClientRequestObservationContext context) {
                return KeyValues.empty();
            }
        };
    }

    @Bean
    @Order(SENDER_TRACING_OBSERVATION_HANDLER_ORDER)
    public PropagatingSenderTracingObservationHandler<?> tracingWithoutExceptionMessages(Tracer tracer,
                                                                                         Propagator propagator) {
        return new PropagatingSenderTracingObservationHandler<>(tracer, propagator) {
            @Override
            public void onError(SenderContext context) {
                if (context.getError() instanceof RestClientException e) {
                    getRequiredSpan(context).error(withoutDetails(e));
                } else {
                    super.onError(context);
                }
            }
        };
    }

    public static RestClientException withoutDetails(RestClientException e) {
        return e.getCause() == null ? e : new RestClientException(e.getMostSpecificCause().getClass().getSimpleName());
    }

    /** HttpURLConnection waits for the answer to a POST or PUT only here, so a timeout would look like an unreadable answer. */
    private static ClientHttpResponse executeAndReadStatus(HttpRequest request,
                                                           byte[] body,
                                                           ClientHttpRequestExecution execution) throws IOException {
        ClientHttpResponse response = execution.execute(request, body);
        try {
            response.getStatusCode();
        } catch (IllegalArgumentException e) {
            throw new IOException("The answer has no valid status", e);
        }
        return response;
    }

    private static RestClientResponseException exceptionWithoutBody(ClientHttpResponse response) throws IOException {
        HttpStatusCode status = response.getStatusCode();
        return status.is5xxServerError()
            ? HttpServerErrorException.create(status, response.getStatusText(), response.getHeaders(), NO_BODY, null)
            : HttpClientErrorException.create(status, response.getStatusText(), response.getHeaders(), NO_BODY, null);
    }

}
