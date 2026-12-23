package io.osvaldas.backoffice.domain.loans;

import java.time.Duration;

import io.osvaldas.api.loans.Status;
import io.osvaldas.api.risk.validation.RiskRejectionReason;

public record LoanEvaluatedEvent(Status status, RiskRejectionReason reason, Duration evaluationTime) {

}
