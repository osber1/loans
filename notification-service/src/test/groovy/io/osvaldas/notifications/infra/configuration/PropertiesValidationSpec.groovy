package io.osvaldas.notifications.infra.configuration

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration

import spock.lang.Specification

class PropertiesValidationSpec extends Specification {

    static final List<String> VALID_PROPERTIES = [
        'email.senderAddress=hello@osber.com',
        'email.subject=Confirm your email',
        'email.activationLink=http://localhost:8080/api/v1/clients/%s/activation?token=%s',
    ]

    ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(PropertiesConfiguration)

    void 'should bind valid properties'() {
        expect:
            runner.withPropertyValues(VALID_PROPERTIES as String[]).run { context ->
                assert !context.startupFailure
                assert context.getBean(PropertiesConfig).activationLink.contains('/clients/')
            }
    }

    void 'should fail to start when #property is missing'() {
        given:
            List<String> properties = VALID_PROPERTIES.findAll { !it.startsWith("${property}=") }
        expect:
            runner.withPropertyValues(properties as String[]).run { context ->
                assert context.startupFailure
            }
        where:
            property << VALID_PROPERTIES.collect { it.substring(0, it.indexOf('=')) }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(PropertiesConfig)
    static class PropertiesConfiguration {

    }

}
