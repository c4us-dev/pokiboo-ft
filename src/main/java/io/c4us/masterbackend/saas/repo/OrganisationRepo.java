package io.c4us.masterbackend.saas.repo;

import io.c4us.masterbackend.saas.domain.Organisation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface OrganisationRepo extends JpaRepository<Organisation, UUID> {
    Optional<Organisation> findBySlug(String slug);
    boolean existsBySlug(String slug);

    /** Verrou pour sérialiser les demandes de retrait d'une organisation (pas de double retrait du même solde). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Organisation o where o.id = :id")
    Optional<Organisation> lockById(UUID id);
}
