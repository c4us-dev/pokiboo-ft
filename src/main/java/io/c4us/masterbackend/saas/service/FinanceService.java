package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.exception.ResourceNotFoundException;
import io.c4us.masterbackend.saas.domain.Compte;
import io.c4us.masterbackend.saas.domain.Organisation;
import io.c4us.masterbackend.saas.domain.ParametresPlateforme;
import io.c4us.masterbackend.saas.domain.Retrait;
import io.c4us.masterbackend.saas.domain.Soumission;
import io.c4us.masterbackend.saas.domain.StatutOrganisation;
import io.c4us.masterbackend.saas.domain.StatutRetrait;
import io.c4us.masterbackend.saas.domain.StatutSoumission;
import io.c4us.masterbackend.saas.dto.FinanceDtos.FinancesDto;
import io.c4us.masterbackend.saas.dto.FinanceDtos.RetraitDto;
import io.c4us.masterbackend.saas.dto.FinanceDtos.RetraitRequest;
import io.c4us.masterbackend.saas.dto.FinanceDtos.TraitementRetraitRequest;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.SoumissionDto;
import io.c4us.masterbackend.saas.repo.CompteRepo;
import io.c4us.masterbackend.saas.repo.OrganisationRepo;
import io.c4us.masterbackend.saas.repo.ParametresRepo;
import io.c4us.masterbackend.saas.repo.RetraitRepo;
import io.c4us.masterbackend.saas.repo.SoumissionRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Solde des organisations et reversements.
 * Seules les inscriptions payées (payeLe renseigné) alimentent le solde, commission déduite.
 * Une demande de retrait bloque immédiatement la somme ; un refus ou une annulation la rend au solde.
 */
@Service
public class FinanceService {

    private final SoumissionRepo soumissions;
    private final RetraitRepo retraits;
    private final OrganisationRepo organisations;
    private final CompteRepo comptes;
    private final ParametresRepo parametres;
    private final SaasMapper mapper;

    public FinanceService(SoumissionRepo soumissions, RetraitRepo retraits, OrganisationRepo organisations,
                          CompteRepo comptes, ParametresRepo parametres, SaasMapper mapper) {
        this.soumissions = soumissions;
        this.retraits = retraits;
        this.organisations = organisations;
        this.comptes = comptes;
        this.parametres = parametres;
        this.mapper = mapper;
    }

    // ------------------------------------------------------------------ solde

    @Transactional(readOnly = true)
    public FinancesDto finances(UUID orgId) {
        Totaux t = soumissions.totauxParFormulaire(orgId).stream().map(Totaux::de).reduce(Totaux.VIDE, Totaux::plus);
        BigDecimal net = t.montantPaye().subtract(t.commissionPayee());
        BigDecimal retire = retraits.somme(orgId, Set.of(StatutRetrait.PAYE));
        BigDecimal enCours = retraits.somme(orgId, Set.of(StatutRetrait.DEMANDE));
        return new FinancesDto(devise(), t.inscriptions(), t.montant(), t.commission(),
                t.payees(), t.montantPaye(), t.commissionPayee(), net,
                retire, enCours, net.subtract(retire).subtract(enCours));
    }

    // ------------------------------------------------------------------ espace organisation

    @Transactional(readOnly = true)
    public List<RetraitDto> retraits(UUID orgId) {
        return retraits.findByOrganisationIdOrderByCreatedAtDesc(orgId).stream().map(this::dto).toList();
    }

