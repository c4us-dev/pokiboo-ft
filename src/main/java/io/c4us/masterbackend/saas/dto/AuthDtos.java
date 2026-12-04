package io.c4us.masterbackend.saas.dto;

import io.c4us.masterbackend.saas.domain.RoleCompte;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class AuthDtos {
    private AuthDtos() {}

    public record InscriptionOrganisationRequest(
            @NotBlank @Size(max = 120) String nomOrganisation,
            @Pattern(regexp = "^[a-z0-9](?:[a-z0-9-]{1,58}[a-z0-9])?$",
                     message = "Identifiant : 3 à 60 caractères, minuscules, chiffres et tirets.")
            String slug,
            @NotBlank @Size(max = 120) String nom,
            @NotBlank @Email @Size(max = 200) String email,
            @NotBlank @Size(min = 8, max = 100, message = "Le mot de passe doit contenir au moins 8 caractères.")
            String motDePasse) {}

    public record ConnexionRequest(@NotBlank @Email String email, @NotBlank String motDePasse) {}

    public record SessionResponse(String token, UUID compteId, String nom, String email, RoleCompte role,
                                  OrgDtos.OrganisationDto organisation) {}
}
