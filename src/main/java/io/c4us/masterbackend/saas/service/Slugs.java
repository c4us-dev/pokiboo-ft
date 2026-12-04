package io.c4us.masterbackend.saas.service;

import java.text.Normalizer;
import java.util.Locale;

final class Slugs {
    private Slugs() {}

    /** « École Saint-Jean » → « ecole-saint-jean » (60 caractères max). */
    static String depuis(String texte) {
        String s = Normalizer.normalize(texte, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        if (s.length() > 50) s = s.substring(0, 50).replaceAll("-+$", "");
        return s.length() < 3 ? (s + "-org").replaceAll("^-", "") : s;
    }
}
