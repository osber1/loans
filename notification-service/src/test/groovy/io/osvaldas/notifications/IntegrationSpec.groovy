package io.osvaldas.notifications

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

import org.springframework.amqp.core.AmqpTemplate
import org.springframework.beans.factory.annotation.Autowired

import groovy.json.JsonSlurper
import io.micrometer.core.instrument.MeterRegistry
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
    String receiverEmail = 'receiver@email.com'

    @Shared
    HttpClient httpClient = HttpClient.newHttpClient()

    @Autowired
    AmqpTemplate amqpTemplate

    @Autowired
    MeterRegistry registry

    PollingConditions conditions = new PollingConditions(timeout: 10)

    void setup() {
        send(mailpitRequest('/api/v1/messages').DELETE().build())
    }

    void 'should send email when message is consumed'() {
        given:
            EmailMessage message = new EmailMessage(clientId, fullName, receiverEmail, token)
            long sentBefore = emails('sent')
            long failedBefore = emails('failed')
        when:
            amqpTemplate.convertAndSend(exchangeName, routingKeys, message)
        then:
            conditions.eventually {
                List<Map> messages = mailpitMessages()
                assert messages.size() == 1
                Map email = mailpitGet("/api/v1/message/${messages[0].ID}")
                assert email.From.Address == 'hello@osber.com'
                assert email.To*.Address == [receiverEmail]
                assert email.Subject == 'Confirm your email'
                [email.Text, email.HTML].each { String body ->
                    assert body.contains("Hi ${fullName},")
                    assert body.contains("/api/v1/clients/${clientId}/activation?token=${token}")
                }
                assert emails('sent') == sentBefore + 1
            }
        and:
            emails('failed') == failedBefore
    }

    void 'should dead-letter a message that keeps failing instead of retrying it forever'() {
        given:
            EmailMessage message = new EmailMessage(clientId, fullName, 'not an email address', token)
            long sentBefore = emails('sent')
            long failedBefore = emails('failed')
        when:
            amqpTemplate.convertAndSend(exchangeName, routingKeys, message)
        then:
            conditions.eventually {
                assert amqpTemplate.receive(deadLetterQueueName) != null
            }
        and:
            amqpTemplate.receive(queueName) == null
            mailpitMessages().isEmpty()
        and: 'the first attempt and both retries are counted'
            emails('failed') == failedBefore + 3
            emails('sent') == sentBefore
    }

    private static HttpRequest.Builder mailpitRequest(String path) {
        HttpRequest.newBuilder(URI.create(mailpitApiUrl(path)))
    }

    private long emails(String outcome) {
        registry.get('notification.emails').tag('outcome', outcome).counter().count()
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
