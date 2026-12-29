package io.c4us.masterbackend.repo;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import io.c4us.masterbackend.DTOs.UserSalesDto;
import io.c4us.masterbackend.domain.Command;

public interface CommandRepo extends JpaRepository<Command, String> { // 👈 Changé Long en String

        List<Command> findByCodeStructureOrderByOrderDateDesc(String codeStructure);

        List<Command> findByCodeStructure(String codeStructure);

        /** Ventes non annulées d'un vendeur, toutes boutiques, sur une période. */
        @Query("SELECT c FROM Command c WHERE c.userId = :userId AND c.status <> 'CANCELLED' "
                        + "AND c.orderDate >= :du AND c.orderDate < :au")
        List<Command> ventesDuVendeur(@Param("userId") String userId, @Param("du") LocalDateTime du,
                        @Param("au") LocalDateTime au);

        /** Ventes non annulées d'une boutique sur une période (ristournes des vendeurs). */
        @Query("SELECT c FROM Command c WHERE c.codeStructure = :code AND c.status <> 'CANCELLED' "
                        + "AND c.orderDate >= :du AND c.orderDate < :au")
        List<Command> ventesValides(@Param("code") String code, @Param("du") LocalDateTime du,
                        @Param("au") LocalDateTime au);

        /**
         * SYNCHRONISATION (OFFLINE) :
         * Récupère les commandes créées/modifiées depuis la dernière synchro.
         */
        List<Command> findByCodeStructureAndLastUpdatedAfter(String codeStructure, LocalDateTime lastSync);

        // ✅ Somme Globale (Encaissé + Crédit) sur une période
        @Query("SELECT SUM(c.totalAmount + c.totalCredit) FROM Command c " +
                        "WHERE c.orderDate BETWEEN :startDate AND :endDate " +
                        "AND c.codeStructure = :code " +
                        "AND c.status <> 'CANCELLED'")
        Double sumGlobalBetweenDates(@Param("startDate") LocalDateTime startDate,
                        @Param("endDate") LocalDateTime endDate,
                        @Param("code") String code);

        // ✅ Somme par date (Total Encaissé + Total Crédit)
        @Query("SELECT SUM(c.totalAmount + c.totalCredit) FROM Command c " +
                        "WHERE c.codeStructure = :code " +
                        "AND c.orderDate >= :startOfDay AND c.orderDate <= :endOfDay " +
                        "AND c.status <> 'CANCELLED'")
        Double sumCommandesByDate(@Param("startOfDay") LocalDateTime startOfDay,
                        @Param("endOfDay") LocalDateTime endOfDay,
                        @Param("code") String code);

        // ✅ Somme uniquement des Crédits (Dettes en cours)
        @Query("SELECT SUM(c.totalCredit) FROM Command c " +
                        "WHERE c.codeStructure = :code " +
                        "AND c.orderDate >= :startOfDay AND c.orderDate <= :endOfDay " +
                        "AND c.status <> 'CANCELLED'")
        Double sumTotalCreditByDate(@Param("startOfDay") LocalDateTime startOfDay,
                        @Param("endOfDay") LocalDateTime endOfDay,
                        @Param("code") String code);

        // ✅ Répartition par mode de paiement
        @Query("SELECT c.paymentMethod, SUM(c.totalAmount + c.totalCredit) FROM Command c " +
                        "WHERE c.codeStructure = :code " +
                        "AND c.orderDate >= :start AND c.orderDate <= :end " +
                        "AND c.status <> 'CANCELLED' " +
                        "GROUP BY c.paymentMethod")
        List<Object[]> sumByPaymentMethod(
                        @Param("start") LocalDateTime start,
                        @Param("end") LocalDateTime end,
                        @Param("code") String code);

        @Query("SELECT new io.c4us.masterbackend.DTOs.UserSalesDto(" +
                        "c.userId, " +
                        "COALESCE(c.userName, 'Agent inconnu'), " +
                        "SUM(c.totalAmount + c.totalCredit)) " +
                        "FROM Command c " +
                        "WHERE c.codeStructure = :codeStructure " +
                        "AND c.status <> 'CANCELLED' " +
                        "GROUP BY c.userId, c.userName")
        List<UserSalesDto> getSalesGroupedByUser(@Param("codeStructure") String codeStructure);

@Query(value = "SELECT TO_CHAR(c.order_date, 'DD') AS jour, SUM(c.total_amount) AS total " +
                   "FROM commands c " +
                   "WHERE c.code_structure = :codeStructure " +
                   "AND TO_CHAR(c.order_date, 'YYYY-MM') = :yearMonth " +
                   "AND c.status = 'COMPLETED' " +
                   "AND c.deleted = false " +
                   "GROUP BY TO_CHAR(c.order_date, 'DD') " +
                   "ORDER BY jour ASC", 
           nativeQuery = true)
    List<Object[]> findDailySalesForMonth(
        @Param("codeStructure") String codeStructure, 
        @Param("yearMonth") String yearMonth
    );

        /** Ventes d'une boutique sur une période, annulées comprises (tableau de bord). */
        @Query("SELECT c FROM Command c WHERE c.codeStructure = :code AND c.deleted = false AND c.orderDate >= :du AND c.orderDate < :au")
        List<Command> ventesDeLaPeriode(@Param("code") String code, @Param("du") LocalDateTime du, @Param("au") LocalDateTime au);

        /** Commandes non réglées d'une boutique, de la plus ancienne à la plus récente. */
        @Query("SELECT c FROM Command c WHERE c.codeStructure = :code AND c.deleted = false AND c.status = 'PENDING' ORDER BY c.orderDate ASC")
        List<Command> nonReglees(@Param("code") String code);

        /**
         * Statistiques du super-admin : par business, jour et statut, nombre de commandes, montant des ventes
         * (encaissé + crédit), encaissé, crédit restant et ristournes gagnées le jour de la vente (celles des
         * règlements sont comptées le jour du règlement). Sans filtre de business si {@code code} est vide.
         */
        @Query(value = "SELECT c.code_structure, CAST(c.order_date AS date) AS jour, c.status, COUNT(*), "
                        + "COALESCE(SUM(COALESCE(c.total_amount, 0) + COALESCE(c.total_credit, 0)), 0), "
                        + "COALESCE(SUM(COALESCE(c.total_amount, 0)), 0), COALESCE(SUM(COALESCE(c.total_credit, 0)), 0), "
                        + "COALESCE(SUM(GREATEST(COALESCE(c.ristourne, 0) - COALESCE(c.ristourne_reglements, 0), 0)), 0) "
                        + "FROM commands c WHERE c.deleted = false AND c.order_date >= :du AND c.order_date < :au "
                        + "AND (CAST(:code AS text) IS NULL OR c.code_structure = CAST(:code AS text)) "
                        + "GROUP BY c.code_structure, CAST(c.order_date AS date), c.status", nativeQuery = true)
        List<Object[]> statistiques(@Param("du") LocalDateTime du, @Param("au") LocalDateTime au, @Param("code") String code);
}
