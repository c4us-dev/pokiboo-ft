package io.c4us.masterbackend.ressource;

import io.c4us.masterbackend.DTOs.ActivationRequest;
import io.c4us.masterbackend.DTOs.FormationAdminDto;
import io.c4us.masterbackend.DTOs.FormationAdminRequest;
import io.c4us.masterbackend.service.AdminTokenVerifier;
import io.c4us.masterbackend.service.FormationAdminService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/formations")
public class AdminFormationResource {

    private final FormationAdminService service;
    private final AdminTokenVerifier auth;

    public AdminFormationResource(FormationAdminService service, AdminTokenVerifier auth) {
        this.service = service;
        this.auth = auth;
    }

    @GetMapping
    public List<FormationAdminDto> lister(
            @RequestHeader(value = "X-Admin-Token", required = false) String token) {
        auth.verifier(token);
        return service.lister();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FormationAdminDto creer(
            @RequestHeader(value = "X-Admin-Token", required = false) String token,
            @Valid @RequestBody FormationAdminRequest req) {
        auth.verifier(token);
        return service.creer(req);
    }

    @PutMapping("/{id}")
    public FormationAdminDto modifier(
            @RequestHeader(value = "X-Admin-Token", required = false) String token,
            @PathVariable Long id,
            @Valid @RequestBody FormationAdminRequest req) {
        auth.verifier(token);
        return service.modifier(id, req);
    }

    @PatchMapping("/{id}/actif")
    public FormationAdminDto changerActif(
            @RequestHeader(value = "X-Admin-Token", required = false) String token,
            @PathVariable Long id,
            @Valid @RequestBody ActivationRequest req) {
        auth.verifier(token);
        return service.changerActif(id, req.actif());
    }
}