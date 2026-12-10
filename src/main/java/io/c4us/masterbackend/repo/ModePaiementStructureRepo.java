package io.c4us.masterbackend.repo;

import io.c4us.masterbackend.domain.ModePaiementStructure;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ModePaiementStructureRepo extends JpaRepository<ModePaiementStructure, String> {
    List<ModePaiementStructure> findByStructureId(String structureId);

    long countByModeId(String modeId);

    @Modifying
    @Query("DELETE FROM ModePaiementStructure m WHERE m.structureId = :structureId")
    void supprimerPourStructure(String structureId);

    @Query("SELECT m.modeId, COUNT(m) FROM ModePaiementStructure m GROUP BY m.modeId")
    List<Object[]> compterParMode();
}
