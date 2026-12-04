package io.c4us.masterbackend.saas.repo;

import io.c4us.masterbackend.saas.domain.Formulaire;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FormulaireRepo extends JpaRepository<Formulaire, UUID> {

    List<Formulaire> findByOrganisationIdOrderByCreatedAtDesc(UUID organisationId);

    Optional<Formulaire> findByIdAndOrganisationId(UUID id, UUID organisationId);

    boolean existsByOrganisationIdAndSlug(UUID organisationId, String slug);

    @Query("select f from Formulaire f join fetch f.organisation o where o.slug = :orgSlug and f.slug = :slug")
    Optional<Formulaire> findPublic(String orgSlug, String slug);

    /** Verrou pour sérialiser les inscriptions concurrentes (capacité, doublons). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from Formulaire f where f.id = :id")
    Optional<Formulaire> lockById(UUID id);

    long countByOrganisationId(UUID organisationId);
}
