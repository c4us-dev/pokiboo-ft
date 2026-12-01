package io.c4us.masterbackend.repo;


import io.c4us.masterbackend.domain.Inscription;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InscriptionRepository extends JpaRepository<Inscription, Long> {
    boolean existsByEmailIgnoreCase(String email);
}