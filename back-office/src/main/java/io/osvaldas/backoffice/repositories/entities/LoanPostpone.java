package io.osvaldas.backoffice.repositories.entities;

import static jakarta.persistence.FetchType.LAZY;

import java.math.BigDecimal;
import java.time.ZonedDateTime;

import org.hibernate.envers.Audited;
import org.hibernate.envers.NotAudited;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Entity
@NoArgsConstructor
@Audited
public class LoanPostpone {

    @Id
    @GeneratedValue(generator = "POSTPONE_SEQ", strategy = GenerationType.SEQUENCE)
    @SequenceGenerator(name = "POSTPONE_SEQ", sequenceName = "POSTPONE_SEQ", allocationSize = 1)
    private long id;

    private ZonedDateTime returnDate;

    private BigDecimal interestRate;

    @NotAudited
    @Column(length = 64)
    private String idempotencyKey;

    @JoinColumn(name = "loan_id")
    @ManyToOne(fetch = LAZY)
    private Loan loan;

}
