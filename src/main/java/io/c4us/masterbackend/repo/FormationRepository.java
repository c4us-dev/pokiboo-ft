package io.c4us.masterbackend.repo;

import io.c4us.masterbackend.domain.Formation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection;
import java.util.List;

public interface FormationRepository extends JpaRepository<Formation, Long> {
    List<Formation> findByCodeIn(Collection<String> codes);
}