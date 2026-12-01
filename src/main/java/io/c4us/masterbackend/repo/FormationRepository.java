package io.c4us.masterbackend.repo;

import io.c4us.masterbackend.domain.Formation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface FormationRepository extends JpaRepository<Formation, Long> {

    List<Formation> findByCodeIn(Collection<String> codes);

    List<Formation> findByCodeInAndActifTrue(Collection<String> codes);

    List<Formation> findByActifTrueOrderByIdAsc();

    boolean existsByCode(String code);

    @Query("select f.id, count(i) from Inscription i join i.formations f group by f.id")
    List<Object[]> compterInscrits();

    @Query("select count(i) from Inscription i join i.formations f where f.id = :id")
    long compterInscritsPour(@Param("id") Long id);
}