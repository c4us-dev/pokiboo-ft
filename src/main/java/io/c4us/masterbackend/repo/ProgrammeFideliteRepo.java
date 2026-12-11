package io.c4us.masterbackend.repo;

import org.springframework.data.jpa.repository.JpaRepository;

import io.c4us.masterbackend.domain.ProgrammeFidelite;

public interface ProgrammeFideliteRepo extends JpaRepository<ProgrammeFidelite, String> {
}
