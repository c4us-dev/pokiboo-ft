package io.c4us.masterbackend.DTOs;

import io.c4us.masterbackend.constant.ProfilParticipant;
import io.c4us.masterbackend.constant.StatutInscription;
import java.time.Instant;
import java.util.List;

public record InscriptionAdminDto(Long id, String nom, String prenom, String email,
                                  String telephone, String organisation, String fonction,
                                  ProfilParticipant profil, StatutInscription statut,
                                  Instant createdAt, List<String> formations) {}