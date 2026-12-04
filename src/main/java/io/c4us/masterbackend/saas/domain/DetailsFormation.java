package io.c4us.masterbackend.saas.domain;

import java.time.LocalDate;

/**
 * Informations de la formation affichées sur le formulaire et la brochure (stockées en JSON).
 * Tous les champs sont facultatifs. {@code programme} : une étape par ligne.
 */
public record DetailsFormation(
        String accroche,
        LocalDate dateDebut,
        LocalDate dateFin,
        String horaires,
        Modalite modalite,
        String lieu,
        String publicCible,
        String prerequis,
        String programme,
        String intervenants) {

    public enum Modalite { PRESENTIEL, EN_LIGNE, HYBRIDE }
}
