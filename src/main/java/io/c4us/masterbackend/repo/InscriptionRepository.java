package io.c4us.masterbackend.repo;


import io.c4us.masterbackend.domain.Inscription;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface InscriptionRepository extends JpaRepository<Inscription, Long> {
    boolean existsByEmailIgnoreCase(String email);
        @Query("select distinct i from Inscription i left join fetch i.formations order by i.createdAt desc")
    List<Inscription> findAllWithFormations();
}