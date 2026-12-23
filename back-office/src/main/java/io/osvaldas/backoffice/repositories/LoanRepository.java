package io.osvaldas.backoffice.repositories;

import static jakarta.persistence.LockModeType.PESSIMISTIC_WRITE;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.history.RevisionRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import io.osvaldas.api.loans.Status;
import io.osvaldas.backoffice.repositories.entities.Loan;

@Repository
public interface LoanRepository extends JpaRepository<Loan, Long>, RevisionRepository<Loan, Long, Long> {

    @EntityGraph(attributePaths = "loanPostpones")
    Optional<Loan> findWithPostponesById(long id);

    @EntityGraph(attributePaths = "loanPostpones")
    Optional<Loan> findWithPostponesByIdAndClientId(long id, String clientId);

    @EntityGraph(attributePaths = "loanPostpones")
    List<Loan> findAllWithPostponesByClientId(String clientId);

    @EntityGraph(attributePaths = "loanPostpones")
    Optional<Loan> findByClientIdAndIdempotencyKey(String clientId, String key);

    @EntityGraph(attributePaths = "client")
    @Query("""
        SELECT l FROM Loan l
        WHERE l.status = :status AND l.createdAt < :createdBefore AND l.id > :afterId
        ORDER BY l.id
        """)
    List<Loan> findBatchWithClient(Status status, ZonedDateTime createdBefore, long afterId, Limit limit);

    @Transactional(readOnly = true)
    @Query("""
        SELECT COUNT(l) FROM Loan l
        WHERE l.client.id = :clientId AND l.id < :loanId
        AND l.createdAt >= :from AND l.createdAt < :to AND l.status IN :statuses
        """)
    long countEarlierLoans(String clientId, long loanId, ZonedDateTime from, ZonedDateTime to, Collection<Status> statuses);

    @Lock(PESSIMISTIC_WRITE)
    Optional<Loan> findForUpdateById(long id);
}
