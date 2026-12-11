package io.c4us.masterbackend.DTOs;

/** Échanges du programme de fidélité d'une boutique. */
public final class FideliteDtos {

    private FideliteDtos() {}

    /** Réglages du programme, envoyés et renvoyés tels quels. {@code inclusDansLAbonnement} : lecture seule. */
    public record Programme(
            boolean pointsActifs,
            String modePoints,
            Double pourcentagePoints,
            Double pointsParTranche,
            Double montantTranche,
            Double montantMinimum,
            boolean ristourneActive,
            Double tauxRistourne,
            Boolean inclusDansLAbonnement) {}

    /**
     * Ce qui revient à un employé sur une période : ses ventes, la ristourne de ces ventes, et son salaire
     * de base (null s'il n'est pas renseigné) ; {@code totalAVerser} = salaire de base + ristourne.
     */
    public record RistourneVendeur(String userId, String userName, long nombreVentes, double montantVentes, double ristourne,
            Double salaireBase, double totalAVerser) {}

    /** Résumé du mois d'un utilisateur, toutes boutiques confondues (menu « Mon profil »). */
    public record MonMois(String userId, String userName, String profil, String mois, long nombreVentes, double montantVentes,
            double ristourne, Double salaireBase, double totalAVerser, String userPhoto) {}

    /** Client d'une boutique et ses points. */
    public record ClientPoints(String id, String customerName, String numCust, double points, long nombreAchats) {}
}
