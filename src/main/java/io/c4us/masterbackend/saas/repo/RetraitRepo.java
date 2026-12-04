package io.c4us.masterbackend.saas.repo;

import io.c4us.masterbackend.saas.domain.Retrait;
import io.c4us.masterbackend.saas.domain.StatutRetrait;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RetraitRepo extends JpaRepository<Retrait, UUID> {

    @EntityGraph(attributePaths = "organisation")
    List<Retrait> findByOrganisationIdOrderByCreatedAtDesc(UUID organisationId);

    @EntityGraph(attributePaths = "organisation")
    List<Retrait> findByStatutOrderByCreatedAtAsc(StatutRetrait statut);

    @EntityGraph(attributePaths = "organisation")
    List<Retrait> findTop200ByOrderByCreatedAtDesc();

    Optional<Retrait> findByIdAndOrganisationId(UUID id, UUID organisationId);

    long countByStatut(StatutRetrait statut);

    @Query("select coalesce(sum(r.montant), 0) from Retrait r where r.organisation.id = :orgId and r.statut in :statuts")
    BigDecimal somme(UUID orgId, Collection<StatutRetrait> statuts);
}