    @Transactional
    public RetraitDto demander(UUID orgId, UUID compteId, RetraitRequest req) {
        // Verrou : deux demandes simultanées ne peuvent pas retirer le même solde
        Organisation org = organisations.lockById(orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Organisation introuvable."));
        if (org.getStatut() != StatutOrganisation.ACTIVE) {
            throw new IllegalStateException("Organisation suspendue : retrait impossible. Contactez le support.");
        }
        BigDecimal disponible = finances(orgId).disponible();
        if (req.montant().compareTo(disponible) > 0) {
            throw new IllegalArgumentException("Montant supérieur au solde disponible (" + disponible.toPlainString() + ").");
        }
        Compte c = comptes.findById(compteId).orElseThrow(() -> new ResourceNotFoundException("Compte introuvable."));

        Retrait r = new Retrait();
        r.setOrganisation(org);
        r.setMontant(req.montant());
        r.setDevise(devise());
        r.setMoyen(req.moyen());
        r.setNumero(req.numero().trim());
        r.setTitulaire(req.titulaire().trim());
        r.setDemandePar(c.getNom() + " <" + c.getEmail() + ">");
        retraits.save(r);
        return dto(r);
    }

    @Transactional
    public RetraitDto annuler(UUID orgId, UUID id) {
        Retrait r = retraits.findByIdAndOrganisationId(id, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Demande introuvable."));
        if (r.getStatut() != StatutRetrait.DEMANDE) throw new IllegalStateException("Cette demande a déjà été traitée.");
        r.setStatut(StatutRetrait.ANNULE);
        r.setTraiteLe(Instant.now());
        return dto(r);
    }

    // ------------------------------------------------------------------ plateforme

    @Transactional(readOnly = true)
    public List<RetraitDto> tous(StatutRetrait statut) {
        var liste = statut != null ? retraits.findByStatutOrderByCreatedAtAsc(statut) : retraits.findTop200ByOrderByCreatedAtDesc();
        return liste.stream().map(this::dto).toList();
    }

    @Transactional(readOnly = true)
    public long enAttente() {
        return retraits.countByStatut(StatutRetrait.DEMANDE);
    }

    @Transactional
    public RetraitDto traiter(UUID id, TraitementRetraitRequest req) {
        Retrait r = retraits.findById(id).orElseThrow(() -> new ResourceNotFoundException("Demande introuvable."));
        if (r.getStatut() != StatutRetrait.DEMANDE) throw new IllegalStateException("Cette demande a déjà été traitée.");
        switch (req.statut()) {
            case PAYE -> r.setReference(vide(req.reference()));
            case REFUSE -> {
                if (vide(req.motif()) == null) throw new IllegalArgumentException("Indiquez le motif du refus.");
                r.setMotif(req.motif().trim());
            }
            default -> throw new IllegalArgumentException("Statut attendu : PAYE ou REFUSE.");
        }
        r.setStatut(req.statut());
        r.setTraiteLe(Instant.now());
        return dto(r);
    }

    /** Marque une inscription payée ou non payée (en attendant le paiement en ligne). */
    @Transactional
    public SoumissionDto marquerPaiement(UUID soumissionId, boolean payee, String reference) {
        Soumission s = soumissions.findById(soumissionId)
                .orElseThrow(() -> new ResourceNotFoundException("Inscription introuvable."));
        if (payee) {
            if (s.getStatut() == StatutSoumission.ANNULEE) throw new IllegalStateException("Inscription annulée.");
            if (s.getMontant().signum() <= 0) throw new IllegalStateException("Inscription gratuite : rien à encaisser.");
            s.setPayeLe(Instant.now());
            s.setReferencePaiement(vide(reference));
        } else {
            BigDecimal net = s.getPayeLe() == null ? BigDecimal.ZERO : s.getMontant().subtract(s.getCommission());
            if (net.compareTo(finances(s.getOrganisation().getId()).disponible()) > 0) {
                throw new IllegalStateException("Impossible : cette somme a déjà été reversée ou demandée en retrait.");
            }
            s.setPayeLe(null);
            s.setReferencePaiement(null);
        }
        return mapper.soumission(s);
    }

    // ------------------------------------------------------------------ outils

    private String devise() {
        return parametres.findById(ParametresPlateforme.ID).map(ParametresPlateforme::getDevise).orElse("XOF");
    }

    private RetraitDto dto(Retrait r) {
        Organisation o = r.getOrganisation();
        return new RetraitDto(r.getId(), o.getId(), o.getNom(), r.getMontant(), r.getDevise(), r.getMoyen(),
                r.getNumero(), r.getTitulaire(), r.getStatut(), r.getDemandePar(), r.getReference(), r.getMotif(),
                r.getCreatedAt(), r.getTraiteLe());
    }

    private static String vide(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
