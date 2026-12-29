package io.c4us.masterbackend.saas.web;

import io.c4us.masterbackend.saas.dto.PokibooAdminDtos.*;
import io.c4us.masterbackend.saas.dto.StatistiquesDtos.Statistiques;
import io.c4us.masterbackend.saas.service.PokibooAdminService;
import io.c4us.masterbackend.saas.service.StatistiquesService;
import io.c4us.masterbackend.service.ModePaiementService;
import io.c4us.masterbackend.service.ProfilService;
import org.springframework.web.multipart.MultipartFile;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;

/** Administration de l'app Pokiboo (rôle SUPER_ADMIN, protégé par SaasSecurityConfig). */
@RestController
@RequestMapping("/api/saas/plateforme/pokiboo")
public class PokibooAdminController {

    private final PokibooAdminService service;
    private final ModePaiementService modesPaiement;
    private final ProfilService profils;
    private final StatistiquesService statistiques;

    public PokibooAdminController(PokibooAdminService service, ModePaiementService modesPaiement, ProfilService profils,
                                  StatistiquesService statistiques) {
        this.service = service;
        this.modesPaiement = modesPaiement;
        this.profils = profils;
        this.statistiques = statistiques;
    }

    // --- Statistiques (globales, ou d'un business avec ?structure=)

    @GetMapping("/statistiques")
    public Statistiques statistiques(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
                                     @RequestParam(defaultValue = StatistiquesService.JOUR) String pas,
                                     @RequestParam(required = false) String structure) {
        return statistiques.calculer(du, au, pas, structure);
    }

    // --- Profils et fonctionnalités

    @GetMapping("/fonctionnalites")
    public List<FonctionnaliteDto> fonctionnalites() { return profils.fonctionnalites(); }

    @GetMapping("/profils")
    public List<ProfilAdminDto> profils() { return profils.lister(); }

    @PostMapping("/profils")
    @ResponseStatus(HttpStatus.CREATED)
    public ProfilAdminDto creerProfil(@Valid @RequestBody ProfilRequest req) { return profils.creer(req); }

    @PutMapping("/profils/{id}")
    public ProfilAdminDto modifierProfil(@PathVariable String id, @Valid @RequestBody ProfilRequest req) { return profils.modifier(id, req); }

    @DeleteMapping("/profils/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void supprimerProfil(@PathVariable String id) { profils.supprimer(id); }

    // --- Modes de paiement

    @GetMapping("/modes-paiement")
    public List<ModePaiementAdminDto> modesPaiement() { return modesPaiement.lister(); }

    @PostMapping("/modes-paiement")
    @ResponseStatus(HttpStatus.CREATED)
    public ModePaiementAdminDto creerModePaiement(@Valid @RequestBody ModePaiementRequest req) { return modesPaiement.creer(req); }

    @PutMapping("/modes-paiement/{id}")
    public ModePaiementAdminDto modifierModePaiement(@PathVariable String id, @Valid @RequestBody ModePaiementRequest req) {
        return modesPaiement.modifier(id, req);
    }

    @DeleteMapping("/modes-paiement/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void supprimerModePaiement(@PathVariable String id) { modesPaiement.supprimer(id); }

    @PutMapping(path = "/modes-paiement/{id}/logo", consumes = "multipart/form-data")
    public ModePaiementAdminDto logoModePaiement(@PathVariable String id, @RequestParam("file") MultipartFile file) {
        return modesPaiement.changerLogo(id, file);
    }

    @DeleteMapping("/modes-paiement/{id}/logo")
    public ModePaiementAdminDto retirerLogoModePaiement(@PathVariable String id) { return modesPaiement.retirerLogo(id); }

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
