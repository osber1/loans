package io.osvaldas.backoffice.domain.loans;

import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.PostExchange;

import io.osvaldas.api.risk.validation.RiskValidationRequest;
import io.osvaldas.api.risk.validation.RiskValidationResponse;

public interface RiskCheckerClient {

    @PostExchange("/api/v1/validation")
    RiskValidationResponse validate(@RequestBody RiskValidationRequest request);

}
