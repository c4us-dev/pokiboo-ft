package io.c4us.masterbackend.saas.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "saas_formulaire",
       uniqueConstraints = @UniqueConstraint(columnNames = {"organisation_id", "slug"}))
@Getter @Setter
public class Formulaire {

    @Id
    private UUID id = UUID.randomUUID();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organisation_id", nullable = false)
    private Organisation organisation;

    @Column(nullable = false, length = 80)
    private String slug;

    @Column(nullable = false)
    private String titre;

    @Column(length = 5000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatutFormulaire statut = StatutFormulaire.BROUILLON;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<ChampFormulaire> champs = new ArrayList<>();

    /** Prix de l'inscription (null ou 0 = gratuit). */
    @Column(precision = 12, scale = 2)
    private BigDecimal prix;

    @Column(length = 10)
    private String devise;

    /** Nombre maximum d'inscriptions (null = illimité). */
    private Integer capacite;

    private Instant ouverture;
    private Instant fermeture;

    /** Refuser deux inscriptions avec le même email sur ce formulaire. */
    @Column(nullable = false)
    private boolean emailUnique = true;

    @Column(length = 2000)
    private String messageConfirmation;

    /** Logo propre au formulaire (null = logo de l'organisation). */
    private String logoFichier;

    /** Détails de la formation (dates, lieu, programme…) pour le formulaire et la brochure. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private DetailsFormation details;

    /** Visuel de partage généré (image des réseaux sociaux), null tant qu'il n'a pas été créé. */
    private String afficheFichier;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    private Instant updatedAt;

    @PreUpdate
    void onUpdate() { updatedAt = Instant.now(); }
}
