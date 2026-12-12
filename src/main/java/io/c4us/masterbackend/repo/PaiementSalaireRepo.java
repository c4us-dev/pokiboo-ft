package io.c4us.masterbackend.repo;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import io.c4us.masterbackend.domain.PaiementSalaire;

public interface PaiementSalaireRepo extends JpaRepository<PaiementSalaire, String> {
    List<PaiementSalaire> findByStructureIdAndMoisOrderByDatePaiementAsc(String structureId, String mois);
    List<PaiementSalaire> findByStructureIdAndUserIdAndMoisOrderByDatePaiementAsc(String structureId, String userId, String mois);
    List<PaiementSalaire> findByUserIdAndMoisOrderByDatePaiementAsc(String userId, String mois);
    boolean existsByStructureIdAndUserIdAndMoisLessThanEqual(String structureId, String userId, String mois);
    List<PaiementSalaire> findByStructureIdAndDatePaiementGreaterThanEqualAndDatePaiementLessThan(String structureId, LocalDateTime du, LocalDateTime au);
}
