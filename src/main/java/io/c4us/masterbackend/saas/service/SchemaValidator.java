package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.saas.domain.ChampFormulaire;
import io.c4us.masterbackend.saas.domain.TypeChamp;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Valide la définition d'un formulaire (côté organisation) et les réponses soumises (côté public).
 * Toutes les erreurs sont des {@link IllegalArgumentException} (HTTP 400).
 */
@Component
public class SchemaValidator {

    private static final Pattern CLE = Pattern.compile("^[a-z][a-z0-9_]{0,49}$");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]{2,}$");
    private static final Pattern TELEPHONE = Pattern.compile("^\\+?[0-9 ().-]{6,20}$");
    private static final int MAX_TEXTE = 500;
    private static final int MAX_TEXTE_LONG = 5000;
    private static final int MAX_OPTIONS = 100;

    // ------------------------------------------------------------------ définition

    /** Vérifie et normalise la liste des champs d'un formulaire. */
    public List<ChampFormulaire> validerDefinition(List<ChampFormulaire> champs) {
        Set<String> cles = new HashSet<>();
        List<ChampFormulaire> resultat = new ArrayList<>();
        for (ChampFormulaire c : champs) {
            if (c == null || c.type() == null) throw erreur("Chaque champ doit avoir un type.");
            String libelle = trim(c.libelle());
            if (libelle == null || libelle.length() > 200) {
                throw erreur("Chaque champ doit avoir un libellé (200 caractères max).");
            }
            String cle = trim(c.cle());
            if (cle == null || !CLE.matcher(cle).matches()) {
                throw erreur("Clé invalide pour « " + libelle + " » : minuscules, chiffres et _ ; commence par une lettre.");
            }
            if (!cles.add(cle)) throw erreur("La clé « " + cle + " » est utilisée deux fois.");

            List<String> options = null;
            if (c.type() == TypeChamp.LISTE || c.type() == TypeChamp.CHOIX_MULTIPLE) {
                if (c.options() == null || c.options().isEmpty()) {
                    throw erreur("Le champ « " + libelle + " » doit proposer au moins une option.");
                }
                LinkedHashSet<String> uniques = new LinkedHashSet<>();
                for (String o : c.options()) {
                    String v = trim(o);
                    if (v == null || v.length() > 200) throw erreur("Option vide ou trop longue dans « " + libelle + " ».");
                    uniques.add(v);
                }
                if (uniques.size() > MAX_OPTIONS) throw erreur("Trop d'options dans « " + libelle + " ».");
                options = List.copyOf(uniques);
            }

            Integer max = c.longueurMax();
            int plafond = c.type() == TypeChamp.TEXTE_LONG ? MAX_TEXTE_LONG : MAX_TEXTE;
            if (max != null && (max < 1 || max > plafond)) {
                throw erreur("Longueur maximale invalide pour « " + libelle + " » (1 à " + plafond + ").");
            }

            resultat.add(new ChampFormulaire(cle, libelle, c.type(), c.requis(), options,
                    tronquer(trim(c.placeholder()), 200), tronquer(trim(c.aide()), 500), max));
        }
        return resultat;
    }

    // ------------------------------------------------------------------ réponses

    /**
     * Valide les réponses par rapport au schéma et renvoie les valeurs normalisées,
     * dans l'ordre des champs. Les clés inconnues sont refusées.
     */
    public Map<String, Object> validerReponses(List<ChampFormulaire> champs, Map<String, Object> donnees) {
        Map<String, ChampFormulaire> parCle = new LinkedHashMap<>();
        champs.forEach(c -> parCle.put(c.cle(), c));
        for (String cle : donnees.keySet()) {
            if (!parCle.containsKey(cle)) throw erreur("Champ inconnu : " + cle);
        }

        Map<String, Object> resultat = new LinkedHashMap<>();
        for (ChampFormulaire c : champs) {
            Object valeur = normaliser(c, donnees.get(c.cle()));
            if (valeur == null) {
                if (c.requis()) throw erreur("Le champ « " + c.libelle() + " » est obligatoire.");
                continue;
            }
            resultat.put(c.cle(), valeur);
        }
        return resultat;
    }

    /** Renvoie la valeur normalisée, ou null si vide. */
    private Object normaliser(ChampFormulaire c, Object brut) {
        if (brut == null) return null;
        String nom = "« " + c.libelle() + " »";
        return switch (c.type()) {
            case TEXTE, TEXTE_LONG -> {
                String s = texte(brut, nom);
                int max = c.longueurMax() != null ? c.longueurMax()
                        : (c.type() == TypeChamp.TEXTE_LONG ? MAX_TEXTE_LONG : MAX_TEXTE);
                if (s != null && s.length() > max) throw erreur(nom + " dépasse " + max + " caractères.");
                yield s;
            }
            case EMAIL -> {
                String s = texte(brut, nom);
                if (s == null) yield null;
                s = s.toLowerCase();
                if (s.length() > 254 || !EMAIL.matcher(s).matches()) throw erreur(nom + " : adresse email invalide.");
                yield s;
            }
            case TELEPHONE -> {
                String s = texte(brut, nom);
                if (s != null && !TELEPHONE.matcher(s).matches()) throw erreur(nom + " : numéro de téléphone invalide.");
                yield s;
            }
            case NOMBRE -> {
                if (brut instanceof Number n) yield new BigDecimal(n.toString());
                String s = texte(brut, nom);
                if (s == null) yield null;
                try {
                    yield new BigDecimal(s.replace(',', '.'));
                } catch (NumberFormatException e) {
                    throw erreur(nom + " doit être un nombre.");
                }
            }
            case DATE -> {
                String s = texte(brut, nom);
                if (s == null) yield null;
                try {
                    yield LocalDate.parse(s).toString();
                } catch (DateTimeParseException e) {
                    throw erreur(nom + " : date attendue au format AAAA-MM-JJ.");
                }
            }
            case LISTE -> {
                String s = texte(brut, nom);
                if (s != null && !c.options().contains(s)) throw erreur(nom + " : choix non autorisé.");
                yield s;
            }
            case CHOIX_MULTIPLE -> {
                if (!(brut instanceof Collection<?> liste)) throw erreur(nom + " : liste de choix attendue.");
                LinkedHashSet<String> choix = new LinkedHashSet<>();
                for (Object o : liste) {
                    if (!(o instanceof String s) || !c.options().contains(s.trim())) {
                        throw erreur(nom + " : choix non autorisé.");
                    }
                    choix.add(s.trim());
                }
                yield choix.isEmpty() ? null : List.copyOf(choix);
            }
            case CASE_A_COCHER -> {
                if (!(brut instanceof Boolean b)) throw erreur(nom + " : valeur oui/non attendue.");
                // Une case obligatoire doit être cochée (ex : acceptation des conditions)
                yield b ? Boolean.TRUE : (c.requis() ? null : Boolean.FALSE);
            }
        };
    }

    /** Premier champ EMAIL renseigné, pour la confirmation et le dédoublonnage. */
    public String extraireEmail(List<ChampFormulaire> champs, Map<String, Object> donnees) {
        return champs.stream()
                .filter(c -> c.type() == TypeChamp.EMAIL)
                .map(c -> donnees.get(c.cle()))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .findFirst().orElse(null);
    }

    private static String texte(Object brut, String nom) {
        if (!(brut instanceof String) && !(brut instanceof Number)) throw erreur(nom + " : texte attendu.");
        return trim(brut.toString());
    }

    private static String trim(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static String tronquer(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private static IllegalArgumentException erreur(String message) {
        return new IllegalArgumentException(message);
    }
}
