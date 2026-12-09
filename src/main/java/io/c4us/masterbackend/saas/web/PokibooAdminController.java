package io.c4us.masterbackend.saas.web;

import io.c4us.masterbackend.saas.dto.PokibooAdminDtos.*;
import io.c4us.masterbackend.saas.service.PokibooAdminService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Administration de l'app Pokiboo (rôle SUPER_ADMIN, protégé par SaasSecurityConfig). */
@RestController
@RequestMapping("/api/saas/plateforme/pokiboo")
public class PokibooAdminController {

    private final PokibooAdminService service;

    public PokibooAdminController(PokibooAdminService service) { this.service = service; }

    @GetMapping("/types")
    public List<ReferentielDto> types() { return service.listerTypes(); }

    @PostMapping("/types")
    @ResponseStatus(HttpStatus.CREATED)
    public ReferentielDto creerType(@Valid @RequestBody ReferentielRequest req) { return service.creerType(req); }

    @PutMapping("/types/{id}")
    public ReferentielDto modifierType(@PathVariable String id, @Valid @RequestBody ReferentielRequest req) {
        return service.modifierType(id, req);
    }

    @DeleteMapping("/types/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void supprimerType(@PathVariable String id) { service.supprimerType(id); }

    @GetMapping("/villes")
    public List<ReferentielDto> villes() { return service.listerVilles(); }

    @PostMapping("/villes")
    @ResponseStatus(HttpStatus.CREATED)
    public ReferentielDto creerVille(@Valid @RequestBody ReferentielRequest req) { return service.creerVille(req); }

    @PutMapping("/villes/{id}")
    public ReferentielDto modifierVille(@PathVariable String id, @Valid @RequestBody ReferentielRequest req) {
        return service.modifierVille(id, req);
    }

    @DeleteMapping("/villes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void supprimerVille(@PathVariable String id) { service.supprimerVille(id); }

    @GetMapping("/plans")
    public List<PlanDto> plans() { return service.listerPlans(); }

    @PostMapping("/plans")
    @ResponseStatus(HttpStatus.CREATED)
    public PlanDto creerPlan(@Valid @RequestBody PlanRequest req) { return service.creerPlan(req); }

    @PutMapping("/plans/{id}")
    public PlanDto modifierPlan(@PathVariable Long id, @Valid @RequestBody PlanRequest req) {
        return service.modifierPlan(id, req);
    }

    @DeleteMapping("/plans/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void supprimerPlan(@PathVariable Long id) { service.supprimerPlan(id); }

    @GetMapping("/structures")
    public List<StructureAdminDto> structures() { return service.listerStructures(); }

    @PatchMapping("/structures/{id}/suspension")
    public StructureAdminDto suspension(@PathVariable String id, @Valid @RequestBody SuspensionRequest req) {
        return service.suspendre(id, req);
    }

    @PutMapping("/structures/{id}/plan")
    public StructureAdminDto plan(@PathVariable String id, @Valid @RequestBody PlanStructureRequest req) {
        return service.changerPlan(id, req);
    }
}
