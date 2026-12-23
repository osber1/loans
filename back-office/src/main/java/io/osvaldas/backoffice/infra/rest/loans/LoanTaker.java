package io.osvaldas.backoffice.infra.rest.loans;

import static org.springframework.http.HttpStatus.ACCEPTED;
import static org.springframework.http.HttpStatus.OK;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import io.osvaldas.api.exceptions.BadRequestException;
import io.osvaldas.api.loans.LoanRequest;
import io.osvaldas.api.loans.LoanResponse;
import io.osvaldas.backoffice.domain.loans.AddedLoan;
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

    public ResponseEntity<LoanResponse> takeLoan(String clientId, LoanRequest request, @Nullable String key) {
        Loan loan = loanMapper.map(request);
        AddedLoan addedLoan = service.addLoan(loan, clientId, key);
        return addedLoan.repeated()
            ? answerRepeated(addedLoan.loan())
            : evaluate(addedLoan.loan(), clientId);
    }

    private ResponseEntity<LoanResponse> answerRepeated(Loan loan) {
        return switch (loan.getStatus()) {
            case NOT_EVALUATED -> answer(ACCEPTED, loan);
            case REJECTED -> throw new BadRequestException(loan.getRejectionMessage());
            case OPEN, CLOSED -> answer(OK, loan);
        };
    }

    private ResponseEntity<LoanResponse> evaluate(Loan takenLoan, String clientId) {
        try {
            service.validate(takenLoan, clientId);
        } catch (RiskCheckerUnavailableException e) {
            log.warn("Risk checker is unavailable, loan {} will be evaluated later", takenLoan.getId(), e);
            return answer(ACCEPTED, takenLoan);
        }
        return answer(OK, takenLoan);
    }

    private ResponseEntity<LoanResponse> answer(HttpStatus status, Loan loan) {
        return ResponseEntity.status(status).body(loanMapper.map(loan));
    }

}
