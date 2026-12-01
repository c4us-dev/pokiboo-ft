package io.c4us.masterbackend.DTOs;


import io.c4us.masterbackend.constant.ProfilParticipant;
import jakarta.validation.constraints.*;
import java.util.Set;

public record InscriptionRequest(
        @NotBlank(message = "Le nom est obligatoire") @Size(max = 100) String nom,
        @NotBlank(message = "Le prénom est obligatoire") @Size(max = 100) String prenom,
        @NotBlank(message = "L'email est obligatoire")
        @Email(message = "L'email n'est pas valide") @Size(max = 150) String email,
        @Size(max = 30) String telephone,
        @Size(max = 150) String organisation,
        @Size(max = 150) String fonction,
        @NotNull(message = "Le profil est obligatoire") ProfilParticipant profil,
        @NotEmpty(message = "Choisissez au moins une formation") Set<String> formations
) {}
