package io.osvaldas.risk.domain.validation;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import io.osvaldas.api.risk.validation.RiskValidationRequest;
import io.osvaldas.api.risk.validation.RiskValidationResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class ValidationService {

    private final List<ValidationRule> rules;

    public RiskValidationResponse validate(RiskValidationRequest request) {
        String clientId = request.clientId();
        long loanId = request.loanId();
        log.info("Validating client {} loan {}.", clientId, loanId);
        return rules.stream()
            .map(rule -> rule.check(request))
            .flatMap(Optional::stream)
            .findFirst()
            .map(rejection -> {
                log.info("Risk validation rejected for client {} with loan {}: {}", clientId, loanId, rejection.message());
                return RiskValidationResponse.rejected(rejection.reason(), rejection.message());
            })
            .orElseGet(() -> {
                log.info("Client {} request successful.", clientId);
                return RiskValidationResponse.passed();
            });
    }
}
