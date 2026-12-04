package io.c4us.masterbackend.saas.repo;

import io.c4us.masterbackend.saas.domain.Compte;
import io.c4us.masterbackend.saas.domain.RoleCompte;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface CompteRepo extends JpaRepository<Compte, UUID> {
    @EntityGraph(attributePaths = "organisation")
    Optional<Compte> findByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByRole(RoleCompte role);
    java.util.List<Compte> findByOrganisationIdOrderByCreatedAt(UUID organisationId);
}
