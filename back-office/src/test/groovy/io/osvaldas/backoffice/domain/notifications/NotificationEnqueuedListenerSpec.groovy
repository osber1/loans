package io.osvaldas.backoffice.domain.notifications

import io.osvaldas.backoffice.AbstractSpec
import spock.lang.Subject

class NotificationEnqueuedListenerSpec extends AbstractSpec {

    NotificationOutboxService outboxService = Mock()

    @Subject
    NotificationEnqueuedListener listener = new NotificationEnqueuedListener(outboxService)

    void 'should not fail the request when the immediate relay fails'() {
        when:
            listener.onNotificationEnqueued(new NotificationEnqueuedEvent())
        then:
            1 * outboxService.relayPending() >> { throw new IllegalStateException('rabbit is down') }
        and:
            noExceptionThrown()
    }

}
