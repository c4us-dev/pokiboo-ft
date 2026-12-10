package io.c4us.masterbackend.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Mode de paiement choisi par une structure. Une structure sans aucune ligne accepte
 * tous les modes proposés par Pokiboo.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "structure_mode_paiement",
        uniqueConstraints = @UniqueConstraint(name = "uk_structure_mode_paiement", columnNames = {"structure_id", "mode_id"}),
        indexes = @Index(name = "idx_structure_mode_paiement_structure", columnList = "structure_id"))
public class ModePaiementStructure {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "structure_id", nullable = false)
    private String structureId;

    @Column(name = "mode_id", nullable = false)
    private String modeId;

    public ModePaiementStructure(String structureId, String modeId) {
        this.structureId = structureId;
        this.modeId = modeId;
    }
}
