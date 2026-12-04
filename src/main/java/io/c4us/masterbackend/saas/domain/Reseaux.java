package io.c4us.masterbackend.saas.domain;

/** Coordonnées publiques et réseaux sociaux d'une organisation (stockés en JSON). */
public record Reseaux(
        String siteWeb,
        String facebook,
        String instagram,
        String linkedin,
        String whatsapp,
        String telephone) {}
