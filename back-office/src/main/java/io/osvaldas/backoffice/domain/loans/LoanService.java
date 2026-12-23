package io.osvaldas.backoffice.domain.loans;

import static io.osvaldas.api.clients.Status.ACTIVE;
import static io.osvaldas.api.loans.Status.NOT_EVALUATED;
import static io.osvaldas.api.loans.Status.OPEN;
import static io.osvaldas.api.loans.Status.REJECTED;
import static io.osvaldas.api.util.ExceptionMessages.CLIENT_NOT_ACTIVE;
import static io.osvaldas.api.util.ExceptionMessages.LOAN_NOT_FOUND;
import static io.osvaldas.api.util.ExceptionMessages.REQUEST_CHANGED;
import static io.osvaldas.backoffice.infra.configuration.BeansConfig.LOAN_RESPONSE_CACHE;
import static io.osvaldas.backoffice.repositories.specifications.LoanSpecifications.clientIdIs;
import static io.osvaldas.backoffice.repositories.specifications.LoanSpecifications.loanCreatedAtOrAfter;
import static io.osvaldas.backoffice.repositories.specifications.LoanSpecifications.loanCreatedBefore;
import static io.osvaldas.backoffice.repositories.specifications.LoanSpecifications.loanIdLessThan;
import static io.osvaldas.backoffice.repositories.specifications.LoanSpecifications.loanStatusIn;
import static java.time.temporal.ChronoUnit.DAYS;
import static org.springframework.transaction.annotation.Propagation.MANDATORY;

