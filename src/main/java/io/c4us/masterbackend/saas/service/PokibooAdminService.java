package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.SubscriptionPlan;
import io.c4us.masterbackend.domain.TypeStructure;
import io.c4us.masterbackend.domain.UserStructure;
import io.c4us.masterbackend.domain.VilleStructure;
import io.c4us.masterbackend.exception.ConflictException;
import io.c4us.masterbackend.exception.ResourceNotFoundException;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.repo.SubscriptionPlanRepo;
import io.c4us.masterbackend.repo.TypeStructureRepo;
import io.c4us.masterbackend.repo.UserStructureRepo;
import io.c4us.masterbackend.repo.VilleStructureRepo;
import io.c4us.masterbackend.saas.dto.PokibooAdminDtos.*;
import io.c4us.masterbackend.securite.DroitsOffre;
import io.c4us.masterbackend.service.ProfilService;
import io.c4us.masterbackend.service.StructureService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Administration de l'app Pokiboo par le super-admin : types de structure, villes,
 * plans d'abonnement et suspension des structures.
 * Les structures référencent types, villes et plans par leur nom : un renommage est donc répercuté,
 * et une suppression n'est permise que si plus aucune structure ne les utilise.
 */
@Service
public class PokibooAdminService {

    private final TypeStructureRepo types;
    private final VilleStructureRepo villes;
    private final SubscriptionPlanRepo plans;
    private final StructureRepo structures;
    private final UserStructureRepo liens;
    private final StructureService structureService;
    private final ProfilService profilService;

    public PokibooAdminService(TypeStructureRepo types, VilleStructureRepo villes, SubscriptionPlanRepo plans,
                               StructureRepo structures, UserStructureRepo liens, StructureService structureService, ProfilService profilService) {
        this.types = types;
        this.villes = villes;
        this.plans = plans;
        this.structures = structures;
        this.liens = liens;
        this.structureService = structureService;
        this.profilService = profilService;
    }

    // --- Types de structure

