package io.c4us.masterbackend.saas.web;

import io.c4us.masterbackend.saas.domain.StatutRetrait;
import io.c4us.masterbackend.saas.dto.FinanceDtos.OrganisationDetail;
import io.c4us.masterbackend.saas.dto.FinanceDtos.OrganisationResume;
import io.c4us.masterbackend.saas.dto.FinanceDtos.PaiementRequest;
import io.c4us.masterbackend.saas.dto.FinanceDtos.RetraitDto;
import io.c4us.masterbackend.saas.dto.FinanceDtos.TraitementRetraitRequest;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.FormulaireDto;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.SoumissionDto;
import io.c4us.masterbackend.saas.dto.OrgDtos.CommissionRequest;
import io.c4us.masterbackend.saas.dto.OrgDtos.OrganisationDto;
import io.c4us.masterbackend.saas.dto.OrgDtos.StatutRequest;
import io.c4us.masterbackend.saas.dto.StatsDtos.ParametresDto;
import io.c4us.masterbackend.saas.dto.StatsDtos.StatsPlateforme;
import io.c4us.masterbackend.saas.service.FinanceService;
import io.c4us.masterbackend.saas.service.FormulaireService;
import io.c4us.masterbackend.saas.service.PlateformeService;
import io.c4us.masterbackend.saas.service.SoumissionService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Espace d'administration générale (rôle SUPER_ADMIN). */
@RestController
@RequestMapping("/api/saas/plateforme")
public class PlateformeController {

    private final PlateformeService service;
    private final FinanceService finances;
    private final FormulaireService formulaires;
    private final SoumissionService soumissions;

    public PlateformeController(PlateformeService service, FinanceService finances,
                                FormulaireService formulaires, SoumissionService soumissions) {
        this.service = service;
        this.finances = finances;
        this.formulaires = formulaires;
        this.soumissions = soumissions;
    }

    @GetMapping("/stats")
    public StatsPlateforme stats(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au) {
        return service.stats(du, au);
    }

    @GetMapping("/parametres")
    public ParametresDto parametres() {
        return service.lireParametres();
    }

    @PutMapping("/parametres")
    public ParametresDto modifierParametres(@Valid @RequestBody ParametresDto req) {
        return service.modifierParametres(req);
    }

    @GetMapping("/organisations")
    public List<OrganisationResume> organisations() {
        return service.organisations();
    }

    @GetMapping("/organisations/{id}")
    public OrganisationDetail organisation(@PathVariable UUID id) {
        return service.detail(id);
    }

    @GetMapping("/organisations/{id}/formulaires/{formulaireId}")
    public FormulaireDto formulaire(@PathVariable UUID id, @PathVariable UUID formulaireId) {
        return formulaires.lire(id, formulaireId);
    }

    @GetMapping("/organisations/{id}/formulaires/{formulaireId}/inscriptions")
    public Page<SoumissionDto> inscriptions(@PathVariable UUID id, @PathVariable UUID formulaireId,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "50") int taille) {
        var p = PageRequest.of(Math.max(page, 0), Math.min(Math.max(taille, 1), 200),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        return soumissions.lister(id, formulaireId, p);
    }

    /** Enregistrement manuel d'un paiement, en attendant le paiement en ligne. */
    @PatchMapping("/inscriptions/{id}/paiement")
    public SoumissionDto paiement(@PathVariable UUID id, @Valid @RequestBody PaiementRequest req) {
        return finances.marquerPaiement(id, req.payee(), req.reference());
    }

    @GetMapping("/retraits")
    public List<RetraitDto> retraits(@RequestParam(required = false) StatutRetrait statut) {
        return finances.tous(statut);
    }

    @PatchMapping("/retraits/{id}")
    public RetraitDto traiterRetrait(@PathVariable UUID id, @Valid @RequestBody TraitementRetraitRequest req) {
        return finances.traiter(id, req);
    }

    @PatchMapping("/organisations/{id}/statut")
    public OrganisationDto statut(@PathVariable UUID id, @RequestBody StatutRequest req) {
        return service.changerStatut(id, req.statut());
    }

    @PutMapping("/organisations/{id}/commission")
    public OrganisationDto commission(@PathVariable UUID id, @Valid @RequestBody CommissionRequest req) {
        return service.changerCommission(id, req);
    }
}
