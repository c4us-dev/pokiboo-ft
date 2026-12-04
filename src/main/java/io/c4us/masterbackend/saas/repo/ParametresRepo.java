package io.c4us.masterbackend.saas.repo;

import io.c4us.masterbackend.saas.domain.ParametresPlateforme;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ParametresRepo extends JpaRepository<ParametresPlateforme, Long> {}
