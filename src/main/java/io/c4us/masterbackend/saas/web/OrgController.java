package io.c4us.masterbackend.saas.web;

import io.c4us.masterbackend.saas.dto.FinanceDtos.FinancesDto;
import io.c4us.masterbackend.saas.dto.FinanceDtos.RetraitDto;
import io.c4us.masterbackend.saas.dto.FinanceDtos.RetraitRequest;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.FormulaireDto;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.FormulaireRequest;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.SoumissionDto;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.StatutFormulaireRequest;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.StatutSoumissionRequest;
import io.c4us.masterbackend.saas.dto.OrgDtos.ModifierOrganisationRequest;
import io.c4us.masterbackend.saas.dto.OrgDtos.OrganisationDto;
import io.c4us.masterbackend.saas.dto.StatsDtos.StatsOrganisation;
import io.c4us.masterbackend.saas.security.Session;
import io.c4us.masterbackend.saas.service.FinanceService;
import io.c4us.masterbackend.saas.service.FormulaireService;
import io.c4us.masterbackend.saas.service.OrganisationService;
import io.c4us.masterbackend.saas.service.PlateformeService;
import io.c4us.masterbackend.saas.service.SoumissionService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Espace d'administration d'une organisation (rôle ORG_ADMIN). L'organisation vient du JWT. */
@RestController
@RequestMapping("/api/saas/org")
public class OrgController {

    private final OrganisationService organisations;
    private final FormulaireService formulaires;
    private final SoumissionService soumissions;
    private final PlateformeService plateforme;
    private final FinanceService finances;

    public OrgController(OrganisationService organisations, FormulaireService formulaires,
                         SoumissionService soumissions, PlateformeService plateforme, FinanceService finances) {
        this.organisations = organisations;
        this.formulaires = formulaires;
        this.soumissions = soumissions;
        this.plateforme = plateforme;
        this.finances = finances;
    }

    // ---------------------------------------------------------------- organisation

    @GetMapping
    public OrganisationDto moi(@AuthenticationPrincipal Jwt jwt) {
        return organisations.lire(org(jwt));
    }

    @PutMapping
    public OrganisationDto modifier(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ModifierOrganisationRequest req) {
        return organisations.modifier(org(jwt), req);
    }

    @PostMapping(value = "/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public OrganisationDto logo(@AuthenticationPrincipal Jwt jwt, @RequestParam("fichier") MultipartFile fichier) {
        return organisations.changerLogo(org(jwt), fichier);
    }

    @DeleteMapping("/logo")
    public OrganisationDto supprimerLogo(@AuthenticationPrincipal Jwt jwt) {
        return organisations.supprimerLogo(org(jwt));
    }

    @GetMapping("/stats")
    public StatsOrganisation stats(@AuthenticationPrincipal Jwt jwt,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au) {
        return plateforme.statsOrganisation(org(jwt), du, au);
    }

    // ---------------------------------------------------------------- formulaires

    @GetMapping("/formulaires")
    public List<FormulaireDto> formulaires(@AuthenticationPrincipal Jwt jwt) {
        return formulaires.lister(org(jwt));
    }

    @PostMapping("/formulaires")
    @ResponseStatus(HttpStatus.CREATED)
    public FormulaireDto creer(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody FormulaireRequest req) {
        return formulaires.creer(org(jwt), req);
    }

    @GetMapping("/formulaires/{id}")
    public FormulaireDto formulaire(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return formulaires.lire(org(jwt), id);
    }

    @PutMapping("/formulaires/{id}")
    public FormulaireDto modifierFormulaire(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                            @Valid @RequestBody FormulaireRequest req) {
        return formulaires.modifier(org(jwt), id, req);
    }

    @PatchMapping("/formulaires/{id}/statut")
    public FormulaireDto statutFormulaire(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                          @Valid @RequestBody StatutFormulaireRequest req) {
        return formulaires.changerStatut(org(jwt), id, req.statut());
    }

    @PostMapping(value = "/formulaires/{id}/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public FormulaireDto logoFormulaire(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                        @RequestParam("fichier") MultipartFile fichier) {
        return formulaires.changerLogo(org(jwt), id, fichier);
    }

    @PostMapping(value = "/formulaires/{id}/affiche", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public FormulaireDto afficheFormulaire(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                           @RequestParam("fichier") MultipartFile fichier) {
        return formulaires.changerAffiche(org(jwt), id, fichier);
    }

    @DeleteMapping("/formulaires/{id}/logo")
    public FormulaireDto supprimerLogoFormulaire(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return formulaires.supprimerLogo(org(jwt), id);
    }

    @DeleteMapping("/formulaires/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void supprimer(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        formulaires.supprimer(org(jwt), id);
    }

    // ---------------------------------------------------------------- inscriptions

    @GetMapping("/formulaires/{id}/inscriptions")
    public Page<SoumissionDto> inscriptions(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "50") int taille) {
        var p = PageRequest.of(Math.max(page, 0), Math.min(Math.max(taille, 1), 200),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        return soumissions.lister(org(jwt), id, p);
    }

    @GetMapping("/formulaires/{id}/inscriptions.csv")
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        byte[] csv = soumissions.exporterCsv(org(jwt), id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("inscriptions.csv").build().toString())
                .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .body(csv);
    }

    @PatchMapping("/inscriptions/{id}/statut")
    public SoumissionDto statutInscription(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                           @Valid @RequestBody StatutSoumissionRequest req) {
        return soumissions.changerStatut(org(jwt), id, req.statut());
    }

    // ---------------------------------------------------------------- finances

    @GetMapping("/finances")
    public FinancesDto finances(@AuthenticationPrincipal Jwt jwt) {
        return finances.finances(org(jwt));
    }

    @GetMapping("/retraits")
    public List<RetraitDto> retraits(@AuthenticationPrincipal Jwt jwt) {
        return finances.retraits(org(jwt));
    }

    @PostMapping("/retraits")
    @ResponseStatus(HttpStatus.CREATED)
    public RetraitDto demanderRetrait(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RetraitRequest req) {
        Session s = Session.de(jwt);
        return finances.demander(s.org(), s.compteId(), req);
    }

    @PatchMapping("/retraits/{id}/annulation")
    public RetraitDto annulerRetrait(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return finances.annuler(org(jwt), id);
    }

    private static UUID org(Jwt jwt) {
        return Session.de(jwt).org();
    }
}
