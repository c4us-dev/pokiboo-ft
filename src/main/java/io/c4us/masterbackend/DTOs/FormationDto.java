package io.c4us.masterbackend.DTOs;


import java.time.LocalDate;

public record FormationDto(String code, String titre, String description,
                           LocalDate dateDebut, String lieu) {}