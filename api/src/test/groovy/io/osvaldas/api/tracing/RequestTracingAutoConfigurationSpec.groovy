package io.osvaldas.api.tracing

import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.context.annotation.ImportCandidates
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.OpenTelemetryTracingAutoConfiguration
import org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetrySdkAutoConfiguration
import org.springframework.boot.test.context.FilteredClassLoader
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.http.server.observation.ServerRequestObservationContext
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationPredicate
import io.opentelemetry.sdk.trace.samplers.Sampler
import spock.lang.Specification

class RequestTracingAutoConfigurationSpec extends Specification {

    ObservationPredicate predicate = new RequestTracingAutoConfiguration().actuatorRequestsNotObserved()

    void 'should observe #path: #observed'() {
        given:
            ServerRequestObservationContext context = new ServerRequestObservationContext(
                new MockHttpServletRequest('GET', path), new MockHttpServletResponse())
        expect:
            predicate.test('http.server.requests', context) == observed
        where:
            path                      || observed
            '/actuator'               || false
            '/actuator/health'        || false
            '/api/v1/clients'         || true
            '/api/v1/actuator-report' || true
            '/actuator-report'        || true
    }

    void 'should observe what is not an incoming request'() {
        expect:
            predicate.test('tasks.scheduled.execution', new Observation.Context())
    }

    void 'should be registered as an auto-configuration'() {
        expect:
            ImportCandidates.load(AutoConfiguration, getClass().classLoader).candidates
                .contains(RequestTracingAutoConfiguration.name)
    }

    void 'should replace the sampler of Spring Boot'() {
        given:
            ApplicationContextRunner runner = new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(
                OpenTelemetrySdkAutoConfiguration, OpenTelemetryTracingAutoConfiguration,
                RequestTracingAutoConfiguration))
        expect:
            runner.run { context ->
                assert context.getBeansOfType(Sampler).values()*.class == [IncomingRequestSampler]
                assert context.containsBean('actuatorRequestsNotObserved')
            }
    }

    void 'should back off without the tracing SDK'() {
        given:
            ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RequestTracingAutoConfiguration))
                .withClassLoader(new FilteredClassLoader(Sampler))
        expect:
            runner.run { context ->
                assert context.startupFailure == null
                assert !context.containsBean('requestSampler')
                assert !context.containsBean('actuatorRequestsNotObserved')
            }
    }

}
