package io.c4us.masterbackend.DTOs;

import java.util.List;

/** Mode de paiement vu par un commerce : {@code disponible} indique s'il l'accepte. */
public record ModePaiementDto(String id, String nom, String logoUrl, int ordre, boolean disponible) {

    /** Choix des modes acceptés par un commerce (au moins un). */
    public record Selection(List<String> ids) {}
}
