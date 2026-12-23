package io.osvaldas.notifications.domain.emails

import org.springframework.mail.MailSendException
import org.springframework.mail.javamail.JavaMailSender

import io.osvaldas.notifications.infra.configuration.PropertiesConfig
import jakarta.mail.MessagingException
import jakarta.mail.SendFailedException
import jakarta.mail.Session
import jakarta.mail.internet.MimeMessage
import spock.lang.Specification
import spock.lang.Subject

class EmailServiceSpec extends Specification {

    static final String RECEIVER = 'john.doe+loans@example.com'

    static final EmailContent CONTENT = new EmailContent('text', '<p>html</p>')

    JavaMailSender mailSender = Stub {
        createMimeMessage() >> { new MimeMessage((Session) null) }
    }

    PropertiesConfig config = Stub {
        senderAddress >> 'hello@osber.com'
        subject >> 'Confirm your email'
    }

    @Subject
    EmailService emailService = new EmailService(mailSender, config)

    void 'should mask the address but keep the diagnosis when #reason'() {
        given:
            mailSender.send(_ as MimeMessage) >> { throw failure }
        when:
            emailService.send(RECEIVER, CONTENT)
        then:
            IllegalStateException e = thrown()
            e.message == 'Failed to send email.'
        and:
            String trace = printedStackTrace(e)
            !trace.toLowerCase().contains('john')
            trace.contains("Caused by: ${failure.class.name}: ")
            trace.contains(diagnosis)
        and: 'the frames of the original exception are kept'
            e.cause.stackTrace == failure.stackTrace
        where:
            reason                           | failure                                    || diagnosis
            'the server rejects the address' | rejection("<$RECEIVER> unknown")           || '550 5.1.1 <***> unknown'
            'the letter case differs'        | rejection("<${RECEIVER.toUpperCase()}>")   || '550 5.1.1 <***>'
            'only the local part is quoted'  | rejection('no user John.Doe+loans.')       || '550 5.1.1 no user ***.'
            'the tag is dropped'             | rejection('<john.doe@example.com>')        || '550 5.1.1 <***>'
            'an exception is suppressed'     | suppressedRejection()                      || 'IOException: Bad ***'
            'the exception is unexpected'    | new IllegalStateException("Bad $RECEIVER") || 'Bad ***'
    }

    void 'should still show that the mail server is down'() {
        given:
            mailSender.send(_ as MimeMessage) >> { throw serverDown() }
        when:
            emailService.send(RECEIVER, CONTENT)
        then:
            IllegalStateException e = thrown()
            String trace = printedStackTrace(e)
            trace.contains('MailSendException: Mail server connection failed')
            trace.contains("MessagingException: Couldn't connect to host, port: mailpit, 1025")
            trace.contains('Caused by: java.net.ConnectException: Connection refused')
    }

    void 'should mask the invalid address "#address"'() {
        when:
            emailService.send(address, CONTENT)
        then:
            IllegalStateException e = thrown()
            String trace = printedStackTrace(e)
            trace.contains("Caused by: jakarta.mail.internet.AddressException: $diagnosis")
            trace.contains('at jakarta.mail.internet.InternetAddress.')
        where:
            address             || diagnosis
            'alert test@@bad'   || 'Local address contains control or whitespace in string ``***\'\''
            ' alert test@@bad ' || 'Local address contains control or whitespace in string ``***\'\''
            'not an address'    || 'Local address contains control or whitespace in string ``***\'\''
            '@bad'              || 'Missing local name in string ``***\'\''
    }

    void 'should keep the exception types readable when the address is "#address"'() {
        given:
            mailSender.send(_ as MimeMessage) >> { throw rejection("<$address>") }
        when:
            emailService.send(address, CONTENT)
        then:
            IllegalStateException e = thrown()
            printedStackTrace(e).contains("Caused by: $type")
        where:
            address            || type
            ''                 || 'jakarta.mail.internet.AddressException: Illegal address'
            'mail@example.com' || 'org.springframework.mail.MailSendException'
    }

    private static MailSendException rejection(String reply) {
        new MailSendException([(new Object()): new SendFailedException(
            'Invalid Addresses', new SendFailedException("550 5.1.1 $reply"))])
    }

    private static MailSendException suppressedRejection() {
        MailSendException failure = new MailSendException('sending failed')
        failure.addSuppressed(new IOException("Bad $RECEIVER"))
        failure
    }

    private static MailSendException serverDown() {
        new MailSendException('Mail server connection failed', new MessagingException(
            "Couldn't connect to host, port: mailpit, 1025", new ConnectException('Connection refused')))
    }

    private static String printedStackTrace(Throwable throwable) {
        StringWriter trace = new StringWriter()
        throwable.printStackTrace(new PrintWriter(trace))
        trace
    }

}
