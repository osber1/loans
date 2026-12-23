package io.osvaldas.messages

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration

import spock.lang.Specification

class RabbitPropertiesSpec extends Specification {

    static final List<String> VALID_PROPERTIES = [
        'rabbitmq.exchanges.internal=internal.exchange',
        'rabbitmq.queues.notification=notification.queue',
        'rabbitmq.routing-keys.internal-notification=internal.notification.routing-key',
    ]

    ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(PropertiesConfiguration)

    void 'should bind valid properties'() {
        expect:
            runner.withPropertyValues(VALID_PROPERTIES as String[]).run { context ->
                assert !context.startupFailure
                assert context.getBean(RabbitProperties).queues.notification == 'notification.queue'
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

    void 'should fail to start when a nested property is blank'() {
        expect:
            runner.withPropertyValues(VALID_PROPERTIES as String[])
                .withPropertyValues('rabbitmq.queues.notification= ')
                .run { context ->
                    assert context.startupFailure
                }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RabbitProperties)
    static class PropertiesConfiguration {

    }

}
