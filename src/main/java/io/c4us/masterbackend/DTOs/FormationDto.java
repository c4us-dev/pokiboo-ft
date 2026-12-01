package io.c4us.masterbackend.DTOs;

import java.math.BigDecimal;
import java.time.LocalDate;

public record FormationDto(String code, String titre, String description, String details,
                           LocalDate dateDebut, LocalDate dateFin, String lieu,
                           BigDecimal cout, String devise) {}