package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.exception.ConflictException;
import io.c4us.masterbackend.exception.ResourceNotFoundException;
import io.c4us.masterbackend.saas.domain.ChampFormulaire;
import io.c4us.masterbackend.saas.domain.Formulaire;
import io.c4us.masterbackend.saas.domain.Organisation;
import io.c4us.masterbackend.saas.domain.ParametresPlateforme;
import io.c4us.masterbackend.saas.domain.Soumission;
import io.c4us.masterbackend.saas.domain.StatutFormulaire;
import io.c4us.masterbackend.saas.domain.StatutOrganisation;
import io.c4us.masterbackend.saas.domain.StatutSoumission;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.FormulairePublicDto;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.SoumissionDto;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.SoumissionPubliqueResponse;
import io.c4us.masterbackend.saas.repo.FormulaireRepo;
import io.c4us.masterbackend.saas.repo.SoumissionRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class SoumissionService {

    private static final String MESSAGE_DEFAUT = "Votre inscription a bien été enregistrée.";

    private final FormulaireRepo formulaires;
    private final SoumissionRepo repo;
    private final FormulaireService formulaireService;
    private final PlateformeService plateforme;
    private final SchemaValidator validator;
    private final CommissionCalculator commission;
    private final SaasMailService mail;
    private final SaasUrls urls;
    private final SaasMapper mapper;

    public SoumissionService(FormulaireRepo formulaires, SoumissionRepo repo, FormulaireService formulaireService,
                             PlateformeService plateforme, SchemaValidator validator, CommissionCalculator commission,
                             SaasMailService mail, SaasUrls urls, SaasMapper mapper) {
        this.formulaires = formulaires;
        this.repo = repo;
        this.formulaireService = formulaireService;
        this.plateforme = plateforme;
        this.validator = validator;
        this.commission = commission;
        this.mail = mail;
        this.urls = urls;
        this.mapper = mapper;
    }

    // ------------------------------------------------------------------ public

    @Transactional(readOnly = true)
    public FormulairePublicDto lirePublic(String orgSlug, String slug) {
        Formulaire f = chargerPublic(orgSlug, slug);
        Organisation o = f.getOrganisation();
        String motif = motifFermeture(f, Instant.now());
        return new FormulairePublicDto(f.getTitre(), f.getDescription(), f.getChamps(), f.getPrix(), f.getDevise(),
                motif == null, motif, o.getNom(), urls.logoAffiche(f), o.getCouleur(),
                f.getDetails(), o.getReseaux(), f.getCapacite(), f.getFermeture(), urls.partage(f));
    }

    @Transactional
    public SoumissionPubliqueResponse soumettre(String orgSlug, String slug, Map<String, Object> donnees) {
        Formulaire f = chargerPublic(orgSlug, slug);
        // Verrou sur le formulaire : capacité et doublons vérifiés sans course entre deux inscriptions
        formulaires.lockById(f.getId());

        String motif = motifFermeture(f, Instant.now());
        if (motif != null) throw new IllegalStateException(motif);

        Map<String, Object> valeurs = validator.validerReponses(f.getChamps(), donnees);
        String email = validator.extraireEmail(f.getChamps(), valeurs);
        if (f.isEmailUnique() && email != null
                && repo.existsByFormulaireIdAndEmailIgnoreCaseAndStatutNot(f.getId(), email, StatutSoumission.ANNULEE)) {
            throw new ConflictException("Cette adresse email est déjà inscrite.");
        }

        Organisation org = f.getOrganisation();
        ParametresPlateforme params = plateforme.parametres();
        BigDecimal prix = f.getPrix() == null ? BigDecimal.ZERO : f.getPrix();

        Soumission s = new Soumission();
        s.setFormulaire(f);
        s.setOrganisation(org);
        s.setDonnees(valeurs);
        s.setEmail(email);
        s.setMontant(prix);
        s.setCommission(commission.calculer(prix, org, params));
        s.setDevise(f.getDevise());
        repo.save(s);

        String message = f.getMessageConfirmation() != null ? f.getMessageConfirmation() : MESSAGE_DEFAUT;
        if (email != null) {
            var marque = new SaasMailService.Marque(org.getNom(), urls.logoAffiche(f), org.getCouleur(), org.getEmailContact());
            var recap = recapitulatif(f.getChamps(), valeurs);
            String titre = f.getTitre();
            apresCommit(() -> mail.confirmation(email, marque, titre, message, recap));
        }
        return new SoumissionPubliqueResponse(s.getId(), message);
    }

    Formulaire chargerPublic(String orgSlug, String slug) {
        Formulaire f = formulaires.findPublic(orgSlug, slug)
                .orElseThrow(() -> new ResourceNotFoundException("Formulaire introuvable."));
        // Un brouillon ou une organisation suspendue n'est pas visible publiquement
        if (f.getStatut() == StatutFormulaire.BROUILLON
                || f.getOrganisation().getStatut() != StatutOrganisation.ACTIVE) {
            throw new ResourceNotFoundException("Formulaire introuvable.");
        }
        return f;
    }

    /** null si le formulaire accepte les inscriptions, sinon la raison. */
    private String motifFermeture(Formulaire f, Instant maintenant) {
        if (f.getStatut() == StatutFormulaire.FERME) return "Les inscriptions sont closes.";
        if (f.getOuverture() != null && maintenant.isBefore(f.getOuverture())) return "Les inscriptions ne sont pas encore ouvertes.";
        if (f.getFermeture() != null && !maintenant.isBefore(f.getFermeture())) return "Les inscriptions sont closes.";
        if (f.getCapacite() != null
                && repo.countByFormulaireIdAndStatutNot(f.getId(), StatutSoumission.ANNULEE) >= f.getCapacite()) {
            return "Le nombre maximum d'inscriptions est atteint.";
        }
        return null;
    }

    private static List<SaasMailService.Ligne> recapitulatif(List<ChampFormulaire> champs, Map<String, Object> v) {
        List<SaasMailService.Ligne> lignes = new ArrayList<>();
        for (ChampFormulaire c : champs) {
            if (v.containsKey(c.cle())) lignes.add(new SaasMailService.Ligne(c.libelle(), SaasMailService.lisible(v.get(c.cle()))));
        }
        return lignes;
    }

    // ------------------------------------------------------------------ espace organisation

    @Transactional(readOnly = true)
    public Page<SoumissionDto> lister(UUID orgId, UUID formulaireId, Pageable page) {
        formulaireService.charger(orgId, formulaireId);
        return repo.findByFormulaireIdAndOrganisationId(formulaireId, orgId, page).map(mapper::soumission);
    }

    @Transactional
    public SoumissionDto changerStatut(UUID orgId, UUID id, StatutSoumission statut) {
        Soumission s = repo.findByIdAndOrganisationId(id, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Inscription introuvable."));
        if (statut == StatutSoumission.ANNULEE && s.getPayeLe() != null) {
            throw new IllegalStateException("Inscription payée : contactez le support C4US pour un remboursement.");
        }
        s.setStatut(statut);
        return mapper.soumission(s);
    }

    /** Export CSV (séparateur « ; » pour Excel FR, BOM UTF-8). */
    @Transactional(readOnly = true)
    public byte[] exporterCsv(UUID orgId, UUID formulaireId) {
        Formulaire f = formulaireService.charger(orgId, formulaireId);
        List<Soumission> lignes = repo.findByFormulaireIdOrderByCreatedAt(formulaireId);

        // Colonnes : champs actuels, puis clés d'anciens champs encore présentes dans les données
        List<String> cles = new ArrayList<>();
        List<String> entetes = new ArrayList<>();
        f.getChamps().forEach(c -> { cles.add(c.cle()); entetes.add(c.libelle()); });
        Set<String> anciennes = new LinkedHashSet<>();
        lignes.forEach(s -> s.getDonnees().keySet().stream().filter(k -> !cles.contains(k)).forEach(anciennes::add));
        cles.addAll(anciennes);
        entetes.addAll(anciennes);

        StringBuilder sb = new StringBuilder("﻿");
        ligne(sb, concat(List.of("Date", "Statut"), entetes, List.of("Montant", "Devise", "Payée le")));
        for (Soumission s : lignes) {
            List<String> v = new ArrayList<>();
            v.add(s.getCreatedAt().toString());
            v.add(s.getStatut().name());
            for (String k : cles) v.add(s.getDonnees().containsKey(k) ? SaasMailService.lisible(s.getDonnees().get(k)) : "");
            v.add(s.getMontant().toPlainString());
            v.add(s.getDevise() == null ? "" : s.getDevise());
            v.add(s.getPayeLe() == null ? "" : s.getPayeLe().toString());
            ligne(sb, v);
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static List<String> concat(List<String> a, List<String> b, List<String> c) {
        List<String> r = new ArrayList<>(a);
        r.addAll(b);
        r.addAll(c);
        return r;
    }

    private static void ligne(StringBuilder sb, List<String> valeurs) {
        for (int i = 0; i < valeurs.size(); i++) {
            if (i > 0) sb.append(';');
            sb.append(cellule(valeurs.get(i)));
        }
        sb.append("\r\n");
    }

    /** Échappement CSV + neutralisation des formules Excel (=, +, -, @). */
    private static String cellule(String v) {
        if (v == null) return "";
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) v = "'" + v;
        return '"' + v.replace("\"", "\"\"") + '"';
    }

    private static void apresCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { action.run(); }
        });
    }
}
