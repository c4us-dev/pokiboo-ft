package io.c4us.masterbackend.DTOs;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

public record FormationAdminRequest(
        @NotBlank(message = "Le titre est obligatoire")
        @Size(max = 150, message = "Le titre est trop long (150 maximum)") String titre,
        @Size(max = 1000, message = "La description est trop longue (1000 maximum)") String description,
        @Size(max = 5000, message = "Les détails sont trop longs (5000 maximum)") String details,
        LocalDate dateDebut,
        LocalDate dateFin,
        @Size(max = 200, message = "Le lieu est trop long") String lieu,
        @DecimalMin(value = "0", message = "Le coût ne peut pas être négatif")
        @Digits(integer = 10, fraction = 2, message = "Coût invalide") BigDecimal cout,
        @Size(max = 10, message = "La devise est trop longue") String devise,
        @Size(max = 500, message = "Le lien est trop long")
        @Pattern(regexp = "^(https?://\\S+)?$", message = "Le lien doit commencer par http:// ou https://") String lien,
        Boolean actif
) {}