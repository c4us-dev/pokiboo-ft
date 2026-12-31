package io.c4us.masterbackend.service;

import io.c4us.masterbackend.DTOs.ProfilDto;
import io.c4us.masterbackend.constant.Fonctionnalite;
import io.c4us.masterbackend.domain.Profil;
import io.c4us.masterbackend.exception.ConflictException;
import io.c4us.masterbackend.exception.ResourceNotFoundException;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.ProfilRepo;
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
    public static final String CAISSIER = "Caissier";
    public static final String MANAGER = "Manager";

    /** Encaisse et valide les commandes de l'équipe, annule une vente ; ne gère ni le stock ni le business. */
    static final Set<Fonctionnalite> DROITS_CAISSIER =
            EnumSet.of(CAISSE, VENTE_CREDIT, VENTES_HISTORIQUE, VENTE_ANNULER, STOCK_VOIR, MINI_TABLEAU_BORD);
    /** Conduit l'activité (ventes, stock, catalogue, dépenses, chiffres, fidélité) sans l'équipe, la paie ni les réglages. */
    static final Set<Fonctionnalite> DROITS_MANAGER = EnumSet.of(CAISSE, VENTE_CREDIT, VENTES_HISTORIQUE, VENTE_ANNULER,
            STOCK_VOIR, STOCK, CATALOGUE, DEPENSES, TABLEAU_BORD, MINI_TABLEAU_BORD, FIDELITE);

    private static final Comparator<Profil> ORDRE = Comparator.comparingInt(Profil::getOrdre)
            .thenComparing(Profil::getNom, String.CASE_INSENSITIVE_ORDER);

    private final ProfilRepo profils;
    private final AppUserRepo utilisateurs;
    private final io.c4us.masterbackend.repo.UserStructureRepo rattachements;

    public ProfilService(ProfilRepo profils, AppUserRepo utilisateurs, io.c4us.masterbackend.repo.UserStructureRepo rattachements) {
        this.profils = profils;
        this.utilisateurs = utilisateurs;
        this.rattachements = rattachements;
    }

    /** Les comptes et leurs rattachements aux business portent le nom du profil : ils suivent le renommage. */
    private int renommer(String ancien, String nouveau) {
        rattachements.renommerProfil(ancien, nouveau);
        return utilisateurs.renommerProfil(ancien, nouveau);
    }

    // --- App (web et mobile)

    /** Profils qu'on peut donner à un membre d'équipe : actifs, hors profil propriétaire. */
    @Transactional(readOnly = true)
    public List<ProfilDto> assignables() {
        return profils.findAll().stream().filter(p -> p.isActif() && !p.isSysteme()).sorted(ORDRE)
                .map(p -> new ProfilDto(p.getNom(), p.getDescription(), droits(p))).toList();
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
        p.setFonctionnalites(codes(req.fonctionnalites()));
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
                int n = renommer(p.getNom(), nom);
                log.info("Profil « {} » renommé en « {} » ({} utilisateur(s))", p.getNom(), nom, n);
                p.setNom(nom);
            }
            if (req.actif() != null) p.setActif(req.actif());
            if (req.fonctionnalites() != null) p.setFonctionnalites(codes(req.fonctionnalites()));
        }
        p.setDescription(texte(req.description()));
        if (req.ordre() != null) p.setOrdre(req.ordre());
        return dto(profils.save(p));
    }

    @Transactional
    public void supprimer(String id) {
        Profil p = trouver(id);
        if (p.isSysteme()) throw new ConflictException("Le profil du propriétaire ne peut pas être supprimé.");
        long n = Math.max(utilisateurs.countByUserProfileIgnoreCase(p.getNom()),
                rattachements.countByProfilIgnoreCaseAndDeletedFalse(p.getNom()));
        if (n > 0) {
            throw new ConflictException("« " + p.getNom() + " » est attribué à " + n
                    + " utilisateur(s). Changez leur profil ou désactivez celui-ci.");
        }
        profils.delete(p);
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
        // Profils ajoutés après le départ : créés s'ils manquent (le super-admin ajuste ensuite leurs droits ;
        // pour ne plus le proposer, le désactiver plutôt que le supprimer)
        ajouterSiAbsent(CAISSIER, "Encaisse et valide les commandes de l'équipe, annule une vente, consulte le stock.", DROITS_CAISSIER);
        ajouterSiAbsent(MANAGER, "Ventes, stock, catalogue, dépenses, tableau de bord et fidélité ; sans l'équipe, la paie ni les réglages.", DROITS_MANAGER);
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
                if (!existant.get().getNom().equals(ancien)) renommer(ancien, existant.get().getNom());
                continue;
            }
            String cible = correspondance(ancien);
            if (cible != null && profils.existsByNomIgnoreCase(cible)) {
                int n = renommer(ancien, cible);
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
                    int n = renommer(nom, cible);
                    log.info("Comptes « {} » passés en « {} » ({} compte(s))", nom, cible, n);
                }
            }
        }
    }

    private static String correspondance(String profil) {
        String p = profil.toLowerCase(Locale.ROOT);
        if (p.contains("super")) return PROPRIETAIRE;
        if (p.contains("gérant") || p.contains("gerant") || p.contains("admin")) return GERANT;
        if (p.contains("caiss")) return CAISSIER;
        if (p.contains("manager")) return MANAGER;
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

    private void ajouterSiAbsent(String nom, String description, Set<Fonctionnalite> droits) {
        if (profils.existsByNomIgnoreCase(nom)) return;
        creerDepart(nom, description, false, profils.findAll().stream().mapToInt(Profil::getOrdre).max().orElse(0) + 1, droits);
        log.info("Profil « {} » ajouté", nom);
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
                droits(p), utilisateurs.countByUserProfileIgnoreCase(p.getNom()));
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
