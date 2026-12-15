package io.c4us.masterbackend.service;

import io.c4us.masterbackend.DTOs.ProfilDto;
import io.c4us.masterbackend.constant.Fonctionnalite;
import io.c4us.masterbackend.domain.Profil;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.SubscriptionPlan;
import io.c4us.masterbackend.exception.ConflictException;
import io.c4us.masterbackend.exception.ResourceNotFoundException;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.ProfilRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.repo.SubscriptionPlanRepo;
import io.c4us.masterbackend.securite.DroitsOffre;
import io.c4us.masterbackend.saas.dto.PokibooAdminDtos.FonctionnaliteDto;
import io.c4us.masterbackend.saas.dto.PokibooAdminDtos.ProfilAdminDto;
import io.c4us.masterbackend.saas.dto.PokibooAdminDtos.ProfilRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

import static io.c4us.masterbackend.constant.Fonctionnalite.*;

/**
 * Profils d'utilisateur : le super-admin de la plateforme les crée et leur associe des fonctionnalités ;
 * le web et le mobile n'affichent à un utilisateur que les fonctionnalités de son profil.
 */
@Service
public class ProfilService {

    private static final Logger log = LoggerFactory.getLogger(ProfilService.class);

    /**
     * Profil de tout compte créé à l'inscription (propriétaire d'un business). Le seul super-admin est le
     * compte de la plateforme défini dans l'environnement (SUPERADMIN_EMAIL), qui n'est pas un profil de l'app.
     */
    public static final String PROPRIETAIRE = "Administrateur";
    /** Ancien nom du profil propriétaire, avant qu'il ne devienne « Administrateur ». */
    static final String ANCIEN_PROPRIETAIRE = "Super admin";
    /** Membre qui gère tout le business sauf les business et l'abonnement (ancien « Administrateur » d'équipe). */
    public static final String GERANT = "Gérant";
    public static final String GESTIONNAIRE = "Gestionnaire de stock";
    public static final String VENTE = "Vente";

    private static final Comparator<Profil> ORDRE = Comparator.comparingInt(Profil::getOrdre)
            .thenComparing(Profil::getNom, String.CASE_INSENSITIVE_ORDER);

    private final ProfilRepo profils;
    private final AppUserRepo utilisateurs;
    private final SubscriptionPlanRepo plans;
    private final StructureRepo structures;

    public ProfilService(ProfilRepo profils, AppUserRepo utilisateurs, SubscriptionPlanRepo plans, StructureRepo structures) {
        this.profils = profils;
        this.utilisateurs = utilisateurs;
        this.plans = plans;
        this.structures = structures;
    }

    // --- App (web et mobile)

    /**
     * Profils qu'on peut donner à un membre d'équipe : actifs, hors profil propriétaire et, pour un business
     * donné (identifiant ou code), seulement ceux dont l'offre du business inclut toutes les fonctionnalités.
     */
    @Transactional(readOnly = true)
    public List<ProfilDto> assignables(String business) {
        Optional<Structure> s = trouverBusiness(business);
        return profils.findAll().stream().filter(p -> p.isActif() && !p.isSysteme())
                .filter(p -> s.map(b -> horsOffre(p, b).isEmpty()).orElse(true)).sorted(ORDRE)
                .map(p -> new ProfilDto(p.getNom(), p.getDescription(), droits(p))).toList();
    }

    /**
     * Le profil {@code nom} peut être donné à un membre de ces business : l'offre de chacun doit inclure
     * toutes ses fonctionnalités (le profil propriétaire, lui, n'est pas concerné).
     * @throws IllegalArgumentException sinon
     */
    @Transactional(readOnly = true)
    public void verifierOffre(String nom, Collection<Structure> business) {
        Optional<Profil> p = nom == null ? Optional.empty() : profils.findByNomIgnoreCase(nom.trim());
        if (p.isEmpty() || p.get().isSysteme()) return;
        for (Structure s : business) {
            if (s == null) continue;
            List<Fonctionnalite> manque = horsOffre(p.get(), s);
            if (!manque.isEmpty()) {
                throw new IllegalArgumentException("Le profil « " + p.get().getNom() + " » donne " + libelles(manque)
                        + ", que l'offre " + (s.getPlanStructure() == null ? "" : s.getPlanStructure() + " ")
                        + "de « " + s.getNomStructure() + " » n'inclut pas. Choisissez un autre profil.");
            }
        }
    }

