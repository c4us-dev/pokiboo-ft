package io.c4us.masterbackend.domain;

import java.time.LocalDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Règlement (total ou partiel) d'une commande à crédit. La ristourne du vendeur sur ce montant est gagnée
 * le jour du règlement : elle compte dans la paie du mois où l'argent est encaissé.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "reglement_commande", indexes = {
        @Index(name = "idx_reglement_structure_date", columnList = "structureId, dateReglement"),
        @Index(name = "idx_reglement_vendeur_date", columnList = "vendeurId, dateReglement"),
        @Index(name = "idx_reglement_commande", columnList = "commandId")})
public class ReglementCommande {
    @Id
    private String id;
    private String commandId;
    private String structureId;
    /** Vendeur de la commande : c'est lui qui gagne la ristourne. */
    private String vendeurId;
    private String vendeurNom;
    private Double montant;
    /** Ristourne du vendeur sur ce règlement, au taux de la commande. */
    private Double ristourne;
    private Double tauxRistourne;
    private String regleParId;
    private LocalDateTime dateReglement;
}
