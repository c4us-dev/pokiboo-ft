package io.c4us.masterbackend.saas.domain;

import java.util.List;

/**
 * Définition d'un champ, stockée en JSON dans {@link Formulaire#getChamps()}.
 * {@code cle} est l'identifiant technique utilisé dans les données soumises.
 */
public record ChampFormulaire(
        String cle,
        String libelle,
        TypeChamp type,
        boolean requis,
        List<String> options,
        String placeholder,
        String aide,
        Integer longueurMax) {}
