package io.osvaldas.backoffice

import java.util.concurrent.CopyOnWriteArrayList

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.event.EventListener

import io.osvaldas.backoffice.domain.loans.LoanRequestedEvent
import io.osvaldas.backoffice.domain.postpones.LoanPostponedEvent

@TestConfiguration
class PublishedEvents {

    final List<Object> events = new CopyOnWriteArrayList<>()

    @EventListener([LoanRequestedEvent, LoanPostponedEvent])
    void remember(Object event) {
        events.add(event)
    }

}
