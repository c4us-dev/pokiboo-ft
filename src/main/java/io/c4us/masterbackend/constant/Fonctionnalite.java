package io.c4us.masterbackend.constant;

/**
 * Fonctionnalités de l'app Pokiboo (web et mobile) qu'un profil peut ouvrir.
 * Le code (nom de la constante) est enregistré en base et lu par les applications :
 * ne pas renommer une constante existante.
 */
public enum Fonctionnalite {
    CAISSE("Ventes", "Vendre à la caisse", "Encaisser des ventes payées comptant."),
    VENTE_CREDIT("Ventes", "Vendre à crédit", "Enregistrer une vente qui sera payée plus tard."),
    VENTES_HISTORIQUE("Ventes", "Consulter les ventes", "Historique des ventes et réimpression des reçus."),
    CREDIT_REGLER("Ventes", "Encaisser un crédit", "Enregistrer le règlement d'une vente à crédit."),
    VENTE_ANNULER("Ventes", "Annuler une vente", "Annuler une vente déjà enregistrée."),
    STOCK_VOIR("Stock et catalogue", "Consulter le stock", "Voir les quantités et les alertes de stock."),
    STOCK("Stock et catalogue", "Ajuster le stock", "Enregistrer des entrées et corriger les quantités."),
    CATALOGUE("Stock et catalogue", "Gérer le catalogue", "Créer, modifier, masquer produits et catégories."),
    DEPENSES("Gestion", "Enregistrer les dépenses", "Saisir et consulter les dépenses du business."),
    TABLEAU_BORD("Gestion", "Tableau de bord", "Chiffre d'affaires, marges et statistiques."),
    EQUIPE("Administration", "Gérer l'équipe", "Ajouter, modifier ou désactiver les membres."),
    REGLAGES("Administration", "Réglages du business", "Informations du business et modes de paiement acceptés."),
    BUSINESS("Administration", "Gérer les business", "Créer, modifier, désactiver un business et gérer l'abonnement.");

    private final String groupe;
    private final String libelle;
    private final String description;

    Fonctionnalite(String groupe, String libelle, String description) {
        this.groupe = groupe;
        this.libelle = libelle;
        this.description = description;
    }

    public String getGroupe() { return groupe; }
    public String getLibelle() { return libelle; }
    public String getDescription() { return description; }
}
