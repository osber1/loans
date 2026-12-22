package io.osvaldas.api.util

import static java.time.ZoneId.of

import spock.lang.Specification

class ClockConfigSpec extends Specification {

    ClockConfig config = new ClockConfig()

    void 'should create clock in the configured time zone'() {
        expect:
            config.clock(of('Europe/Vilnius')).zone == of('Europe/Vilnius')
    }

}
