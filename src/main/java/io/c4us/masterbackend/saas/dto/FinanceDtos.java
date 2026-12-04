package io.c4us.masterbackend.saas.dto;

import io.c4us.masterbackend.saas.domain.MoyenRetrait;
import io.c4us.masterbackend.saas.domain.StatutRetrait;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class FinanceDtos {
    private FinanceDtos() {}

    /**
     * Situation financière d'une organisation (depuis l'origine, inscriptions non annulées).
     * disponible = (montantPaye - commissionPayee) - retire - enCours.
     */
    public record FinancesDto(String devise,
                              long inscriptions, BigDecimal montantInscriptions, BigDecimal commissionTotale,
                              long payees, BigDecimal montantPaye, BigDecimal commissionPayee, BigDecimal netPaye,
                              BigDecimal retire, BigDecimal enCours, BigDecimal disponible) {}

    public record RetraitRequest(
            @NotNull @DecimalMin(value = "1", message = "Montant minimum : 1.") BigDecimal montant,
            @NotNull(message = "Choisissez un moyen de réception.") MoyenRetrait moyen,
            @NotBlank(message = "Indiquez le numéro ou le compte de réception.") @Size(max = 100) String numero,
            @NotBlank(message = "Indiquez le titulaire du compte.") @Size(max = 120) String titulaire) {}

    public record RetraitDto(UUID id, UUID organisationId, String organisation, BigDecimal montant, String devise,
                             MoyenRetrait moyen, String numero, String titulaire, StatutRetrait statut,
                             String demandePar, String reference, String motif, Instant createdAt, Instant traiteLe) {}

    /** Traitement par la plateforme : PAYE (avec référence de transaction) ou REFUSE (avec motif). */
    public record TraitementRetraitRequest(@NotNull StatutRetrait statut,
                                           @Size(max = 120) String reference,
                                           @Size(max = 500) String motif) {}

    /** Enregistrement manuel d'un paiement (en attendant le paiement en ligne). */
    public record PaiementRequest(boolean payee, @Size(max = 120) String reference) {}

    public record CompteDto(UUID id, String nom, String email, boolean actif, Instant createdAt) {}

    /** Ligne de la liste des organisations (super-admin). */
    public record OrganisationResume(OrgDtos.OrganisationDto organisation, long formulaires, long inscriptions,
                                     BigDecimal montantInscriptions, BigDecimal disponible, BigDecimal enCours) {}

    /** Fiche détaillée d'une organisation (super-admin). */
    public record OrganisationDetail(OrgDtos.OrganisationDto organisation, List<CompteDto> comptes,
                                     List<FormulaireDtos.FormulaireDto> formulaires, FinancesDto finances,
                                     List<RetraitDto> retraits) {}
}
