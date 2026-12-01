package io.c4us.masterbackend.DTOs;

import jakarta.validation.constraints.NotNull;

public record ActivationRequest(@NotNull(message = "Valeur manquante") Boolean actif) {}