package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.exception.ResourceNotFoundException;
import io.c4us.masterbackend.saas.domain.Organisation;
import io.c4us.masterbackend.saas.domain.ParametresPlateforme;
import io.c4us.masterbackend.saas.domain.StatutOrganisation;
import io.c4us.masterbackend.saas.dto.FinanceDtos.CompteDto;
import io.c4us.masterbackend.saas.dto.FinanceDtos.FinancesDto;
import io.c4us.masterbackend.saas.dto.FinanceDtos.OrganisationDetail;
import io.c4us.masterbackend.saas.dto.FinanceDtos.OrganisationResume;
import io.c4us.masterbackend.saas.dto.OrgDtos.CommissionRequest;
import io.c4us.masterbackend.saas.dto.OrgDtos.OrganisationDto;
import io.c4us.masterbackend.saas.dto.StatsDtos.LigneFormulaire;
import io.c4us.masterbackend.saas.dto.StatsDtos.LigneOrganisation;
import io.c4us.masterbackend.saas.dto.StatsDtos.ParametresDto;
import io.c4us.masterbackend.saas.dto.StatsDtos.StatsOrganisation;
import io.c4us.masterbackend.saas.dto.StatsDtos.StatsPlateforme;
import io.c4us.masterbackend.saas.repo.CompteRepo;
import io.c4us.masterbackend.saas.repo.FormulaireRepo;
import io.c4us.masterbackend.saas.repo.OrganisationRepo;
import io.c4us.masterbackend.saas.repo.ParametresRepo;
import io.c4us.masterbackend.saas.repo.SoumissionRepo;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/** Espace super-admin : paramètres de commission, organisations, statistiques. */
@Service
public class PlateformeService {

    private final ParametresRepo parametresRepo;
    private final OrganisationRepo orgRepo;
    private final FormulaireRepo formulaireRepo;
    private final SoumissionRepo soumissionRepo;
    private final SaasMapper mapper;
    private final CompteRepo compteRepo;
    private final FormulaireService formulaires;
    private final FinanceService finances;

    public PlateformeService(ParametresRepo parametresRepo, OrganisationRepo orgRepo, FormulaireRepo formulaireRepo,
                             SoumissionRepo soumissionRepo, SaasMapper mapper, CompteRepo compteRepo,
                             FormulaireService formulaires,
                             FinanceService finances) {
        this.parametresRepo = parametresRepo;
        this.orgRepo = orgRepo;
        this.formulaireRepo = formulaireRepo;
        this.soumissionRepo = soumissionRepo;
        this.mapper = mapper;
        this.compteRepo = compteRepo;
        this.formulaires = formulaires;
        this.finances = finances;
    }

    @Transactional
    public ParametresPlateforme parametres() {
        return parametresRepo.findById(ParametresPlateforme.ID)
                .orElseGet(() -> parametresRepo.save(new ParametresPlateforme()));
    }

    @Transactional
    public ParametresDto lireParametres() {
        ParametresPlateforme p = parametres();
        return new ParametresDto(p.getCommissionFixe(), p.getCommissionPourcentage(), p.getDevise());
    }

    @Transactional
    public ParametresDto modifierParametres(ParametresDto req) {
        ParametresPlateforme p = parametres();
        p.setCommissionFixe(req.commissionFixe());
        p.setCommissionPourcentage(req.commissionPourcentage());
        p.setDevise(req.devise().trim().toUpperCase());
        return lireParametres();
    }

    /** Liste des organisations avec leurs chiffres clés (une requête par organisation : suffisant à ce stade). */
    @Transactional(readOnly = true)
    public List<OrganisationResume> organisations() {
        return orgRepo.findAll(Sort.by(Sort.Direction.DESC, "createdAt")).stream().map(o -> {
            FinancesDto f = finances.finances(o.getId());
            return new OrganisationResume(mapper.organisation(o), formulaireRepo.countByOrganisationId(o.getId()),
                    f.inscriptions(), f.montantInscriptions(), f.disponible(), f.enCours());
        }).toList();
    }

