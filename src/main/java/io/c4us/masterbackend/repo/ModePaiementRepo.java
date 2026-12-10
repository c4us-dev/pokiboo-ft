package io.c4us.masterbackend.repo;

import io.c4us.masterbackend.domain.ModePaiement;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ModePaiementRepo extends JpaRepository<ModePaiement, String> {
    boolean existsByNomIgnoreCase(String nom);
}
