package io.c4us.masterbackend.repo;

import io.c4us.masterbackend.domain.Profil;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProfilRepo extends JpaRepository<Profil, String> {
    Optional<Profil> findByNomIgnoreCase(String nom);
    boolean existsByNomIgnoreCase(String nom);
    List<Profil> findByOffre(String offre);
    long countByOffre(String offre);
}
