package io.c4us.masterbackend.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Mode de paiement proposé par Pokiboo (Espèces, Orange Money…), géré par le super-admin.
 * Les ventes enregistrent le nom du mode : un renommage ne modifie pas l'historique.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "mode_paiement")
public class ModePaiement {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private String id;

    @Column(nullable = false, unique = true)
    private String nom;

    /** Nom du fichier de logo (stockage des logos), ou null. */
    private String logo;

    private boolean actif = true;

    private int ordre;
}
