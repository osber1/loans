package io.osvaldas.api.tracing;

import static java.util.Objects.requireNonNull;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.OpenTelemetryTracingAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.server.observation.ServerRequestObservationContext;

import io.micrometer.observation.ObservationPredicate;
import io.opentelemetry.sdk.trace.samplers.Sampler;

@AutoConfiguration(before = OpenTelemetryTracingAutoConfiguration.class)
@ConditionalOnClass(Sampler.class)
public class RequestTracingAutoConfiguration {

    private static final String ACTUATOR_PATH = "/actuator";

    @Bean
    public Sampler requestSampler() {
        return new IncomingRequestSampler();
    }

    // Probes and metric scrapes are incoming requests too, so the sampler alone would record them
    @Bean
    public ObservationPredicate actuatorRequestsNotObserved() {
        return (name, context) -> !(context instanceof ServerRequestObservationContext request
            && isActuator(requireNonNull(request.getCarrier()).getRequestURI()));
    }

    private static boolean isActuator(String path) {
        return path.equals(ACTUATOR_PATH) || path.startsWith(ACTUATOR_PATH + "/");
    }
}
