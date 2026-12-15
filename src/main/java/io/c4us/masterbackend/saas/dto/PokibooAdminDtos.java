package io.c4us.masterbackend.saas.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Échanges de l'espace super-admin Pokiboo (référentiels, plans, structures). */
public final class PokibooAdminDtos {

    private PokibooAdminDtos() {}

    /** Type de structure ou ville, avec le nombre de structures qui l'utilisent. */
    public record ReferentielDto(String id, String nom, boolean actif, long utilisations) {}

    public record ReferentielRequest(@NotBlank(message = "Le nom est obligatoire.")
                                     @Size(max = 80, message = "Nom trop long (80 caractères maximum).") String nom,
                                     Boolean actif) {}

    public record PlanDto(Long id, String nom, String prix, Double cout, Integer joursSouscription,
                          Integer periodeGrace, Long priorite, String couleur, String icone, String avantages,
                          Integer nombreBusiness, Integer categoriesParBusiness, Integer produitsParBusiness,
                          boolean smsAlerte, boolean stockAlerte, boolean emailAlerte, boolean tableauDeBord,
                          boolean miniTableauDeBord, boolean tableauDeBordWeb, boolean gestionEquipe,
                          boolean fidelite, boolean ia, boolean actif, long utilisations,
                          java.util.List<String> fonctionnalitesExclues) {}

    public record PlanRequest(@NotBlank(message = "Le nom du plan est obligatoire.")
                              @Size(max = 60, message = "Nom trop long (60 caractères maximum).") String nom,
                              String prix, Double cout, Integer joursSouscription, Integer periodeGrace,
                              Long priorite, String couleur, String icone, String avantages,
                              Integer nombreBusiness, Integer categoriesParBusiness, Integer produitsParBusiness,
                              Boolean smsAlerte, Boolean stockAlerte, Boolean emailAlerte, Boolean tableauDeBord,
                              Boolean miniTableauDeBord, Boolean tableauDeBordWeb, Boolean gestionEquipe,
                              Boolean fidelite, Boolean ia, Boolean actif) {}

    public record StructureAdminDto(String id, String code, String nom, String type, String ville, String telephone,
                                    String plan, LocalDateTime debutAbonnement, LocalDateTime finAbonnement,
                                    boolean active, boolean suspendue, String motifSuspension, boolean supprimee,
                                    String proprietaire, String telephoneProprietaire, int membres,
                                    LocalDateTime creeLe) {}

    public record SuspensionRequest(boolean suspendue,
                                    @Size(max = 300, message = "Motif trop long (300 caractères maximum).") String motif) {}

    public record PlanStructureRequest(@NotBlank(message = "Le plan est obligatoire.") String plan,
                                       LocalDate finAbonnement) {}

    /** Mode de paiement côté super-admin ; {@code business} : commerces qui l'ont choisi explicitement. */
    public record ModePaiementAdminDto(String id, String nom, String logoUrl, boolean actif, int ordre, long business) {}

    public record ModePaiementRequest(@NotBlank @Size(max = 60) String nom, Boolean actif, Integer ordre) {}

    /** Fonctionnalité de l'app qu'un profil peut ouvrir (catalogue fixe, voir Fonctionnalite). */
    public record FonctionnaliteDto(String code, String groupe, String libelle, String description) {}

    /** Profil côté super-admin ; {@code utilisateurs} : comptes qui portent ce profil. */
    public record ProfilAdminDto(String id, String nom, String description, boolean systeme, boolean actif, int ordre,
                                 java.util.List<String> fonctionnalites, long utilisateurs, String offre) {}

    public record ProfilRequest(@NotBlank(message = "Le nom est obligatoire.") @Size(max = 40, message = "Nom trop long (40 caractères maximum).") String nom,
                                @Size(max = 300, message = "Description trop longue (300 caractères maximum).") String description,
                                Boolean actif, Integer ordre, java.util.List<String> fonctionnalites,
                                /** Nom du plan ; vide : aucune offre. Lu avec les fonctionnalités. */ String offre) {}
}
