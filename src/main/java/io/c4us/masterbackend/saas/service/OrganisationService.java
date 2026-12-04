package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.exception.ResourceNotFoundException;
import io.c4us.masterbackend.saas.domain.Organisation;
import io.c4us.masterbackend.saas.dto.OrgDtos.ModifierOrganisationRequest;
import io.c4us.masterbackend.saas.dto.OrgDtos.OrganisationDto;
import io.c4us.masterbackend.saas.repo.OrganisationRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@Service
public class OrganisationService {

    private final OrganisationRepo repo;
    private final LogoStorage logos;
    private final SaasMapper mapper;
    private final BrochureValidator brochure;

    public OrganisationService(OrganisationRepo repo, LogoStorage logos, SaasMapper mapper, BrochureValidator brochure) {
        this.repo = repo;
        this.logos = logos;
        this.mapper = mapper;
        this.brochure = brochure;
    }

    Organisation charger(UUID id) {
        return repo.findById(id).orElseThrow(() -> new ResourceNotFoundException("Organisation introuvable."));
    }

    @Transactional(readOnly = true)
    public OrganisationDto lire(UUID id) {
        return mapper.organisation(charger(id));
    }

    @Transactional
    public OrganisationDto modifier(UUID id, ModifierOrganisationRequest req) {
        Organisation o = charger(id);
        o.setNom(req.nom().trim());
        if (req.couleur() != null) o.setCouleur(req.couleur().toLowerCase());
        o.setEmailContact(req.emailContact() == null || req.emailContact().isBlank()
                ? null : req.emailContact().trim().toLowerCase());
        o.setReseaux(brochure.reseaux(req.reseaux()));
        return mapper.organisation(o);
    }

    @Transactional
    public OrganisationDto changerLogo(UUID id, MultipartFile fichier) {
        Organisation o = charger(id);
        String ancien = o.getLogoFichier();
        o.setLogoFichier(logos.enregistrer(fichier));
        apresCommit(() -> logos.supprimer(ancien));
        return mapper.organisation(o);
    }

    @Transactional
    public OrganisationDto supprimerLogo(UUID id) {
        Organisation o = charger(id);
        String ancien = o.getLogoFichier();
        o.setLogoFichier(null);
        apresCommit(() -> logos.supprimer(ancien));
        return mapper.organisation(o);
    }

    private static void apresCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { action.run(); }
        });
    }
}
