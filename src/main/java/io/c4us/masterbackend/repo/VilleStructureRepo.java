package io.c4us.masterbackend.repo;

import org.springframework.data.jpa.repository.JpaRepository;

import io.c4us.masterbackend.domain.VilleStructure;

public interface VilleStructureRepo extends JpaRepository<VilleStructure,String>{
    boolean existsByNomVilleIgnoreCase(String nom);
}
