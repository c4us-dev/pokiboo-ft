package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.exception.ConflictException;
import io.c4us.masterbackend.exception.ResourceNotFoundException;
import io.c4us.masterbackend.saas.domain.Formulaire;
import io.c4us.masterbackend.saas.domain.Organisation;
import io.c4us.masterbackend.saas.domain.StatutFormulaire;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.FormulaireDto;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.FormulaireRequest;
import io.c4us.masterbackend.saas.repo.FormulaireRepo;
import io.c4us.masterbackend.saas.repo.ParametresRepo;
import io.c4us.masterbackend.saas.repo.SoumissionRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Gestion des formulaires d'une organisation. Toutes les opérations sont limitées à orgId. */
@Service
public class FormulaireService {

    private final FormulaireRepo repo;
    private final SoumissionRepo soumissions;
    private final OrganisationService organisations;
    private final ParametresRepo parametres;
    private final SchemaValidator validator;
    private final SaasMapper mapper;
    private final LogoStorage logos;
    private final BrochureValidator brochure;

    public FormulaireService(FormulaireRepo repo, SoumissionRepo soumissions, OrganisationService organisations,
                             ParametresRepo parametres, SchemaValidator validator, SaasMapper mapper,
                             LogoStorage logos, BrochureValidator brochure) {
        this.repo = repo;
        this.soumissions = soumissions;
        this.organisations = organisations;
        this.parametres = parametres;
        this.validator = validator;
        this.mapper = mapper;
        this.logos = logos;
        this.brochure = brochure;
    }

    /** Totaux par formulaire d'une organisation (formulaires sans inscription absents). */
    java.util.Map<UUID, Totaux> totauxParFormulaire(UUID orgId) {
        var m = new java.util.HashMap<UUID, Totaux>();
        soumissions.totauxParFormulaire(orgId).forEach(t -> m.put(t.getFormulaireId(), Totaux.de(t)));
        return m;
    }

    private Totaux totaux(UUID formulaireId) {
        return soumissions.totauxFormulaire(formulaireId).map(Totaux::de).orElse(Totaux.VIDE);
    }

    Formulaire charger(UUID orgId, UUID id) {
        return repo.findByIdAndOrganisationId(id, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Formulaire introuvable."));
    }

    @Transactional(readOnly = true)
    public List<FormulaireDto> lister(UUID orgId) {
        var totaux = totauxParFormulaire(orgId);
        return repo.findByOrganisationIdOrderByCreatedAtDesc(orgId).stream()
                .map(f -> mapper.formulaire(f, totaux.getOrDefault(f.getId(), Totaux.VIDE)))
                .toList();
    }

    @Transactional(readOnly = true)
    public FormulaireDto lire(UUID orgId, UUID id) {
        Formulaire f = charger(orgId, id);
        return mapper.formulaire(f, totaux(id));
    }

    @Transactional
    public FormulaireDto creer(UUID orgId, FormulaireRequest req) {
        Organisation org = organisations.charger(orgId);
        Formulaire f = new Formulaire();
        f.setOrganisation(org);
        String slug = req.slug() != null && !req.slug().isBlank() ? req.slug() : null;
        if (slug != null && repo.existsByOrganisationIdAndSlug(orgId, slug)) {
            throw new ConflictException("Un formulaire utilise déjà cet identifiant.");
        }
        f.setSlug(slug != null ? slug : slugLibre(orgId, Slugs.depuis(req.titre())));
        appliquer(f, req);
        repo.save(f);
        return mapper.formulaire(f, Totaux.VIDE);
    }

    @Transactional
    public FormulaireDto modifier(UUID orgId, UUID id, FormulaireRequest req) {
        Formulaire f = charger(orgId, id);
        if (req.slug() != null && !req.slug().isBlank() && !req.slug().equals(f.getSlug())) {
            if (repo.existsByOrganisationIdAndSlug(orgId, req.slug())) {
                throw new ConflictException("Un formulaire utilise déjà cet identifiant.");
            }
            f.setSlug(req.slug());
        }
        appliquer(f, req);
        return mapper.formulaire(f, totaux(id));
    }

    @Transactional
    public FormulaireDto changerStatut(UUID orgId, UUID id, StatutFormulaire statut) {
        Formulaire f = charger(orgId, id);
        f.setStatut(statut);
        return mapper.formulaire(f, totaux(id));
    }

    /** Suppression possible uniquement sans inscription ; sinon il faut fermer le formulaire. */
    @Transactional
    public void supprimer(UUID orgId, UUID id) {
        Formulaire f = charger(orgId, id);
        if (soumissions.countByFormulaireId(id) > 0) {
            throw new ConflictException("Ce formulaire a déjà reçu des inscriptions : fermez-le plutôt que de le supprimer.");
        }
        String logo = f.getLogoFichier(), affiche = f.getAfficheFichier();
        repo.delete(f);
        apresCommit(() -> { logos.supprimer(logo); logos.supprimer(affiche); });
    }

    @Transactional
    public FormulaireDto changerLogo(UUID orgId, UUID id, MultipartFile fichier) {
        Formulaire f = charger(orgId, id);
        String ancien = f.getLogoFichier();
        f.setLogoFichier(logos.enregistrer(fichier));
        apresCommit(() -> logos.supprimer(ancien));
        return mapper.formulaire(f, totaux(id));
    }

    @Transactional
    public FormulaireDto supprimerLogo(UUID orgId, UUID id) {
        Formulaire f = charger(orgId, id);
        String ancien = f.getLogoFichier();
        f.setLogoFichier(null);
        apresCommit(() -> logos.supprimer(ancien));
        return mapper.formulaire(f, totaux(id));
    }

    /** Visuel des réseaux sociaux généré par l'éditeur (remplace le précédent). */
    @Transactional
    public FormulaireDto changerAffiche(UUID orgId, UUID id, MultipartFile fichier) {
        Formulaire f = charger(orgId, id);
        String ancien = f.getAfficheFichier();
        f.setAfficheFichier(logos.enregistrer(fichier));
        apresCommit(() -> logos.supprimer(ancien));
        return mapper.formulaire(f, totaux(id));
    }

    private static void apresCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { action.run(); }
        });
    }

    private void appliquer(Formulaire f, FormulaireRequest req) {
        if (req.ouverture() != null && req.fermeture() != null && !req.fermeture().isAfter(req.ouverture())) {
            throw new IllegalArgumentException("La date de fermeture doit être postérieure à l'ouverture.");
        }
        f.setTitre(req.titre().trim());
        f.setDescription(req.description());
        f.setChamps(validator.validerDefinition(req.champs()));
        boolean payant = req.prix() != null && req.prix().signum() > 0;
        f.setPrix(payant ? req.prix() : BigDecimal.ZERO);
        f.setDevise(req.devise() != null && !req.devise().isBlank()
                ? req.devise().trim().toUpperCase()
                : parametres.findById(1L).map(p -> p.getDevise()).orElse("XOF"));
        f.setCapacite(req.capacite());
        f.setOuverture(req.ouverture());
        f.setFermeture(req.fermeture());
        f.setEmailUnique(req.emailUnique() == null || req.emailUnique());
        f.setMessageConfirmation(req.messageConfirmation());
        f.setDetails(brochure.details(req.details()));
    }

    private String slugLibre(UUID orgId, String base) {
        String slug = base;
        while (repo.existsByOrganisationIdAndSlug(orgId, slug)) {
            slug = base + "-" + ThreadLocalRandom.current().nextInt(100, 10000);
        }
        return slug;
    }
}
