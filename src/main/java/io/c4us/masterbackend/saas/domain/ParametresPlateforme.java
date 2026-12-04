package io.c4us.masterbackend.saas.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** Paramètres globaux de la plateforme (ligne unique, id = 1). */
@Entity
@Table(name = "saas_parametres")
@Getter @Setter
public class ParametresPlateforme {

    public static final long ID = 1L;

    @Id
    private Long id = ID;

    /** Montant fixe prélevé sur chaque inscription, gratuite ou payante. */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal commissionFixe = BigDecimal.ZERO;

    /** Pourcentage prélevé sur le prix de l'inscription. */
    @Column(nullable = false, precision = 5, scale = 2)
    private BigDecimal commissionPourcentage = BigDecimal.ZERO;

    @Column(nullable = false, length = 10)
    private String devise = "XOF";
}
