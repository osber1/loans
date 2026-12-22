package io.osvaldas.risk.domain.validators

import static io.osvaldas.api.risk.validation.RiskRejectionReason.AMOUNT_EXCEEDS as AMOUNT_EXCEEDS_REASON
import static io.osvaldas.api.risk.validation.RiskRejectionReason.FORBIDDEN_TIME
import static io.osvaldas.api.util.ExceptionMessages.AMOUNT_EXCEEDS
import static io.osvaldas.api.util.ExceptionMessages.RISK_TOO_HIGH

import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime

import io.osvaldas.api.risk.validation.RiskValidationRequest
import io.osvaldas.risk.domain.validation.Rejection
import io.osvaldas.risk.infra.configuration.PropertiesConfig
import spock.lang.Specification
import spock.lang.Subject

class TimeAndAmountValidatorSpec extends Specification {

    static final ZoneId VILNIUS = ZoneId.of('Europe/Vilnius')

    BigDecimal maxAmount = 100.00

    ZonedDateTime now = at(10)

    Clock clock = Stub {
        instant() >> { now.toInstant() }
        getZone() >> { now.zone }
    }

    PropertiesConfig config = new PropertiesConfig(
        maxAmount: maxAmount,
        forbiddenHourFrom: 0,
        forbiddenHourTo: 6,
        loanLimitPerDay: 1
    )

    @Subject
    TimeAndAmountValidator timeAndAmountValidator = new TimeAndAmountValidator(config, clock)

    void 'should reject an amount above the max amount at hour #hour'() {
        given:
            now = at(hour)
        expect:
            timeAndAmountValidator.check(request(100.01)) ==
                Optional.of(new Rejection(AMOUNT_EXCEEDS_REASON, AMOUNT_EXCEEDS))
        where:
            hour << [3, 10]
    }

    void 'should pass when amount is below max amount in forbidden time'() {
        given:
            now = at(3)
        expect:
            timeAndAmountValidator.check(request(99.99)).empty
    }

    void 'should reject max amount at hour #hour when forbidden window is #from-#to'() {
        given:
            config.forbiddenHourFrom = from
            config.forbiddenHourTo = to
            now = at(hour)
        expect:
            timeAndAmountValidator.check(request(maxAmount)) ==
                Optional.of(new Rejection(FORBIDDEN_TIME, RISK_TOO_HIGH.formatted(fromText, toText)))
        where:
            from | to | hour || fromText | toText
            0    | 6  | 0    || '00:00'  | '06:00'
            0    | 6  | 5    || '00:00'  | '06:00'
            22   | 6  | 22   || '22:00'  | '06:00'
            22   | 6  | 23   || '22:00'  | '06:00'
            22   | 6  | 0    || '22:00'  | '06:00'
            22   | 6  | 5    || '22:00'  | '06:00'
            23   | 0  | 23   || '23:00'  | '00:00'
    }

    void 'should accept max amount at hour #hour when forbidden window is #from-#to'() {
        given:
            config.forbiddenHourFrom = from
            config.forbiddenHourTo = to
            now = at(hour)
        expect:
            timeAndAmountValidator.check(request(maxAmount)).empty
        where:
            from | to | hour
            0    | 6  | 6
            0    | 6  | 23
            6    | 9  | 5
            22   | 6  | 21
            22   | 6  | 6
            23   | 0  | 0
            6    | 6  | 6
    }

    void 'should use the business hour the loan was requested at when it is requested at #requestedAt'() {
        given:
            now = at(evaluatedAtHour)
        expect:
            timeAndAmountValidator.check(request(maxAmount, requestedAt)).present == rejected
        where:
            requestedAt                                 | evaluatedAtHour || rejected
            at(2)                                       | 10              || true
            at(23)                                      | 2               || false
            ZonedDateTime.parse('2022-07-14T22:30:00Z') | 12              || true
            ZonedDateTime.parse('2022-07-14T03:30:00Z') | 12              || false
    }

    private static RiskValidationRequest request(BigDecimal amount, ZonedDateTime requestedAt = null) {
        new RiskValidationRequest(1L, 'clientId', amount, 0L, requestedAt)
    }

    private static ZonedDateTime at(int hour) {
        ZonedDateTime.of(2022, 7, 14, hour, 0, 0, 0, VILNIUS)
    }

}
