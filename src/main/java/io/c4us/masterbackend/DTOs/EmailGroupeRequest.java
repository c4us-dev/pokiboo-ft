package io.c4us.masterbackend.DTOs;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.Set;

public record EmailGroupeRequest(
        @NotEmpty(message = "Sélectionnez au moins un destinataire")
        @Size(max = 200, message = "Maximum 200 destinataires par envoi")
        Set<Long> ids,
        @NotBlank(message = "L'objet est obligatoire")
        @Size(max = 200, message = "L'objet est trop long") String sujet,
        @NotBlank(message = "Le message est obligatoire")
        @Size(max = 5000, message = "Le message est trop long") String message
) {}