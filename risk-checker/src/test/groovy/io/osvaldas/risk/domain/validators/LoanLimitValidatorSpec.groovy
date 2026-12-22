package io.osvaldas.risk.domain.validators

import static io.osvaldas.api.util.ExceptionMessages.LOAN_LIMIT_EXCEEDS

import io.osvaldas.api.risk.validation.RiskRejectionReason
import io.osvaldas.api.risk.validation.RiskValidationRequest
import io.osvaldas.risk.domain.validation.Rejection
import io.osvaldas.risk.infra.configuration.PropertiesConfig
import spock.lang.Specification
import spock.lang.Subject

class LoanLimitValidatorSpec extends Specification {

    PropertiesConfig config = Stub {
        loanLimitPerDay >> 2
    }

    @Subject
    LoanLimitValidator loanLimitValidator = new LoanLimitValidator(config)

    void 'should answer #rejection when #count other loans are taken today and the limit is 2'() {
        expect:
            loanLimitValidator.check(request(count)) == Optional.ofNullable(rejection)
        where:
            count || rejection
            1     || null
            2     || new Rejection(RiskRejectionReason.LOAN_LIMIT_EXCEEDS, LOAN_LIMIT_EXCEEDS)
            3     || new Rejection(RiskRejectionReason.LOAN_LIMIT_EXCEEDS, LOAN_LIMIT_EXCEEDS)
    }

    private static RiskValidationRequest request(long loansTakenToday) {
        new RiskValidationRequest(1L, 'clientId', 50.0, loansTakenToday, null)
    }

}
