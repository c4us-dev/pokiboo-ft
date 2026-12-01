package io.c4us.masterbackend.DTOs;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.Set;

public record SuppressionRequest(
        @NotEmpty(message = "Sélectionnez au moins une inscription")
        @Size(max = 500, message = "Maximum 500 suppressions par opération")
        Set<Long> ids
) {}



