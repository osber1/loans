package io.osvaldas.backoffice.repositories;

import static jakarta.persistence.LockModeType.PESSIMISTIC_WRITE;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.history.RevisionRepository;
import org.springframework.stereotype.Repository;

import io.osvaldas.api.clients.Status;
import io.osvaldas.backoffice.repositories.entities.Client;

@Repository
public interface ClientRepository extends JpaRepository<Client, String>, RevisionRepository<Client, String, Long> {

    boolean existsByPersonalCode(String personalCode);

    Page<Client> findByStatus(Status status, Pageable pageable);

    @Lock(PESSIMISTIC_WRITE)
    Optional<Client> findForUpdateById(String id);

}
