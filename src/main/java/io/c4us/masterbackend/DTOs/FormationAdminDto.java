package io.c4us.masterbackend.DTOs;

import java.math.BigDecimal;
import java.time.LocalDate;

public record FormationAdminDto(Long id, String code, String titre, String description,
                                String details, LocalDate dateDebut, LocalDate dateFin,
                                String lieu, BigDecimal cout, String devise, String lien,
                                boolean actif, long nbInscrits) {}