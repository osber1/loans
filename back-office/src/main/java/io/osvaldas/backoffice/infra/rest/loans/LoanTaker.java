package io.osvaldas.backoffice.infra.rest.loans;

import static org.springframework.http.HttpStatus.ACCEPTED;
import static org.springframework.http.HttpStatus.OK;

import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import io.osvaldas.api.loans.LoanRequest;
import io.osvaldas.api.loans.LoanResponse;
import io.osvaldas.backoffice.domain.loans.LoanService;
import io.osvaldas.backoffice.domain.loans.RiskCheckerUnavailableException;
import io.osvaldas.backoffice.repositories.entities.Loan;
import io.osvaldas.backoffice.repositories.mapper.LoanMapper;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@AllArgsConstructor
public class LoanTaker {

    private final LoanService service;

    private final LoanMapper loanMapper;

    public ResponseEntity<LoanResponse> takeLoan(String clientId, LoanRequest request) {
        Loan loan = loanMapper.map(request);
        Loan takenLoan = service.addLoan(loan, clientId);
        try {
            service.validate(takenLoan, clientId);
        } catch (RiskCheckerUnavailableException e) {
            log.warn("Risk checker is unavailable, loan {} will be evaluated later", takenLoan.getId(), e);
            return ResponseEntity.status(ACCEPTED).body(loanMapper.map(takenLoan));
        }
        return ResponseEntity.status(OK).body(loanMapper.map(takenLoan));
    }

}
