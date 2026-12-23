package io.osvaldas.api.email

import spock.lang.Specification

class EmailMessageSpec extends Specification {

    void 'should print only the client id'() {
        expect:
            new EmailMessage('client-1', 'John Doe', 'john@example.com', 'secret-token') as String ==
                'EmailMessage[clientId=client-1]'
    }

}
