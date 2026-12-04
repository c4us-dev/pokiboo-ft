package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.saas.domain.DetailsFormation;
import io.c4us.masterbackend.saas.domain.Reseaux;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/** Normalise les détails de formation et les réseaux sociaux (textes publics, affichés sur les brochures). */
@Component
public class BrochureValidator {

    /** Liens publics : http(s) uniquement (pas de javascript:, data:…). */
    private static final Pattern URL =
            Pattern.compile("^https?://[a-z0-9.-]+\\.[a-z]{2,}(?:[/?#][^\\s<>\"']*)?$", Pattern.CASE_INSENSITIVE);
    /** Un autre schéma (javascript:, data:, mailto:…) est refusé, jamais complété en https://. */
    private static final Pattern SCHEMA = Pattern.compile("^[a-z][a-z0-9+.-]*:", Pattern.CASE_INSENSITIVE);
    private static final Pattern TELEPHONE = Pattern.compile("^\\+?[0-9 ().-]{6,20}$");

    public DetailsFormation details(DetailsFormation d) {
        if (d == null) return null;
        if (d.dateDebut() != null && d.dateFin() != null && d.dateFin().isBefore(d.dateDebut())) {
            throw new IllegalArgumentException("La date de fin de la formation précède la date de début.");
        }
        DetailsFormation n = new DetailsFormation(
                texte(d.accroche(), 200, "L'accroche"),
                d.dateDebut(), d.dateFin(),
                texte(d.horaires(), 100, "Les horaires"),
                d.modalite(),
                texte(d.lieu(), 200, "Le lieu"),
                texte(d.publicCible(), 1000, "Le public cible"),
                texte(d.prerequis(), 1000, "Les prérequis"),
                texte(d.programme(), 3000, "Le programme"),
                texte(d.intervenants(), 1000, "Les intervenants"));
        return n.equals(new DetailsFormation(null, null, null, null, null, null, null, null, null, null)) ? null : n;
    }

    public Reseaux reseaux(Reseaux r) {
        if (r == null) return null;
        Reseaux n = new Reseaux(lien(r.siteWeb(), "Site web"), lien(r.facebook(), "Facebook"),
                lien(r.instagram(), "Instagram"), lien(r.linkedin(), "LinkedIn"),
                telephone(r.whatsapp(), "WhatsApp"), telephone(r.telephone(), "Téléphone"));
        return n.equals(new Reseaux(null, null, null, null, null, null)) ? null : n;
    }

    private static String texte(String s, int max, String nom) {
        String t = vide(s);
        if (t != null && t.length() > max) throw new IllegalArgumentException(nom + " dépasse " + max + " caractères.");
        return t;
    }

    private static String lien(String s, String nom) {
        String t = vide(s);
        if (t == null) return null;
        boolean http = t.toLowerCase().startsWith("http://") || t.toLowerCase().startsWith("https://");
        if (!http && SCHEMA.matcher(t).find()) throw new IllegalArgumentException(nom + " : lien invalide (https://…).");
        if (!http) t = "https://" + t;
        if (t.length() > 300 || !URL.matcher(t).matches()) throw new IllegalArgumentException(nom + " : lien invalide (https://…).");
        return t;
    }

    private static String telephone(String s, String nom) {
        String t = vide(s);
        if (t != null && !TELEPHONE.matcher(t).matches()) throw new IllegalArgumentException(nom + " : numéro invalide.");
        return t;
    }

    private static String vide(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
