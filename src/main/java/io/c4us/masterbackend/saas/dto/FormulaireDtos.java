package io.c4us.masterbackend.saas.dto;

import io.c4us.masterbackend.saas.domain.ChampFormulaire;
import io.c4us.masterbackend.saas.domain.DetailsFormation;
import io.c4us.masterbackend.saas.domain.Reseaux;
import io.c4us.masterbackend.saas.domain.StatutFormulaire;
import io.c4us.masterbackend.saas.domain.StatutSoumission;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class FormulaireDtos {
    private FormulaireDtos() {}

    public record FormulaireRequest(
            @NotBlank @Size(max = 200) String titre,
            @Pattern(regexp = "^[a-z0-9](?:[a-z0-9-]{0,78}[a-z0-9])?$",
                     message = "Identifiant : minuscules, chiffres et tirets.") String slug,
            @Size(max = 5000) String description,
            @NotNull @Size(min = 1, max = 100, message = "Le formulaire doit contenir entre 1 et 100 champs.")
            List<ChampFormulaire> champs,
            @DecimalMin("0") BigDecimal prix,
            @Size(max = 10) String devise,
            @Min(1) Integer capacite,
            Instant ouverture,
            Instant fermeture,
            Boolean emailUnique,
            @Size(max = 2000) String messageConfirmation,
            DetailsFormation details) {}

    public record StatutFormulaireRequest(@NotNull StatutFormulaire statut) {}

    public record FormulaireDto(UUID id, String slug, String titre, String description,
                                StatutFormulaire statut, List<ChampFormulaire> champs,
                                BigDecimal prix, String devise, Integer capacite,
                                Instant ouverture, Instant fermeture, boolean emailUnique,
                                String messageConfirmation, String urlPublique, String logoUrl,
                                DetailsFormation details, String afficheUrl, String urlPartage,
                                Instant createdAt, Instant updatedAt,
                                // Totaux depuis l'origine (inscriptions non annulées)
                                long inscriptions, BigDecimal montant, BigDecimal commission,
                                long payees, BigDecimal montantPaye) {}

    /** Vue publique : pas de compteurs ni de réglages internes. */
    public record FormulairePublicDto(String titre, String description, List<ChampFormulaire> champs,
                                      BigDecimal prix, String devise, boolean ouvert, String motifFermeture,
                                      String organisation, String logoUrl, String couleur,
                                      DetailsFormation details, Reseaux reseaux, Integer capacite,
                                      java.time.Instant fermeture, String urlPartage) {}

    public record SoumissionRequest(@NotNull Map<String, Object> donnees) {}

    public record SoumissionPubliqueResponse(UUID id, String message) {}

    public record SoumissionDto(UUID id, Map<String, Object> donnees, String email, StatutSoumission statut,
                                BigDecimal montant, BigDecimal commission, String devise, Instant createdAt,
                                Instant payeLe, String referencePaiement) {}

    public record StatutSoumissionRequest(@NotNull StatutSoumission statut) {}
}
