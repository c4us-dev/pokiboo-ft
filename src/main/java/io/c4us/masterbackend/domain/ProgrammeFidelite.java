package io.c4us.masterbackend.domain;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Programme de fidélité d'une boutique, réglé par son administrateur : points donnés à ses clients
 * et ristourne versée au vendeur sur chaque vente. Une ligne par boutique (identifiant de la structure).
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "programme_fidelite")
public class ProgrammeFidelite {

    /** Points au pourcentage du montant payé (2 % de 10 000 F = 200 points). */
    public static final String POURCENTAGE = "POURCENTAGE";
    /** Points par tranche de montant payé (1 point par tranche de 1 000 F). */
    public static final String MONTANT = "MONTANT";

    /** Identifiant de la structure (même valeur que codeStructure des ventes et des clients). */
    @Id
    private String structureId;

    // --- Points des clients
    @Column(nullable = false)
    private boolean pointsActifs = false;
    @Column(nullable = false)
    private String modePoints = POURCENTAGE;
    /** Mode POURCENTAGE : pourcentage du montant payé converti en points. */
    private Double pourcentagePoints = 1.0;
    /** Mode MONTANT : points donnés par tranche… */
    private Double pointsParTranche = 1.0;
    /** …de ce montant payé (FCFA). */
    private Double montantTranche = 1000.0;
    /** Montant de vente en dessous duquel aucun point n'est donné. */
    private Double montantMinimum = 0.0;

    // --- Ristourne du vendeur
    @Column(nullable = false)
    private boolean ristourneActive = false;
    /** Pourcentage du montant de chaque vente reversé au vendeur. */
    private Double tauxRistourne = 0.0;

    private LocalDateTime modifieLe = LocalDateTime.now();

    public ProgrammeFidelite(String structureId) {
        this.structureId = structureId;
    }
}
