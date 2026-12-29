package io.c4us.masterbackend.saas.dto;

import java.util.List;

/** Statistiques de la plateforme Pokiboo pour le super-admin, globales ou d'un business. */
public final class StatistiquesDtos {
    private StatistiquesDtos() {}

    /**
     * Compteurs de commandes d'une période. Validées : réglées (COMPLETED) ; en crédit : avec un reste à payer
     * (PENDING) ; annulées : CANCELLED. Le montant des ventes, l'encaissé, le crédit et les ristournes ne
     * comptent pas les commandes annulées.
     */
    public record Compteurs(long commandes, long validees, long enCredit, long annulees,
                            double montantVentes, double encaisse, double credit, double ristournes) {}

    /** Un jour (AAAA-MM-JJ) ou un mois (AAAA-MM) de la série. */
    public record Point(String periode, Compteurs valeurs) {}

    /** Personnes d'un profil (Administrateur, Vente…), actives ou désactivées. */
    public record LigneProfil(String profil, long actifs, long desactives) {}

    public record Utilisateurs(long actifs, long desactives, List<LigneProfil> parProfil) {}

    /** Ligne du tableau des business (statistiques globales). */
    public record LigneStructure(String id, String nom, boolean suspendue, Compteurs valeurs,
                                 long membresActifs, long membresDesactives) {}

    public record Statistiques(String du, String au, String pas, String structureId, String structureNom,
                               Compteurs totaux, List<Point> serie, Utilisateurs utilisateurs,
                               List<LigneStructure> structures) {}
}
