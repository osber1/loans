package io.osvaldas.backoffice.domain.loans;

import io.osvaldas.backoffice.repositories.entities.Loan;

public record AddedLoan(Loan loan, boolean repeated) {

}