    @Transactional(readOnly = true)
    public OrganisationDetail detail(UUID id) {
        Organisation o = org(id);
        List<CompteDto> comptes = compteRepo.findByOrganisationIdOrderByCreatedAt(id).stream()
                .map(c -> new CompteDto(c.getId(), c.getNom(), c.getEmail(), c.isActif(), c.getCreatedAt()))
                .toList();
        return new OrganisationDetail(mapper.organisation(o), comptes, formulaires.lister(id),
                finances.finances(id), finances.retraits(id));
    }

    @Transactional
    public OrganisationDto changerStatut(UUID id, StatutOrganisation statut) {
        if (statut == null) throw new IllegalArgumentException("Statut requis.");
        Organisation o = org(id);
        o.setStatut(statut);
        return mapper.organisation(o);
    }

    /** S'applique aux inscriptions futures ; les commissions passées restent figées. */
    @Transactional
    public OrganisationDto changerCommission(UUID id, CommissionRequest req) {
        Organisation o = org(id);
        o.setCommissionFixe(req.commissionFixe());
        o.setCommissionPourcentage(req.commissionPourcentage());
        return mapper.organisation(o);
    }

    @Transactional(readOnly = true)
    public StatsPlateforme stats(LocalDate du, LocalDate au) {
        Periode p = Periode.de(du, au);
        List<LigneOrganisation> lignes = soumissionRepo.statsParOrganisation(p.debut(), p.fin()).stream()
                .map(l -> new LigneOrganisation(l.getOrganisationId(), l.getNom(), l.getSlug(), l.getInscriptions(),
                        l.getMontant(), l.getCommission()))
                .toList();
        return new StatsPlateforme(p.du(), p.au(), orgRepo.count(),
                lignes.stream().mapToLong(LigneOrganisation::inscriptions).sum(),
                lignes.stream().map(LigneOrganisation::montant).reduce(BigDecimal.ZERO, BigDecimal::add),
                lignes.stream().map(LigneOrganisation::commission).reduce(BigDecimal.ZERO, BigDecimal::add),
                parametresRepo.findById(ParametresPlateforme.ID).map(ParametresPlateforme::getDevise).orElse("XOF"),
                lignes);
    }

    @Transactional(readOnly = true)
    public StatsOrganisation statsOrganisation(UUID orgId, LocalDate du, LocalDate au) {
        Periode p = Periode.de(du, au);
        List<LigneFormulaire> lignes = soumissionRepo.statsParFormulaire(orgId, p.debut(), p.fin()).stream()
                .map(l -> new LigneFormulaire(l.getFormulaireId(), l.getTitre(), l.getInscriptions(),
                        l.getMontant(), l.getCommission()))
                .toList();
        return new StatsOrganisation(p.du(), p.au(), formulaireRepo.countByOrganisationId(orgId),
                lignes.stream().mapToLong(LigneFormulaire::inscriptions).sum(),
                lignes.stream().map(LigneFormulaire::montant).reduce(BigDecimal.ZERO, BigDecimal::add),
                lignes.stream().map(LigneFormulaire::commission).reduce(BigDecimal.ZERO, BigDecimal::add),
                lignes);
    }

    private Organisation org(UUID id) {
        return orgRepo.findById(id).orElseThrow(() -> new ResourceNotFoundException("Organisation introuvable."));
    }

    /** Période [du, au] inclusive, en UTC ; par défaut le mois en cours. */
    record Periode(LocalDate du, LocalDate au, Instant debut, Instant fin) {
        static Periode de(LocalDate du, LocalDate au) {
            LocalDate aujourdHui = LocalDate.now(ZoneOffset.UTC);
            LocalDate d = du != null ? du : aujourdHui.withDayOfMonth(1);
            LocalDate a = au != null ? au : aujourdHui;
            if (a.isBefore(d)) throw new IllegalArgumentException("La date de fin précède la date de début.");
            return new Periode(d, a, d.atStartOfDay().toInstant(ZoneOffset.UTC),
                    a.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));
        }
    }
}
