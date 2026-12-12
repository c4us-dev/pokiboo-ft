package io.c4us.masterbackend.DTOs;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Paie des employés et tableau de bord du business. */
public final class PaieDtos {
    private PaieDtos() {}

    public record Paiement(String id, String userId, String userName, String mois, double montant, String modePaiement,
            String note, String payeParNom, LocalDateTime datePaiement, Double salaireBase, double ristourne, double retenue) {}

    /** Ligne de l'écran Paie. statut : A_PAYER, PARTIEL, PAYE, RIEN (rien de dû). */
    public record LignePaie(String userId, String userName, String profil, String userPhoto, long nombreVentes,
            double montantVentes, Double salaireBase, double ristourne, double retenue, double totalDu, double verse,
            double reste, double tropPercu, String statut, List<Paiement> paiements) {}

    public record PaieDuMois(String mois, double totalDu, double totalVerse, double totalReste, List<LignePaie> employes) {}

    public record PaiementRequest(String userId, String mois, Double montant, String modePaiement, String note, String payeParId) {}

    /** Ce que l'employé a reçu pour un mois, toutes boutiques. */
    public record MaPaie(String mois, double verse, List<Paiement> paiements) {}

    // --- Tableau de bord

    public record Jour(String date, double ventes, double depenses) {}
    public record Membre(String userId, String userName, String profil, long nombreVentes, double montantVentes,
            double ristourne, double encaisse, long validesParQr, long nonReglees, double montantNonRegle,
            Double salaireBase, double paieDue, double paieVersee, double paieReste) {}
    public record NonReglee(String id, String client, String vendeur, double reste, LocalDateTime date, long jours) {}
    public record Produit(String nom, double quantite, double montant) {}
    public record StockBas(String id, String nom, double quantite, double seuil) {}
    public record AVerifier(long qrSignales, long annulees, double montantAnnule, List<StockBas> stockBas) {}

    public record TableauDeBord(String du, String au, String moisPaie,
            long nombreVentes, double ventes, double encaisse, double nonRegle, double depenses,
            double salairesVerses, double paieDue, double paieReste, double benefice, double panierMoyen,
            List<Jour> evolution, Map<String, Double> modes, List<Membre> equipe, List<NonReglee> nonReglees,
            double totalNonRegle, List<Produit> topProduits, AVerifier aVerifier) {}
}
