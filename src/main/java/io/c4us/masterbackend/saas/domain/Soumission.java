package io.c4us.masterbackend.saas.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Une inscription reçue sur un formulaire. */
@Entity
@Table(name = "saas_soumission", indexes = {
        @Index(name = "idx_soumission_formulaire", columnList = "formulaire_id, createdAt"),
        @Index(name = "idx_soumission_org", columnList = "organisation_id, createdAt"),
        @Index(name = "idx_soumission_email", columnList = "formulaire_id, email")})
@Getter @Setter
public class Soumission {

    @Id
    private UUID id = UUID.randomUUID();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "formulaire_id", nullable = false)
    private Formulaire formulaire;

    /** Dénormalisé pour l'isolation et les statistiques par organisation. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organisation_id", nullable = false)
    private Organisation organisation;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> donnees = new LinkedHashMap<>();

    /** Email extrait du premier champ EMAIL (pour la confirmation et le dédoublonnage). */
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatutSoumission statut = StatutSoumission.EN_ATTENTE;

    /** Instantané du prix et de la commission au moment de l'inscription. */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal montant = BigDecimal.ZERO;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal commission = BigDecimal.ZERO;

    @Column(length = 10)
    private String devise;

    /** Date de paiement (null = non payée). Posée par le paiement en ligne, ou à la main par la plateforme. */
    private Instant payeLe;

    @Column(length = 120)
    private String referencePaiement;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
