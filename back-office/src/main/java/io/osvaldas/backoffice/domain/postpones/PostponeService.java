package io.osvaldas.backoffice.domain.postpones;

import static io.osvaldas.api.loans.Status.OPEN;
import static io.osvaldas.api.util.ExceptionMessages.LOAN_NOT_OPEN;
import static io.osvaldas.backoffice.infra.configuration.BeansConfig.LOAN_RESPONSE_CACHE;

import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.osvaldas.api.exceptions.BadRequestException;
import io.osvaldas.backoffice.domain.loans.LoanService;
import io.osvaldas.backoffice.infra.configuration.PropertiesConfig;
import io.osvaldas.backoffice.repositories.entities.Loan;
import io.osvaldas.backoffice.repositories.entities.LoanPostpone;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class PostponeService {

    private final LoanService loanService;

    private final PropertiesConfig config;

    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    @CacheEvict(cacheNames = LOAN_RESPONSE_CACHE, key = "#id")
    public LoanPostpone postponeLoan(long id, @Nullable String key) {
        log.info("Postponing loan: {}", id);
        Loan loan = loanService.getLoanForUpdate(id);
        return Optional.ofNullable(key)
            .flatMap(loan::findLoanPostpone)
            .orElseGet(() -> addPostpone(loan, key));
    }

    private LoanPostpone addPostpone(Loan loan, @Nullable String key) {
        if (OPEN != loan.getStatus()) {
            throw new BadRequestException(LOAN_NOT_OPEN.formatted(loan.getId()));
        }
        loan.postponeLoan(config.getPostponeDays(), config.getInterestIncrementFactor());
        LoanPostpone postpone = loan.getLastLoanPostpone();
        postpone.setIdempotencyKey(key);
        eventPublisher.publishEvent(new LoanPostponedEvent());
        return postpone;
    }
}
