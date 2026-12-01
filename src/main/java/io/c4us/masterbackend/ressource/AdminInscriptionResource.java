package io.c4us.masterbackend.ressource;

import io.c4us.masterbackend.DTOs.EmailGroupeRequest;
import io.c4us.masterbackend.DTOs.EmailGroupeResponse;
import io.c4us.masterbackend.DTOs.InscriptionAdminDto;
import io.c4us.masterbackend.DTOs.SuppressionRequest;
import io.c4us.masterbackend.DTOs.SuppressionResponse;
import io.c4us.masterbackend.domain.Formation;
import io.c4us.masterbackend.repo.InscriptionRepository;
import io.c4us.masterbackend.service.AdminTokenVerifier;
import io.c4us.masterbackend.service.InscriptionAdminService;
import io.c4us.masterbackend.service.InscriptionMailService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
public class AdminInscriptionResource {

    private static final Logger log = LoggerFactory.getLogger(AdminInscriptionResource.class);

    private final InscriptionRepository repo;
    private final InscriptionMailService mailService;
    private final InscriptionAdminService adminService;
    private final AdminTokenVerifier auth;

    public AdminInscriptionResource(InscriptionRepository repo,
                                    InscriptionMailService mailService,
                                    InscriptionAdminService adminService,
                                    AdminTokenVerifier auth) {
        this.repo = repo;
        this.mailService = mailService;
        this.adminService = adminService;
        this.auth = auth;
    }

    @GetMapping("/inscriptions")
    public List<InscriptionAdminDto> lister(
            @RequestHeader(value = "X-Admin-Token", required = false) String token) {
        auth.verifier(token);
        return repo.findAllWithFormations().stream()
                .map(i -> new InscriptionAdminDto(i.getId(), i.getNom(), i.getPrenom(),
                        i.getEmail(), i.getTelephone(), i.getOrganisation(), i.getFonction(),
                        i.getProfil(), i.getStatut(), i.getCreatedAt(),
                        i.getFormations().stream().map(Formation::getTitre).sorted().toList()))
                .toList();
    }

    @PostMapping("/emails")
    public EmailGroupeResponse envoyerEmail(
            @RequestHeader(value = "X-Admin-Token", required = false) String token,
            @Valid @RequestBody EmailGroupeRequest req) {
        auth.verifier(token);

        List<InscriptionMailService.Destinataire> destinataires = repo.findAllById(req.ids())
                .stream()
                .map(i -> new InscriptionMailService.Destinataire(
                        i.getEmail(), i.getPrenom(), i.getNom()))
                .toList();

        if (destinataires.isEmpty()) {
            throw new IllegalArgumentException("Aucun destinataire valide.");
        }

        mailService.envoyerGroupe(destinataires, req.sujet(), req.message());
        return new EmailGroupeResponse(destinataires.size(),
                "Envoi en cours à " + destinataires.size() + " destinataire(s).");
    }

    @PostMapping("/inscriptions/suppression")
    public SuppressionResponse supprimer(
            @RequestHeader(value = "X-Admin-Token", required = false) String token,
            @Valid @RequestBody SuppressionRequest req) {
        auth.verifier(token);
        int n = adminService.supprimer(req.ids());
        log.info("Suppression admin : {} inscription(s) supprimée(s)", n);
        return new SuppressionResponse(n);
    }
}