import java.time.Clock;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import io.osvaldas.api.exceptions.ClientNotActiveException;
import io.osvaldas.api.exceptions.NotFoundException;
import io.osvaldas.api.exceptions.RequestChangedException;
import io.osvaldas.api.exceptions.ValidationRuleException;
import io.osvaldas.api.loans.Status;
import io.osvaldas.api.risk.validation.RiskRejectionReason;
import io.osvaldas.api.risk.validation.RiskValidationRequest;
import io.osvaldas.api.risk.validation.RiskValidationResponse;
import io.osvaldas.backoffice.domain.clients.ClientService;
import io.osvaldas.backoffice.infra.configuration.PropertiesConfig;
import io.osvaldas.backoffice.repositories.LoanRepository;
import io.osvaldas.backoffice.repositories.entities.Client;
import io.osvaldas.backoffice.repositories.entities.Loan;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class LoanService {

    private final ClientService clientService;

    private final LoanRepository loanRepository;

    private final PropertiesConfig config;

    private final Clock clock;

    private final RiskCheckerClient riskCheckerClient;

    private final CacheManager cacheManager;

    private final ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public Loan getLoan(long id) {
        return loanRepository.findWithPostponesById(id)
            .orElseThrow(() -> new NotFoundException(LOAN_NOT_FOUND.formatted(id)));
    }

    @Transactional(readOnly = true)
    public Loan getLoan(long id, String clientId) {
        return loanRepository.findWithPostponesByIdAndClientId(id, clientId)
            .orElseThrow(() -> new NotFoundException(LOAN_NOT_FOUND.formatted(id)));
    }

    @Transactional(propagation = MANDATORY)
    public Loan getLoanForUpdate(long id) {
        return loanRepository.findForUpdateById(id)
            .orElseThrow(() -> new NotFoundException(LOAN_NOT_FOUND.formatted(id)));
    }

    @Transactional(readOnly = true)
    public Collection<Loan> getLoans(String clientId) {
        Client client = getClient(clientId);
        return loanRepository.findAllWithPostponesByClientId(client.getId());
    }

    @Transactional
    public AddedLoan addLoan(Loan loan, String clientId, @Nullable String key) {
        log.info("Adding loan for client: {}", clientId);
        Client client = getActiveClient(clientId);
        return Optional.ofNullable(key)
            .flatMap(k -> loanRepository.findByClientIdAndIdempotencyKey(clientId, k))
            .map(firstLoan -> repeatedLoan(firstLoan, loan))
            .orElseGet(() -> new AddedLoan(addLoanToClient(client, loan, key), false));
    }

    public void validate(Loan loan, String clientId) {
        try {
            RiskValidationResponse response = sendValidationRequest(loan, clientId);
            Optional.of(response)
                .filter(RiskValidationResponse::success)
                .ifPresentOrElse(r -> approveAndSave(loan),
                    () -> rejectLoanAndThrow(loan, response));
        } finally {
            Optional.ofNullable(cacheManager.getCache(LOAN_RESPONSE_CACHE))
                .ifPresent(cache -> cache.evict(loan.getId()));
        }
    }

    public List<Loan> getLoansByStatusOlderThan(Status status, Duration minAge, long afterId, int limit) {
        return loanRepository.findBatchWithClient(
            status, ZonedDateTime.now(clock).minus(minAge), afterId, Limit.of(limit));
    }

    private Client getActiveClient(String clientId) {
        return Optional.of(clientService.getClientForUpdate(clientId))
            .filter(c -> ACTIVE == c.getStatus())
            .orElseThrow(() -> new ClientNotActiveException(CLIENT_NOT_ACTIVE));
    }

    private RiskValidationResponse sendValidationRequest(Loan loan, String clientId) {
        ZonedDateTime requestedAt = requestedAt(loan);
        long loansTakenToday = getLoanTakenTodayCount(clientId, loan.getId(), requestedAt);
        log.info("Validating loan: {}", loan.getId());
        RiskValidationResponse response = callRiskChecker(
            new RiskValidationRequest(loan.getId(), clientId, loan.getAmount(), loansTakenToday, requestedAt));
        log.info("Risk validation response: {}", response);
        return response;
    }

    private RiskValidationResponse callRiskChecker(RiskValidationRequest request) {
        try {
            return riskCheckerClient.validate(request);
        } catch (ResourceAccessException | HttpServerErrorException e) {
            throw new RiskCheckerUnavailableException(e);
        }
    }

    private ZonedDateTime requestedAt(Loan loan) {
        ZonedDateTime now = ZonedDateTime.now(clock);
        return Optional.ofNullable(loan.getCreatedAt())
            .map(createdAt -> createdAt.withZoneSameInstant(now.getZone()))
            .orElse(now);
    }

    private long getLoanTakenTodayCount(String clientId, long loanId, ZonedDateTime requestedAt) {
        ZonedDateTime startOfDay = requestedAt.truncatedTo(DAYS);
        Specification<Loan> specification = clientIdIs(clientId)
            .and(loanCreatedAtOrAfter(startOfDay))
            .and(loanCreatedBefore(startOfDay.plusDays(1)))
            .and(loanStatusIn(EnumSet.of(NOT_EVALUATED, OPEN)))
            .and(loanIdLessThan(loanId));
        return loanRepository.count(specification);
    }

    private static AddedLoan repeatedLoan(Loan firstLoan, Loan loan) {
        if (firstLoan.getAmount().compareTo(loan.getAmount()) != 0
            || !firstLoan.getTermInMonths().equals(loan.getTermInMonths())) {
            throw new RequestChangedException(REQUEST_CHANGED);
        }
        return new AddedLoan(firstLoan, true);
    }

    private Loan addLoanToClient(Client client, Loan loan, @Nullable String key) {
        loan.setInterestAndReturnDate(config.getInterestRate(), ZonedDateTime.now(clock));
        loan.setClient(client);
        loan.setIdempotencyKey(key);
        Loan savedLoan = loanRepository.save(loan);
        eventPublisher.publishEvent(new LoanRequestedEvent());
        return savedLoan;
    }

    private Client getClient(String clientId) {
        return clientService.getClient(clientId);
    }

    private void approveAndSave(Loan loan) {
        log.info("Success validating loan: {}", loan.getId());
        setStatusAndSave(loan, OPEN, null);
    }

    private void rejectLoanAndThrow(Loan loan, RiskValidationResponse response) {
        loan.setRejectionMessage(response.message());
        setStatusAndSave(loan, REJECTED, response.reason());
        throw new ValidationRuleException(response.reason(), response.message());
    }

    private void setStatusAndSave(Loan loan, Status status, RiskRejectionReason reason) {
        loan.setStatus(status);
        loanRepository.save(loan);
        Duration evaluationTime = Duration.between(requestedAt(loan), ZonedDateTime.now(clock));
        eventPublisher.publishEvent(new LoanEvaluatedEvent(status, reason, evaluationTime));
    }

}
