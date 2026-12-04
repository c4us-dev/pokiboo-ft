package io.c4us.masterbackend.saas.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Organisation cliente (tenant) du SaaS. */
@Entity
@Table(name = "saas_organisation")
@Getter @Setter
public class Organisation {

    @Id
    private UUID id = UUID.randomUUID();

    /** Identifiant public dans les URL : /f/{slug}/... */
    @Column(nullable = false, unique = true, length = 60)
    private String slug;

    @Column(nullable = false)
    private String nom;

    /** Nom du fichier logo dans le stockage (null = pas de logo). */
    private String logoFichier;

    @Column(length = 7)
    private String couleur = "#007396";

    /** Adresse de réponse des emails envoyés aux inscrits. */
    private String emailContact;

    /** Site web, réseaux sociaux et téléphone, affichés sur les brochures. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Reseaux reseaux;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatutOrganisation statut = StatutOrganisation.ACTIVE;

    /** Surcharges de la commission plateforme (null = valeur globale). */
    @Column(precision = 12, scale = 2)
    private BigDecimal commissionFixe;

    @Column(precision = 5, scale = 2)
    private BigDecimal commissionPourcentage;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