    private List<Fonctionnalite> horsOffre(Profil p, Structure s) {
        return DroitsOffre.horsOffre(DroitsOffre.exclues(s), p.getFonctionnalites());
    }

    private Optional<Structure> trouverBusiness(String business) {
        if (business == null || business.isBlank()) return Optional.empty();
        return structures.findById(business).or(() -> structures.findFirstByCodeStructure(business));
    }

    /** Fonctionnalités ouvertes au profil {@code nom} ; profil inconnu : aucune. */
    @Transactional(readOnly = true)
    public ProfilDto droitsDe(String nom) {
        Optional<Profil> p = nom == null ? Optional.empty() : profils.findByNomIgnoreCase(nom.trim());
        return p.map(x -> new ProfilDto(x.getNom(), x.getDescription(), droits(x)))
                .orElseGet(() -> new ProfilDto(nom, null, List.of()));
    }

    /**
     * Nom exact d'un profil existant et actif, pour l'enregistrer sur un utilisateur.
     * @throws IllegalArgumentException si le profil n'existe pas ou n'est plus proposé
     */
    @Transactional(readOnly = true)
    public String nomValide(String nom) {
        if (nom == null || nom.isBlank()) throw new IllegalArgumentException("Choisissez un profil.");
        Profil p = profils.findByNomIgnoreCase(nom.trim())
                .orElseThrow(() -> new IllegalArgumentException("Profil inconnu : " + nom.trim()));
        if (!p.isActif() && !p.isSysteme()) throw new IllegalArgumentException("Le profil « " + p.getNom() + " » n'est plus proposé.");
        return p.getNom();
    }

    // --- Super-admin

    public List<FonctionnaliteDto> fonctionnalites() {
        return Arrays.stream(Fonctionnalite.values())
                .map(f -> new FonctionnaliteDto(f.name(), f.getGroupe(), f.getLibelle(), f.getDescription())).toList();
    }

    @Transactional(readOnly = true)
    public List<ProfilAdminDto> lister() {
        return profils.findAll().stream().sorted(ORDRE).map(this::dto).toList();
    }

    @Transactional
    public ProfilAdminDto creer(ProfilRequest req) {
        String nom = nettoyer(req.nom());
        if (profils.existsByNomIgnoreCase(nom)) throw new ConflictException("Le profil « " + nom + " » existe déjà.");
        Profil p = new Profil();
        p.setNom(nom);
        p.setDescription(texte(req.description()));
        p.setActif(req.actif() == null || req.actif());
        p.setOrdre(req.ordre() != null ? req.ordre() : profils.findAll().stream().mapToInt(Profil::getOrdre).max().orElse(0) + 1);
        appliquerDroits(p, req);
        return dto(profils.save(p));
    }

    @Transactional
    public ProfilAdminDto modifier(String id, ProfilRequest req) {
        Profil p = trouver(id);
        String nom = nettoyer(req.nom());
        if (p.isSysteme()) {
            if (!nom.equalsIgnoreCase(p.getNom())) throw new IllegalArgumentException("Le profil du propriétaire ne peut pas être renommé.");
            if (Boolean.FALSE.equals(req.actif())) throw new IllegalArgumentException("Le profil du propriétaire reste toujours actif.");
        } else {
            if (!nom.equalsIgnoreCase(p.getNom()) && profils.existsByNomIgnoreCase(nom)) {
                throw new ConflictException("Le profil « " + nom + " » existe déjà.");
            }
            if (!nom.equals(p.getNom())) {
                // Les comptes portent le nom du profil : ils suivent le renommage
                int n = utilisateurs.renommerProfil(p.getNom(), nom);
                log.info("Profil « {} » renommé en « {} » ({} utilisateur(s))", p.getNom(), nom, n);
                p.setNom(nom);
            }
            if (req.actif() != null) p.setActif(req.actif());
            // L'offre se choisit avec les fonctionnalités (une simple activation ne la change pas)
            if (req.fonctionnalites() != null) appliquerDroits(p, req);
        }
        p.setDescription(texte(req.description()));
        if (req.ordre() != null) p.setOrdre(req.ordre());
        return dto(profils.save(p));
    }

