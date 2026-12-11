package io.c4us.masterbackend.DTOs;

import java.util.List;

/** Profil proposé à l'app (choix du profil d'un membre) et droits d'un profil. */
public record ProfilDto(String nom, String description, List<String> fonctionnalites) {}
