package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.saas.domain.Formulaire;
import io.c4us.masterbackend.saas.domain.Organisation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Construction des URL absolues (logos dans les emails, liens publics des formulaires). */
@Component
public class SaasUrls {

    private final String api;
    private final String front;

    public SaasUrls(@Value("${app.api-url:http://localhost:8080}") String api,
                    @Value("${app.front-url:http://localhost:5173}") String front) {
        this.api = sansSlash(api);
        this.front = sansSlash(front);
    }

    public String logo(Organisation org) {
        return org.getLogoFichier() == null ? null : api + "/api/public/logos/" + org.getLogoFichier();
    }

    /** Logo spécifique au formulaire uniquement (null s'il n'en a pas). */
    public String logoFormulaire(Formulaire f) {
        return f.getLogoFichier() == null ? null : api + "/api/public/logos/" + f.getLogoFichier();
    }

    /** Logo affiché sur le formulaire : le sien, sinon celui de l'organisation. */
    public String logoAffiche(Formulaire f) {
        String propre = logoFormulaire(f);
        return propre != null ? propre : logo(f.getOrganisation());
    }

    public String affiche(Formulaire f) {
        return f.getAfficheFichier() == null ? null : api + "/api/public/logos/" + f.getAfficheFichier();
    }

    /** Page de partage (aperçu riche sur les réseaux sociaux, puis redirection vers le formulaire). */
    public String partage(Formulaire f) {
        return api + "/api/public/partage/" + f.getOrganisation().getSlug() + "/" + f.getSlug();
    }

    public String formulaire(Formulaire f) {
        return front + "/f/" + f.getOrganisation().getSlug() + "/" + f.getSlug();
    }

    private static String sansSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }
}