    @Transactional
    public void supprimer(String id) {
        Profil p = trouver(id);
        if (p.isSysteme()) throw new ConflictException("Le profil du propriétaire ne peut pas être supprimé.");
        long n = utilisateurs.countByUserProfileIgnoreCase(p.getNom());
        if (n > 0) {
            throw new ConflictException("« " + p.getNom() + " » est attribué à " + n
                    + " utilisateur(s). Changez leur profil ou désactivez celui-ci.");
        }
        profils.delete(p);
    }

    /** Fonctionnalités et offre d'un profil : refusé si l'offre n'inclut pas une des fonctionnalités cochées. */
    private void appliquerDroits(Profil p, ProfilRequest req) {
        Set<String> codes = codes(req.fonctionnalites());
        String offre = null;
        if (req.offre() != null && !req.offre().isBlank()) {
            SubscriptionPlan plan = plans.findByNameIgnoreCase(req.offre().trim())
                    .orElseThrow(() -> new IllegalArgumentException("Offre inconnue : " + req.offre().trim()));
            List<Fonctionnalite> manque = DroitsOffre.horsOffre(DroitsOffre.exclues(plan), codes);
            if (!manque.isEmpty()) {
                throw new IllegalArgumentException("L'offre " + plan.getName() + " n'inclut pas " + libelles(manque)
                        + " : décochez " + (manque.size() > 1 ? "ces fonctionnalités" : "cette fonctionnalité")
                        + " ou choisissez une autre offre.");
            }
            offre = plan.getName();
        }
        p.setFonctionnalites(codes);
        p.setOffre(offre);
    }

    /**
     * Après la modification d'une offre (renommée, option retirée) : les profils rattachés suivent son nom
     * et perdent les fonctionnalités qu'elle n'inclut plus.
     * @return nombre de profils qui ont perdu des fonctionnalités
     */
    @Transactional
    public int suivreOffre(String ancienNom, SubscriptionPlan plan) {
        Set<String> exclues = new HashSet<>(DroitsOffre.exclues(plan).stream().map(Enum::name).toList());
        int n = 0;
        for (Profil p : profils.findByOffre(ancienNom)) {
            p.setOffre(plan.getName());
            if (p.getFonctionnalites().removeIf(exclues::contains)) {
                n++;
                log.info("Profil « {} » : fonctionnalités retirées, non incluses dans l'offre {}", p.getNom(), plan.getName());
            }
            profils.save(p);
        }
        return n;
    }

    /** Profils rattachés à une offre. */
    @Transactional(readOnly = true)
    public long nombreSurOffre(String offre) {
        return profils.countByOffre(offre);
    }

    private static String libelles(List<Fonctionnalite> fs) {
        return fs.stream().map(f -> "« " + f.getLibelle() + " »").reduce((a, b) -> a + ", " + b).orElse("");
    }

    /** Donne les nouvelles fonctionnalités aux profils qui avaient l'ancienne, si aucun profil ne les a encore. */
    private void separer(Fonctionnalite ancienne, Fonctionnalite... nouvelles) {
        List<Profil> tous = profils.findAll();
        for (Fonctionnalite n : nouvelles) {
            if (tous.stream().anyMatch(p -> p.getFonctionnalites().contains(n.name()))) continue;
            tous.stream().filter(p -> p.getFonctionnalites().contains(ancienne.name())).forEach(p -> {
                p.getFonctionnalites().add(n.name());
                profils.save(p);
            });
        }
    }

    // --- Démarrage

