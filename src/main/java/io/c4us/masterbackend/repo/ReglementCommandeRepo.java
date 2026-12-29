package io.c4us.masterbackend.repo;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import io.c4us.masterbackend.domain.ReglementCommande;

/** Règlements des commandes à crédit ; ceux d'une commande annulée ne comptent plus. */
public interface ReglementCommandeRepo extends JpaRepository<ReglementCommande, String> {

    String VALIDE = "AND EXISTS (SELECT 1 FROM Command c WHERE c.id = r.commandId AND c.status <> 'CANCELLED' AND c.deleted = false) ";

    /** Règlements d'une boutique sur une période (ristournes des vendeurs). */
    @Query("SELECT r FROM ReglementCommande r WHERE r.structureId = :code AND r.dateReglement >= :du AND r.dateReglement < :au " + VALIDE)
    List<ReglementCommande> reglementsValides(@Param("code") String code, @Param("du") LocalDateTime du, @Param("au") LocalDateTime au);

    /** Règlements des commandes d'un vendeur, toutes boutiques, sur une période. */
    @Query("SELECT r FROM ReglementCommande r WHERE r.vendeurId = :userId AND r.dateReglement >= :du AND r.dateReglement < :au " + VALIDE)
    List<ReglementCommande> reglementsDuVendeur(@Param("userId") String userId, @Param("du") LocalDateTime du, @Param("au") LocalDateTime au);

    /**
     * Statistiques du super-admin : ristournes des règlements par business et par jour. Sans filtre de
     * business si {@code code} est vide.
     */
    @Query(value = "SELECT r.structure_id, CAST(r.date_reglement AS date) AS jour, COALESCE(SUM(COALESCE(r.ristourne, 0)), 0) "
            + "FROM reglement_commande r JOIN commands c ON c.id = r.command_id "
            + "WHERE c.status <> 'CANCELLED' AND c.deleted = false AND r.date_reglement >= :du AND r.date_reglement < :au "
            + "AND (CAST(:code AS text) IS NULL OR r.structure_id = CAST(:code AS text)) "
            + "GROUP BY r.structure_id, CAST(r.date_reglement AS date)", nativeQuery = true)
    List<Object[]> ristournesParJour(@Param("du") LocalDateTime du, @Param("au") LocalDateTime au, @Param("code") String code);
}
