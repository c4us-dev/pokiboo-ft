package io.c4us.masterbackend.saas.dto;

import io.c4us.masterbackend.saas.domain.Reseaux;
import io.c4us.masterbackend.saas.domain.StatutOrganisation;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class OrgDtos {
    private OrgDtos() {}

    public record OrganisationDto(UUID id, String slug, String nom, String logoUrl, String couleur,
                                  String emailContact, Reseaux reseaux, StatutOrganisation statut,
                                  BigDecimal commissionFixe, BigDecimal commissionPourcentage,
                                  Instant createdAt) {}

    public record ModifierOrganisationRequest(
            @NotBlank @Size(max = 120) String nom,
            @Pattern(regexp = "^#[0-9a-fA-F]{6}$", message = "Couleur au format #RRGGBB.") String couleur,
            @Email @Size(max = 200) String emailContact,
            Reseaux reseaux) {}

    /** Surcharge de commission pour une organisation ; null = valeur globale. */
    public record CommissionRequest(
            @DecimalMin("0") BigDecimal commissionFixe,
            @DecimalMin("0") @DecimalMax("100") BigDecimal commissionPourcentage) {}

    public record StatutRequest(StatutOrganisation statut) {}
}
