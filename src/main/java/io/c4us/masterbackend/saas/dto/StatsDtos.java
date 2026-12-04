package io.c4us.masterbackend.saas.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class StatsDtos {
    private StatsDtos() {}

    public record LigneOrganisation(UUID organisationId, String nom, String slug, long inscriptions,
                                    BigDecimal montant, BigDecimal commission) {}

    public record StatsPlateforme(LocalDate du, LocalDate au, long organisations, long inscriptions,
                                  BigDecimal montant, BigDecimal commission, String devise,
                                  List<LigneOrganisation> parOrganisation) {}

    public record LigneFormulaire(UUID formulaireId, String titre, long inscriptions,
                                  BigDecimal montant, BigDecimal commission) {}

    public record StatsOrganisation(LocalDate du, LocalDate au, long formulaires, long inscriptions,
                                    BigDecimal montant, BigDecimal commissionDue,
                                    List<LigneFormulaire> parFormulaire) {}

    public record ParametresDto(
            @NotNull @DecimalMin("0") BigDecimal commissionFixe,
            @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal commissionPourcentage,
            @NotBlank @Size(max = 10) String devise) {}
}
