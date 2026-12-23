package io.osvaldas.backoffice.repositories.entities;

import static io.osvaldas.api.loans.Status.NOT_EVALUATED;
import static jakarta.persistence.CascadeType.ALL;
import static jakarta.persistence.EnumType.STRING;
import static jakarta.persistence.FetchType.LAZY;
import static java.util.Comparator.comparing;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.envers.Audited;
import org.hibernate.envers.NotAudited;

import io.osvaldas.api.loans.Status;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Entity
@NoArgsConstructor
@Audited
public class Loan {

    @Id
    @GeneratedValue(generator = "LOANS_SEQ", strategy = GenerationType.SEQUENCE)
    @SequenceGenerator(name = "LOANS_SEQ", sequenceName = "LOANS_SEQ", allocationSize = 1)
    private long id;

    @NotNull
    private BigDecimal amount;

    private BigDecimal interestRate;

    @NotNull
    private Integer termInMonths;

    private ZonedDateTime returnDate;

    @Enumerated(STRING)
    private Status status = NOT_EVALUATED;

    @NotAudited
    @Column(length = 64)
    private String idempotencyKey;

    @NotAudited
    private String rejectionMessage;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private ZonedDateTime createdAt;

    @Version
    private Long version;

    @OneToMany(mappedBy = "loan", cascade = ALL, fetch = LAZY)
    private Set<LoanPostpone> loanPostpones = new HashSet<>();

    @JoinColumn(name = "client_id")
    @ManyToOne(fetch = LAZY)
    private Client client;

    public void addLoanPostpone(LoanPostpone loanPostpone) {
        loanPostpones.add(loanPostpone);
    }

    public LoanPostpone getLastLoanPostpone() {
        return getLoanPostpones().stream()
            .max(comparing(LoanPostpone::getReturnDate))
            .orElse(null);
    }

    public Optional<LoanPostpone> findLoanPostpone(String key) {
        return getLoanPostpones().stream()
            .filter(postpone -> key.equals(postpone.getIdempotencyKey()))
            .findFirst();
    }

    public void setInterestAndReturnDate(BigDecimal interestRate, ZonedDateTime currentDateTime) {
        setInterestRate(interestRate);
        setReturnDate(currentDateTime.plusMonths(getTermInMonths()));
    }

    public void postponeLoan(int postponeDays, BigDecimal factor) {
        getLoanPostpones().stream()
            .max(comparing(LoanPostpone::getReturnDate))
            .ifPresentOrElse(postpone -> setNewInterestAndReturnDay(postpone.getInterestRate(), postpone.getReturnDate(), postponeDays, factor),
                () -> setNewInterestAndReturnDay(getInterestRate(), getReturnDate(), postponeDays, factor));
    }

    private void setNewInterestAndReturnDay(BigDecimal interestRate, ZonedDateTime returnDate, int postponeDays, BigDecimal factor) {
        LoanPostpone loanPostpone = new LoanPostpone();
        loanPostpone.incrementAndSetInterestRate(interestRate, factor);
        loanPostpone.incrementAndSetReturnDay(returnDate, postponeDays);
        addLoanPostpone(loanPostpone);
        loanPostpone.setLoan(this);
    }
}