    /**
     * Crée les profils de départ s'il n'y en a aucun, passe l'ancien profil « Super admin » à « Administrateur »
     * (l'ancien « Administrateur » d'équipe devient « Gérant »), puis rattache les comptes aux profils existants.
     */
    @Transactional
    public void initialiser() {
        boolean reprise = false;
        if (profils.count() == 0) {
            creerDepart(PROPRIETAIRE, DESCRIPTION_PROPRIETAIRE, true, 0, EnumSet.allOf(Fonctionnalite.class));
            creerDepart(GERANT, DESCRIPTION_GERANT, false, 1, EnumSet.complementOf(EnumSet.of(BUSINESS)));
            creerDepart(GESTIONNAIRE, "Ventes, catalogue, stock, dépenses et tableau de bord.", false, 2,
                    EnumSet.of(CAISSE, VENTE_CREDIT, VENTES_HISTORIQUE, STOCK_VOIR, STOCK, CATALOGUE, DEPENSES, TABLEAU_BORD, MINI_TABLEAU_BORD));
            // La vendeuse ne voit que ses propres ventes : pas de VENTES_HISTORIQUE
            creerDepart(VENTE, "Caisse, ses propres ventes et consultation du stock.", false, 3,
                    EnumSet.of(CAISSE, VENTE_CREDIT, STOCK_VOIR));
            reprise = true;
        } else {
            reprise = renommerProprietaire();
        }
        // « Encaisser un crédit » fusionné dans « Encaisser » : code retiré des profils
        profils.findAll().forEach(p -> { if (p.getFonctionnalites().remove(ANCIEN_CREDIT_REGLER)) profils.save(p); });
        // Nouvelle fonctionnalité « Payer les salaires » : donnée une fois au Gérant (ensuite, le super-admin décide)
        if (profils.findAll().stream().noneMatch(p -> p.getFonctionnalites().contains(Fonctionnalite.PAIE.name()))) {
            profils.findByNomIgnoreCase(GERANT).ifPresent(g -> { g.getFonctionnalites().add(Fonctionnalite.PAIE.name()); profils.save(g); });
        }
        // Fonctionnalités séparées de « Réglages » et du « Tableau de bord » : chaque profil garde ce qu'il avait
        // (une seule fois : ensuite, le super-admin les active ou désactive une par une)
        separer(REGLAGES, MODES_PAIEMENT, INFOS_CLIENTS, FIDELITE, ASSISTANT_IA);
        separer(TABLEAU_BORD, MINI_TABLEAU_BORD);
        // Profil propriétaire toujours présent et complet
        profils.findAll().stream().filter(Profil::isSysteme).forEach(p -> {
            Set<String> tous = codes(Arrays.stream(Fonctionnalite.values()).map(Enum::name).toList());
            if (!p.getFonctionnalites().equals(tous)) { p.setFonctionnalites(tous); profils.save(p); }
        });
        if (reprise) reprendreComptes();
        // Comptes créés avec une orthographe libre (« vendeur », « VENTE »…)
        for (String ancien : utilisateurs.profilsUtilises()) {
            if (ancien == null) continue;
            Optional<Profil> existant = profils.findByNomIgnoreCase(ancien.trim());
            if (existant.isPresent()) {
                // même profil, autre écriture : on aligne sur le nom exact
                if (!existant.get().getNom().equals(ancien)) utilisateurs.renommerProfil(ancien, existant.get().getNom());
                continue;
            }
            String cible = correspondance(ancien);
            if (cible != null && profils.existsByNomIgnoreCase(cible)) {
                int n = utilisateurs.renommerProfil(ancien, cible);
                log.info("Profil d'utilisateur « {} » rattaché à « {} » ({} compte(s))", ancien, cible, n);
            }
        }
    }

    private static final String DESCRIPTION_PROPRIETAIRE = "Compte créé à l'inscription, propriétaire de ses business : accès à tout.";
    private static final String DESCRIPTION_GERANT = "Tout gérer dans le business, sauf créer des business et l'abonnement.";

    /** Ancien profil système « Super admin » renommé « Administrateur » ; l'ancien « Administrateur » devient « Gérant ». */
    private boolean renommerProprietaire() {
        Optional<Profil> ancien = profils.findByNomIgnoreCase(ANCIEN_PROPRIETAIRE).filter(Profil::isSysteme);
        if (ancien.isEmpty()) return false;
        profils.findByNomIgnoreCase(PROPRIETAIRE).filter(p -> !p.isSysteme()).ifPresent(admin -> {
            if (profils.existsByNomIgnoreCase(GERANT)) {
                profils.delete(admin);
            } else {
                admin.setNom(GERANT);
                admin.setDescription(DESCRIPTION_GERANT);
                profils.save(admin);
            }
            profils.flush();
        });
        Profil p = ancien.get();
        p.setNom(PROPRIETAIRE);
        p.setDescription(DESCRIPTION_PROPRIETAIRE);
        profils.saveAndFlush(p);
        log.info("Profil propriétaire « {} » renommé « {} »", ANCIEN_PROPRIETAIRE, PROPRIETAIRE);
        return true;
    }

