package io.c4us.masterbackend.saas.web;

import io.c4us.masterbackend.saas.dto.AuthDtos.ConnexionRequest;
import io.c4us.masterbackend.saas.dto.AuthDtos.InscriptionOrganisationRequest;
import io.c4us.masterbackend.saas.dto.AuthDtos.SessionResponse;
import io.c4us.masterbackend.saas.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/saas/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) { this.auth = auth; }

    @PostMapping("/inscription")
    @ResponseStatus(HttpStatus.CREATED)
    public SessionResponse inscription(@Valid @RequestBody InscriptionOrganisationRequest req) {
        return auth.inscrire(req);
    }

    @PostMapping("/connexion")
    public SessionResponse connexion(@Valid @RequestBody ConnexionRequest req) {
        return auth.connecter(req);
    }
}
