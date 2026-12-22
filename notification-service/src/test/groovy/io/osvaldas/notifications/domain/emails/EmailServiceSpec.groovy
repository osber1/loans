package io.osvaldas.notifications.domain.emails

import org.springframework.mail.MailException
import org.springframework.mail.MailSendException
import org.springframework.mail.javamail.JavaMailSender

import io.osvaldas.notifications.infra.configuration.PropertiesConfig
import jakarta.mail.Session
import jakarta.mail.internet.MimeMessage
import spock.lang.Specification
import spock.lang.Subject

class EmailServiceSpec extends Specification {

    MailException failure = new MailSendException('mail server is down')

    JavaMailSender mailSender = Stub {
        createMimeMessage() >> new MimeMessage((Session) null)
        send(_ as MimeMessage) >> { throw failure }
    }

    PropertiesConfig config = Stub {
        senderAddress >> 'hello@osber.com'
        subject >> 'Confirm your email'
    }

    @Subject
    EmailService emailService = new EmailService(mailSender, config)

    void 'should preserve cause when email sending fails'() {
        when:
            emailService.send('receiver@email.com', new EmailContent('text', '<p>html</p>'))
        then:
            IllegalStateException e = thrown()
            e.message == 'Failed to send email.'
            e.cause.is(failure)
    }

}
