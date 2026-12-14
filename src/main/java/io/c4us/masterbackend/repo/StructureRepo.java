package io.c4us.masterbackend.repo;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import io.c4us.masterbackend.domain.Structure;

@Repository
public interface StructureRepo extends JpaRepository<Structure, String> {

    List<Structure> findByCodeStructure(String codeStructure);

    boolean existsByNomStructureIgnoreCase(String nomStructure);

    Optional<Structure> findFirstByCodeStructure(String codeStructure);

    List<Structure> findByPlanStructure(String planStructure);

    Optional<Structure> findByIdStructureAndDeletedFalse(String idStructure);

    /** Les apps enregistrent le type ou la ville tantôt par identifiant, tantôt par nom : on compte les deux. */
    @Query("SELECT COUNT(s) FROM Structure s WHERE s.typeStructure = :id OR LOWER(s.typeStructure) = LOWER(:nom)")
    long compterParType(@Param("id") String id, @Param("nom") String nom);

    @Query("SELECT COUNT(s) FROM Structure s WHERE s.villeStructure = :id OR LOWER(s.villeStructure) = LOWER(:nom)")
    long compterParVille(@Param("id") String id, @Param("nom") String nom);

    long countByPlanStructure(String planStructure);

    /** Répercute le renommage d'un type sur les structures qui le portent (stocké par nom). */
    @Modifying
    @Query("UPDATE Structure s SET s.typeStructure = :nouveau WHERE LOWER(s.typeStructure) = LOWER(:ancien)")
    int renommerType(@Param("ancien") String ancien, @Param("nouveau") String nouveau);

    @Modifying
    @Query("UPDATE Structure s SET s.villeStructure = :nouveau WHERE LOWER(s.villeStructure) = LOWER(:ancien)")
    int renommerVille(@Param("ancien") String ancien, @Param("nouveau") String nouveau);

    @Modifying
    @Query("UPDATE Structure s SET s.planStructure = :nouveau WHERE s.planStructure = :ancien")
    int renommerPlan(@Param("ancien") String ancien, @Param("nouveau") String nouveau);
}