    /**
     * Reprise unique des comptes d'avant la gestion des profils : les comptes « admin » d'équipe deviennent
     * « Gérant » avant que les propriétaires (« Super admin ») ne deviennent « Administrateur ».
     */
    private void reprendreComptes() {
        List<String> noms = utilisateurs.profilsUtilises().stream().filter(Objects::nonNull).toList();
        for (boolean proprietaires : new boolean[] {false, true}) {
            for (String nom : noms) {
                String bas = nom.toLowerCase(Locale.ROOT);
                if (bas.contains("super") != proprietaires) continue;
                String cible = proprietaires ? PROPRIETAIRE : bas.contains("admin") ? GERANT : null;
                if (cible != null && !nom.equals(cible)) {
                    int n = utilisateurs.renommerProfil(nom, cible);
                    log.info("Comptes « {} » passés en « {} » ({} compte(s))", nom, cible, n);
                }
            }
        }
    }

    private static String correspondance(String profil) {
        String p = profil.toLowerCase(Locale.ROOT);
        if (p.contains("super")) return PROPRIETAIRE;
        if (p.contains("gérant") || p.contains("gerant") || p.contains("admin")) return GERANT;
        if (p.contains("gestion") || p.contains("stock")) return GESTIONNAIRE;
        if (p.contains("vente") || p.contains("vendeur")) return VENTE;
        return null;
    }

    /** Profil du propriétaire (profil système) : on ne le modifie pas depuis la gestion d'équipe. */
    @Transactional(readOnly = true)
    public boolean estProprietaire(String nom) {
        return nom != null && profils.findByNomIgnoreCase(nom.trim()).map(Profil::isSysteme).orElse(false);
    }

    /**
     * Profil d'un membre ajouté à un business : jamais le profil propriétaire (une demande
     * « Administrateur » ou « Super admin » d'une ancienne version de l'app donne « Gérant »).
     */
    @Transactional(readOnly = true)
    public String nomMembre(String nom) {
        if (nom == null || nom.isBlank()) return VENTE;
        Optional<Profil> p = profils.findByNomIgnoreCase(nom.trim());
        if (nom.toLowerCase(Locale.ROOT).contains("super") || p.map(Profil::isSysteme).orElse(false)) return nomValide(GERANT);
        return nomValide(nom);
    }

    private void creerDepart(String nom, String description, boolean systeme, int ordre, Set<Fonctionnalite> droits) {
        Profil p = new Profil();
        p.setNom(nom);
        p.setDescription(description);
        p.setSysteme(systeme);
        p.setOrdre(ordre);
        p.setFonctionnalites(codes(droits.stream().map(Enum::name).toList()));
        profils.save(p);
    }

    // --- Outils

    private Profil trouver(String id) {
        return profils.findById(id).orElseThrow(() -> new ResourceNotFoundException("Profil introuvable."));
    }

    private ProfilAdminDto dto(Profil p) {
        return new ProfilAdminDto(p.getId(), p.getNom(), p.getDescription(), p.isSysteme(), p.isActif(), p.getOrdre(),
                droits(p), utilisateurs.countByUserProfileIgnoreCase(p.getNom()), p.getOffre());
    }

    /** Codes connus, dans l'ordre du catalogue. */
    private static List<String> droits(Profil p) {
        return Arrays.stream(Fonctionnalite.values()).map(Enum::name).filter(p.getFonctionnalites()::contains).toList();
    }

    /** Ancien code « Encaisser un crédit », fusionné dans CAISSE ; ignoré s'il est encore envoyé. */
    private static final String ANCIEN_CREDIT_REGLER = "CREDIT_REGLER";

    private static Set<String> codes(Collection<String> demandes) {
        Set<String> connus = new LinkedHashSet<>();
        if (demandes == null) return connus;
        demandes = demandes.stream().filter(c -> !ANCIEN_CREDIT_REGLER.equals(c)).toList();
        for (Fonctionnalite f : Fonctionnalite.values()) if (demandes.contains(f.name())) connus.add(f.name());
        Set<String> inconnus = new HashSet<>(demandes);
        inconnus.removeAll(connus);
        if (!inconnus.isEmpty()) throw new IllegalArgumentException("Fonctionnalité inconnue : " + String.join(", ", inconnus));
        return connus;
    }

    private static String nettoyer(String nom) {
        String n = nom == null ? "" : nom.trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) throw new IllegalArgumentException("Le nom est obligatoire.");
        return n;
    }

    private static String texte(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
