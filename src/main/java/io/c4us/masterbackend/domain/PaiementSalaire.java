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
 * Versement à un employé pour un mois : avance ou solde de son salaire de base et de sa ristourne.
 * Le salaire et la ristourne du moment sont gardés, pour le reçu de paie et l'historique.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "paiement_salaire", indexes = {
        @Index(name = "idx_paie_structure_mois", columnList = "structureId, mois"),
        @Index(name = "idx_paie_user_mois", columnList = "userId, mois")})
public class PaiementSalaire {
    @Id
    private String id;
    private String structureId;
    private String userId;
    private String userName;
    /** Mois payé, AAAA-MM. */
    private String mois;
    private Double salaireBase;
    private Double ristourne;
    /** Trop-perçu du mois précédent retenu sur ce mois. */
    private Double retenue;
    private Double montant;
    private String modePaiement;
    private String note;
    private String payeParId;
    private String payeParNom;
    private LocalDateTime datePaiement;
    /** Dépense « Salaires » créée avec le paiement. */
    private Long depenseId;
}
