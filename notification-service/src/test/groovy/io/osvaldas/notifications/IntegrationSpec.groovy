package io.osvaldas.notifications

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

import org.springframework.amqp.core.AmqpTemplate
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.context.ApplicationContext
import org.springframework.test.util.ReflectionTestUtils

import groovy.json.JsonSlurper
import io.osvaldas.api.email.EmailMessage
import spock.lang.Shared
import spock.util.concurrent.PollingConditions

class IntegrationSpec extends AbstractIntegrationSpec {

    @Shared
    String clientId = 'clientId'

    @Shared
    String token = 'activation-token'

    @Shared
    String fullName = 'Name Surname'

    @Shared
    HttpClient httpClient = HttpClient.newHttpClient()

    @Autowired
    ApplicationContext applicationContext

    @Autowired
    AmqpTemplate amqpTemplate

    @Autowired
    @Qualifier('rabbitListenerContainerFactory')
    SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory

    PollingConditions conditions = new PollingConditions(timeout: 10)

    void setup() {
        send(mailpitRequest('/api/v1/messages').DELETE().build())
    }

    void 'should send email when message is consumed'() {
        given:
            EmailMessage message = new EmailMessage(clientId, fullName, receiverEmail, token)
        when:
            amqpTemplate.convertAndSend(exchangeName, routingKeys, message)
        then:
            conditions.eventually {
                List<Map> messages = mailpitMessages()
                assert messages.size() == 1
                Map email = mailpitGet("/api/v1/message/${messages[0].ID}")
                assert email.From.Address == emailSender
                assert email.To*.Address == [receiverEmail]
                assert email.Subject == emailSubject
                [email.Text, email.HTML].each { String body ->
                    assert body.contains("Hi ${fullName},")
                    assert body.contains("/api/v1/clients/${clientId}/activation?token=${token}")
                }
            }
    }

    void 'should dead-letter a message that keeps failing instead of retrying it forever'() {
        given:
            EmailMessage message = new EmailMessage(clientId, fullName, 'not an email address', token)
        when:
            amqpTemplate.convertAndSend(exchangeName, routingKeys, message)
        then:
            conditions.eventually {
                assert amqpTemplate.receive(deadLetterQueueName) != null
            }
        and:
            amqpTemplate.receive(queueName) == null
            mailpitMessages().isEmpty()
    }

    void 'should use a single json converting rabbit template and listener factory'() {
        expect:
            applicationContext.getBeansOfType(AmqpTemplate).size() == 1
            (amqpTemplate as RabbitTemplate).messageConverter instanceof JacksonJsonMessageConverter
            ReflectionTestUtils.getField(rabbitListenerContainerFactory, 'messageConverter')
                instanceof JacksonJsonMessageConverter
    }

    private static HttpRequest.Builder mailpitRequest(String path) {
        HttpRequest.newBuilder(URI.create(mailpitApiUrl(path)))
    }

    private List<Map> mailpitMessages() {
        mailpitGet('/api/v1/messages').messages as List<Map>
    }

    private Map mailpitGet(String path) {
        HttpResponse<String> response = send(mailpitRequest(path).GET().build())
        new JsonSlurper().parseText(response.body()) as Map
    }

    private HttpResponse<String> send(HttpRequest request) {
        httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    }

}
