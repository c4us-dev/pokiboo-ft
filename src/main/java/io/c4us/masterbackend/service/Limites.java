package io.c4us.masterbackend.service;

import io.c4us.masterbackend.domain.Structure;

/**
 * Messages des limites de l'offre, montrés tels quels aux utilisateurs (web et mobile) : ce qui bloque,
 * le chiffre atteint, et ce que la personne peut faire. Ils commencent par « Limite atteinte » (code
 * QUOTA_EXCEEDED côté clients).
 */
public final class Limites {

    /** Les clients ne changent pas d'offre eux-mêmes : c'est Pokiboo qui le fait. */
    public static final String CONTACT = "contactez Pokiboo sur WhatsApp au +226 61 61 61 34 ou à support@c4uslabs.io";

    private Limites() {}

    private static String offre(Structure s) {
        String plan = s == null ? null : s.getPlanStructure();
        return plan == null || plan.isBlank() ? "Votre offre" : "Votre offre " + plan;
    }

    private static String nom(Structure s) {
        return s == null || s.getNomStructure() == null ? "ce business" : "« " + s.getNomStructure() + " »";
    }

    private static String pluriel(long n, String mot) {
        return n + " " + mot + (n > 1 ? "s" : "");
    }

    public static String utilisateurs(Structure s, long actuels, int max) {
        return "Limite atteinte : " + offre(s) + " permet " + pluriel(max, "personne") + " dans l'équipe de " + nom(s)
                + ", et elle en compte déjà " + actuels + ". Pour ajouter quelqu'un, retirez d'abord un membre de "
                + "l'équipe, ou passez à une offre supérieure : " + CONTACT + ".";
    }

    public static String categories(Structure s, long actuels, int max) {
        return "Limite atteinte : " + offre(s) + " permet " + pluriel(max, "catégorie") + " dans " + nom(s)
                + ", et vous en avez déjà " + actuels + ". Supprimez une catégorie que vous n'utilisez plus, "
                + "ou passez à une offre supérieure : " + CONTACT + ".";
    }

    public static String produits(Structure s, String categorie, long actuels, int max) {
        String cat = categorie == null || categorie.isBlank() ? "cette catégorie" : "la catégorie « " + categorie + " »";
        return "Limite atteinte : " + offre(s) + " permet " + pluriel(max, "produit") + " par catégorie, et "
                + cat + " en a déjà " + actuels + ". Ajoutez ce produit dans une autre catégorie, supprimez un "
                + "produit de celle-ci, ou passez à une offre supérieure : " + CONTACT + ".";
    }

    public static String business(String plan, long actuels, int max) {
        String o = plan == null || plan.isBlank() ? "Votre offre" : "Votre offre " + plan;
        return "Limite atteinte : " + o + " permet " + max + " business"
                + " par compte, et vous en avez déjà " + actuels + ". Pour en créer un autre, passez à une offre "
                + "supérieure : " + CONTACT + ".";
    }
}
