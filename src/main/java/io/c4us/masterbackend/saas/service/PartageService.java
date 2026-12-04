package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.saas.domain.DetailsFormation;
import io.c4us.masterbackend.saas.domain.Formulaire;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Page HTML de partage : balises Open Graph lues par Facebook, WhatsApp, LinkedIn, X…
 * (le frontend étant une application JavaScript, les robots des réseaux ne voient pas son contenu),
 * puis redirection immédiate du visiteur vers le formulaire.
 */
@Service
public class PartageService {

    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH);

    private final SoumissionService soumissions;
    private final SaasUrls urls;

    public PartageService(SoumissionService soumissions, SaasUrls urls) {
        this.soumissions = soumissions;
        this.urls = urls;
    }

    @Transactional(readOnly = true)
    public String page(String orgSlug, String slug) {
        Formulaire f = soumissions.chargerPublic(orgSlug, slug);
        String org = f.getOrganisation().getNom();
        String cible = urls.formulaire(f);
        String image = urls.affiche(f) != null ? urls.affiche(f) : urls.logoAffiche(f);
        boolean affiche = urls.affiche(f) != null;
        String description = description(f);

        StringBuilder h = new StringBuilder("<!DOCTYPE html><html lang=\"fr\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<title>").append(e(f.getTitre())).append(" · ").append(e(org)).append("</title>")
                .append(meta("name", "description", description))
                .append(meta("property", "og:type", "website"))
                .append(meta("property", "og:site_name", org))
                .append(meta("property", "og:locale", "fr_FR"))
                .append(meta("property", "og:title", f.getTitre()))
                .append(meta("property", "og:description", description))
                .append(meta("property", "og:url", urls.partage(f)))
                .append(meta("name", "twitter:card", affiche ? "summary_large_image" : "summary"))
                .append(meta("name", "twitter:title", f.getTitre()))
                .append(meta("name", "twitter:description", description));
        if (image != null) {
            h.append(meta("property", "og:image", image)).append(meta("name", "twitter:image", image));
            if (affiche) {
                h.append(meta("property", "og:image:width", "1080")).append(meta("property", "og:image:height", "1350"));
            }
        }
        h.append("<link rel=\"canonical\" href=\"").append(e(cible)).append("\">")
         .append("<meta http-equiv=\"refresh\" content=\"0;url=").append(e(cible)).append("\">")
         .append("</head><body style=\"font-family:sans-serif;padding:2rem\">")
         .append("<p>Redirection vers le formulaire d'inscription… <a href=\"").append(e(cible)).append("\">Continuer</a></p>")
         .append("</body></html>");
        return h.toString();
    }

    /** Accroche (ou début de la description) + dates + lieu, 300 caractères max. */
    private static String description(Formulaire f) {
        DetailsFormation d = f.getDetails();
        List<String> morceaux = new ArrayList<>();
        String texte = d != null && d.accroche() != null ? d.accroche() : f.getDescription();
        if (texte != null) morceaux.add(texte.replaceAll("\\s+", " ").trim());
        if (d != null) {
            if (d.dateDebut() != null) {
                morceaux.add(d.dateFin() != null && !d.dateFin().equals(d.dateDebut())
                        ? "Du " + JOUR.format(d.dateDebut()) + " au " + JOUR.format(d.dateFin())
                        : "Le " + JOUR.format(d.dateDebut()));
            }
            if (d.modalite() == DetailsFormation.Modalite.EN_LIGNE) morceaux.add("En ligne");
            else if (d.lieu() != null) morceaux.add(d.lieu());
        }
        if (morceaux.isEmpty()) morceaux.add("Inscrivez-vous en ligne.");
        String r = String.join(" · ", morceaux);
        return r.length() > 300 ? r.substring(0, 297) + "…" : r;
    }

    private static String meta(String attribut, String nom, String valeur) {
        return "<meta " + attribut + "=\"" + nom + "\" content=\"" + e(valeur) + "\">";
    }

    private static String e(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s, "UTF-8");
    }
}