    @Transactional(readOnly = true)
    public List<ReferentielDto> listerTypes() {
        return types.findAll().stream()
                .map(t -> new ReferentielDto(t.getId(), t.getNomType(), t.isActive(),
                        structures.compterParType(t.getId(), t.getNomType())))
                .sorted(Comparator.comparing(ReferentielDto::nom, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Transactional
    public ReferentielDto creerType(ReferentielRequest req) {
        String nom = nom(req.nom());
        if (types.existsByNomTypeIgnoreCase(nom)) throw new ConflictException("Ce type existe déjà.");
        TypeStructure t = new TypeStructure();
        t.setNomType(nom);
        t.setActive(req.actif() == null || req.actif());
        t = types.save(t);
        return new ReferentielDto(t.getId(), t.getNomType(), t.isActive(), 0);
    }

    @Transactional
    public ReferentielDto modifierType(String id, ReferentielRequest req) {
        TypeStructure t = types.findById(id).orElseThrow(() -> new ResourceNotFoundException("Type introuvable."));
        String nom = nom(req.nom());
        if (!nom.equalsIgnoreCase(t.getNomType())) {
            if (types.existsByNomTypeIgnoreCase(nom)) throw new ConflictException("Ce type existe déjà.");
            structures.renommerType(t.getNomType(), nom);
        }
        t.setNomType(nom);
        if (req.actif() != null) t.setActive(req.actif());
        types.save(t);
        return new ReferentielDto(t.getId(), t.getNomType(), t.isActive(), structures.compterParType(t.getId(), nom));
    }

    @Transactional
    public void supprimerType(String id) {
        TypeStructure t = types.findById(id).orElseThrow(() -> new ResourceNotFoundException("Type introuvable."));
        long n = structures.compterParType(t.getId(), t.getNomType());
        if (n > 0) throw new ConflictException(n + " structure(s) utilisent ce type : désactivez-le plutôt.");
        types.delete(t);
    }

    // --- Villes

    @Transactional(readOnly = true)
    public List<ReferentielDto> listerVilles() {
        return villes.findAll().stream()
                .map(v -> new ReferentielDto(v.getId(), v.getNomVille(), v.isActive(),
                        structures.compterParVille(v.getId(), v.getNomVille())))
                .sorted(Comparator.comparing(ReferentielDto::nom, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Transactional
    public ReferentielDto creerVille(ReferentielRequest req) {
        String nom = nom(req.nom());
        if (villes.existsByNomVilleIgnoreCase(nom)) throw new ConflictException("Cette ville existe déjà.");
        VilleStructure v = new VilleStructure();
        v.setNomVille(nom);
        v.setActive(req.actif() == null || req.actif());
        v = villes.save(v);
        return new ReferentielDto(v.getId(), v.getNomVille(), v.isActive(), 0);
    }

    @Transactional
    public ReferentielDto modifierVille(String id, ReferentielRequest req) {
        VilleStructure v = villes.findById(id).orElseThrow(() -> new ResourceNotFoundException("Ville introuvable."));
        String nom = nom(req.nom());
        if (!nom.equalsIgnoreCase(v.getNomVille())) {
            if (villes.existsByNomVilleIgnoreCase(nom)) throw new ConflictException("Cette ville existe déjà.");
            structures.renommerVille(v.getNomVille(), nom);
        }
        v.setNomVille(nom);
        if (req.actif() != null) v.setActive(req.actif());
        villes.save(v);
        return new ReferentielDto(v.getId(), v.getNomVille(), v.isActive(), structures.compterParVille(v.getId(), nom));
    }

    @Transactional
    public void supprimerVille(String id) {
        VilleStructure v = villes.findById(id).orElseThrow(() -> new ResourceNotFoundException("Ville introuvable."));
        long n = structures.compterParVille(v.getId(), v.getNomVille());
        if (n > 0) throw new ConflictException(n + " structure(s) sont dans cette ville : désactivez-la plutôt.");
        villes.delete(v);
    }

    // --- Plans d'abonnement

    @Transactional(readOnly = true)
    public List<PlanDto> listerPlans() {
        return plans.findAll().stream()
                .sorted(Comparator.comparing((SubscriptionPlan p) -> p.getPriorite() == null ? Long.MAX_VALUE : p.getPriorite())
                        .thenComparing(SubscriptionPlan::getName))
                .map(this::planDto)
                .toList();
    }

    @Transactional
    public PlanDto creerPlan(PlanRequest req) {
        String nom = nom(req.nom());
        if (plans.existsByNameIgnoreCase(nom)) throw new ConflictException("Un plan porte déjà ce nom.");
        SubscriptionPlan p = new SubscriptionPlan();
        p.setIsActive(true);
        appliquer(p, req, nom);
        return planDto(plans.save(p));
    }

    @Transactional
    public PlanDto modifierPlan(Long id, PlanRequest req) {
        SubscriptionPlan p = plans.findById(id).orElseThrow(() -> new ResourceNotFoundException("Plan introuvable."));
        String nom = nom(req.nom());
        String ancienNom = p.getName();
        if (!nom.equals(p.getName())) {
            if (!nom.equalsIgnoreCase(p.getName()) && plans.existsByNameIgnoreCase(nom)) {
                throw new ConflictException("Un plan porte déjà ce nom.");
            }
            structures.renommerPlan(p.getName(), nom);
        }
        appliquer(p, req, nom);
        SubscriptionPlan enregistre = plans.save(p);
        structureService.appliquerOffreAuxBusiness(enregistre);
        // Profils rattachés : suivent le nom et perdent ce que l'offre n'inclut plus
        profilService.suivreOffre(ancienNom, enregistre);
        return planDto(enregistre);
    }

    @Transactional
    public void supprimerPlan(Long id) {
        SubscriptionPlan p = plans.findById(id).orElseThrow(() -> new ResourceNotFoundException("Plan introuvable."));
        long n = structures.countByPlanStructure(p.getName());
        if (n > 0) throw new ConflictException(n + " structure(s) sont sur ce plan : désactivez-le plutôt.");
        long np = profilService.nombreSurOffre(p.getName());
        if (np > 0) throw new ConflictException(np + " profil(s) sont rattachés à ce plan : changez leur offre ou désactivez le plan.");
        plans.delete(p);
    }

    private void appliquer(SubscriptionPlan p, PlanRequest r, String nom) {
        if (r.joursSouscription() != null && r.joursSouscription() < 0
                || r.cout() != null && r.cout() < 0
                || negatif(r.periodeGrace()) || negatif(r.nombreBusiness())
                || negatif(r.categoriesParBusiness()) || negatif(r.produitsParBusiness())) {
            throw new IllegalArgumentException("Les montants, durées et limites ne peuvent pas être négatifs.");
        }
        p.setName(nom);
        p.setPrice(texte(r.prix()));
        p.setCout(r.cout() == null ? 0.0 : r.cout());
        p.setNombreJourSouscription(r.joursSouscription() == null ? 30 : r.joursSouscription());
        p.setGracePeriode(r.periodeGrace() == null ? 0 : r.periodeGrace());
        p.setPriorite(r.priorite());
        p.setColorHex(texte(r.couleur()));
        p.setIconKey(texte(r.icone()));
        p.setFeatures(texte(r.avantages()));
        p.setNombreBusiness(r.nombreBusiness());
        p.setNombreCategorieParBusiness(r.categoriesParBusiness());
        p.setNombreProdParBusiness(r.produitsParBusiness());
        p.setSmsAlerte(vrai(r.smsAlerte()));
        p.setStockAlerte(vrai(r.stockAlerte()));
        p.setEmailAlerte(vrai(r.emailAlerte()));
        p.setDashboard(vrai(r.tableauDeBord()));
        p.setMiniDashboard(vrai(r.miniTableauDeBord()));
        p.setDashboardWeb(vrai(r.tableauDeBordWeb()));
        p.setUserManagement(vrai(r.gestionEquipe()));
        p.setLoyaltyAccess(vrai(r.fidelite()));
        p.setIaActive(vrai(r.ia()));
        if (r.actif() != null) p.setIsActive(r.actif());
    }

    private PlanDto planDto(SubscriptionPlan p) {
        return new PlanDto(p.getId(), p.getName(), p.getPrice(), p.getCout(), p.getNombreJourSouscription(),
                p.getGracePeriode(), p.getPriorite(), p.getColorHex(), p.getIconKey(), p.getFeatures(),
                p.getNombreBusiness(), p.getNombreCategorieParBusiness(), p.getNombreProdParBusiness(),
                vrai(p.getSmsAlerte()), vrai(p.getStockAlerte()), vrai(p.getEmailAlerte()), vrai(p.getDashboard()),
                vrai(p.getMiniDashboard()), vrai(p.getDashboardWeb()), vrai(p.getUserManagement()),
                vrai(p.getLoyaltyAccess()), vrai(p.getIaActive()), !Boolean.FALSE.equals(p.getIsActive()),
                structures.countByPlanStructure(p.getName()),
                DroitsOffre.exclues(p).stream().map(Enum::name).toList());
    }

    // --- Structures

    @Transactional(readOnly = true)
    public List<StructureAdminDto> listerStructures() {
        Map<String, AppUser> proprietaires = new HashMap<>();
        Map<String, Integer> membres = new HashMap<>();
        for (UserStructure us : liens.findAllActifsAvecUtilisateur()) {
            String id = us.getStructure().getIdStructure();
            membres.merge(id, 1, Integer::sum);
            if ("PROPRIETAIRE".equalsIgnoreCase(us.getRoleInStructure())) proprietaires.putIfAbsent(id, us.getUser());
        }
        Map<String, String> noms = nomsReferentiels();
        return structures.findAll().stream()
                .sorted(Comparator.comparing(Structure::getCreatedDate, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(s -> structureDto(s, proprietaires.get(s.getIdStructure()), membres.getOrDefault(s.getIdStructure(), 0), noms))
                .toList();
    }

    @Transactional
    public StructureAdminDto suspendre(String id, SuspensionRequest req) {
        Structure s = structure(id);
        if (req.suspendue()) {
            s.setSuspendu(true);
            s.setMotifSuspension(texte(req.motif()));
            s.setActive(false);
        } else {
            s.setSuspendu(false);
            s.setMotifSuspension(null);
            s.setActive(true);
        }
        s.setLastUpdated(LocalDateTime.now());
        return detail(structures.save(s));
    }

    @Transactional
    public StructureAdminDto changerPlan(String id, PlanStructureRequest req) {
        structure(id);
        SubscriptionPlan plan = plans.findByName(req.plan().trim())
                .orElseThrow(() -> new IllegalArgumentException("Plan inconnu : " + req.plan()));
        LocalDateTime fin = req.finAbonnement() == null ? null : req.finAbonnement().atTime(LocalTime.of(23, 59, 59));
        if (fin != null && fin.isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("La fin d'abonnement doit être dans le futur.");
        }
        return detail(structureService.appliquerPlanAdmin(id, plan.getName(), fin));
    }

    private StructureAdminDto detail(Structure s) {
        AppUser proprietaire = null;
        int n = 0;
        for (UserStructure us : liens.findByStructure_IdStructureAndDeletedFalse(s.getIdStructure())) {
            n++;
            if (proprietaire == null && "PROPRIETAIRE".equalsIgnoreCase(us.getRoleInStructure())) proprietaire = us.getUser();
        }
        return structureDto(s, proprietaire, n, nomsReferentiels());
    }

    /** Identifiant de type ou de ville vers son nom, pour les structures qui stockent l'identifiant. */
    private Map<String, String> nomsReferentiels() {
        Map<String, String> noms = new HashMap<>();
        types.findAll().forEach(t -> noms.put(t.getId(), t.getNomType()));
        villes.findAll().forEach(v -> noms.put(v.getId(), v.getNomVille()));
        return noms;
    }

    private StructureAdminDto structureDto(Structure s, AppUser proprietaire, int membres, Map<String, String> noms) {
        return new StructureAdminDto(s.getIdStructure(), s.getCodeStructure(), s.getNomStructure(),
                s.getTypeStructure() == null ? null : noms.getOrDefault(s.getTypeStructure(), s.getTypeStructure()),
                s.getVilleStructure() == null ? null : noms.getOrDefault(s.getVilleStructure(), s.getVilleStructure()), s.getPhone1Structure(), s.getPlanStructure(), s.getStartSub(), s.getEndSub(),
                s.isActive(), Boolean.TRUE.equals(s.getSuspendu()), s.getMotifSuspension(), s.isDeleted(),
                proprietaire == null ? null : proprietaire.getUserName(),
                proprietaire == null ? null : proprietaire.getUserPhone(),
                membres, s.getCreatedDate());
    }

    private Structure structure(String id) {
        return structures.findById(id).orElseThrow(() -> new ResourceNotFoundException("Structure introuvable."));
    }

    private static String nom(String brut) {
        String n = brut == null ? "" : brut.trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) throw new IllegalArgumentException("Le nom est obligatoire.");
        return n;
    }

    private static String texte(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static boolean vrai(Boolean b) {
        return Boolean.TRUE.equals(b);
    }

    private static boolean negatif(Integer n) {
        return n != null && n < 0;
    }
}
