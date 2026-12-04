package io.c4us.masterbackend.saas.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Demande de reversement du solde d'une organisation (traitée par la plateforme). */
@Entity
@Table(name = "saas_retrait", indexes = {
        @Index(name = "idx_retrait_org", columnList = "organisation_id, createdAt"),
        @Index(name = "idx_retrait_statut", columnList = "statut, createdAt")})
@Getter @Setter
public class Retrait {

    @Id
    private UUID id = UUID.randomUUID();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organisation_id", nullable = false)
    private Organisation organisation;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal montant;

    @Column(nullable = false, length = 10)
    private String devise;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MoyenRetrait moyen;

    /** Numéro Mobile Money ou coordonnées bancaires. */
    @Column(nullable = false, length = 100)
    private String numero;

    @Column(nullable = false, length = 120)
    private String titulaire;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatutRetrait statut = StatutRetrait.DEMANDE;

    /** Nom et email du compte qui a fait la demande. */
    @Column(nullable = false, length = 250)
    private String demandePar;

    /** Référence de la transaction (PAYE) ou motif (REFUSE). */
    @Column(length = 120)
    private String reference;

    @Column(length = 500)
    private String motif;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    private Instant traiteLe;
}
