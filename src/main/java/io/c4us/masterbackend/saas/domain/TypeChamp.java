package io.c4us.masterbackend.saas.domain;

public enum TypeChamp {
    TEXTE, TEXTE_LONG, EMAIL, TELEPHONE, NOMBRE, DATE,
    /** Un seul choix parmi les options. */
    LISTE,
    /** Plusieurs choix parmi les options. */
    CHOIX_MULTIPLE,
    /** Oui / non (ex : acceptation des conditions). */
    CASE_A_COCHER
}
