package io.c4us.masterbackend.constant;

/**
 * Fonctionnalités de l'app Pokiboo (web et mobile) qu'un profil peut ouvrir.
 * Le code (nom de la constante) est enregistré en base et lu par les applications :
 * ne pas renommer une constante existante. (CREDIT_REGLER, « Encaisser un crédit », a été fusionné dans CAISSE.)
 */
public enum Fonctionnalite {
    CAISSE("Ventes", "Encaisser", "Bouton Payer : enregistrer une vente réglée, régler les commandes et valider celles des vendeurs avec son code QR."),
    VENTE_CREDIT("Ventes", "Vente à crédit", "Bouton Commander : enregistrer une vente non réglée, à faire régler ensuite."),
    VENTES_HISTORIQUE("Ventes", "Voir les ventes de toute l'équipe", "Sans ce droit, chacun ne voit que ses propres ventes et commandes (web et téléphone)."),
    VENTE_ANNULER("Ventes", "Annuler une vente", "Annuler une vente déjà enregistrée."),
    STOCK_VOIR("Stock et catalogue", "Consulter le stock", "Voir les quantités et les alertes de stock."),
    STOCK("Stock et catalogue", "Ajuster le stock", "Enregistrer des entrées et corriger les quantités."),
    CATALOGUE("Stock et catalogue", "Gérer le catalogue", "Créer, modifier, masquer produits et catégories."),
    DEPENSES("Gestion", "Enregistrer les dépenses", "Saisir et consulter les dépenses du business."),
    TABLEAU_BORD("Gestion", "Tableau de bord", "Chiffre d'affaires, marges et statistiques."),
    PAIE("Gestion", "Payer les salaires", "Payer le salaire de base et la ristourne des employés, imprimer les reçus de paie."),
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
