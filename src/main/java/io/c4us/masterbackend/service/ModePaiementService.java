package io.c4us.masterbackend.service;

import io.c4us.masterbackend.DTOs.ModePaiementDto;
import io.c4us.masterbackend.domain.ModePaiement;
import io.c4us.masterbackend.domain.ModePaiementStructure;
import io.c4us.masterbackend.exception.ConflictException;
import io.c4us.masterbackend.exception.ResourceNotFoundException;
import jakarta.persistence.EntityNotFoundException;
import io.c4us.masterbackend.repo.ModePaiementRepo;
import io.c4us.masterbackend.repo.ModePaiementStructureRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.saas.dto.PokibooAdminDtos.ModePaiementAdminDto;
import io.c4us.masterbackend.saas.dto.PokibooAdminDtos.ModePaiementRequest;
import io.c4us.masterbackend.saas.service.LogoStorage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

/**
 * Modes de paiement : catalogue géré par le super-admin, puis choix de chaque commerce.
 * Un commerce qui n'a rien choisi accepte tous les modes proposés (comportement d'avant).
 * Un mode masqué n'est plus proposé nulle part, même s'il avait été choisi.
 */
@Service
public class ModePaiementService {

    public static final String CHEMIN_LOGO = "/modepaiement/logo/";

    private static final Comparator<ModePaiement> ORDRE = Comparator.comparingInt(ModePaiement::getOrdre)
            .thenComparing(ModePaiement::getNom, String.CASE_INSENSITIVE_ORDER);

    private final ModePaiementRepo modes;
    private final ModePaiementStructureRepo choix;
    private final StructureRepo structures;
    private final LogoStorage logos;

    public ModePaiementService(ModePaiementRepo modes, ModePaiementStructureRepo choix, StructureRepo structures, LogoStorage logos) {
        this.modes = modes;
        this.choix = choix;
        this.structures = structures;
        this.logos = logos;
    }

    // --- Commerces

    /** Tous les modes proposés, avec ceux que le commerce accepte marqués {@code disponible}. */
    @Transactional(readOnly = true)
    public List<ModePaiementDto> pourStructure(String structureId) {
        if (!structures.existsById(structureId)) throw new EntityNotFoundException("Business introuvable.");
        Set<String> choisis = new HashSet<>();
        choix.findByStructureId(structureId).forEach(c -> choisis.add(c.getModeId()));
        List<ModePaiement> proposes = proposes();
        // Choix devenu vide (modes choisis tous masqués) : on retombe sur tous les modes
        boolean tous = proposes.stream().noneMatch(m -> choisis.contains(m.getId()));
        return proposes.stream().map(m -> dto(m, tous || choisis.contains(m.getId()))).toList();
    }

    @Transactional
    public List<ModePaiementDto> choisir(String structureId, List<String> ids) {
        if (!structures.existsById(structureId)) throw new EntityNotFoundException("Business introuvable.");
        Set<String> proposes = new HashSet<>();
        proposes().forEach(m -> proposes.add(m.getId()));
        Set<String> retenus = new LinkedHashSet<>(ids == null ? List.of() : ids);
        retenus.retainAll(proposes);
        if (retenus.isEmpty()) throw new IllegalArgumentException("Choisissez au moins un mode de paiement.");
        choix.supprimerPourStructure(structureId);
        choix.flush();
        retenus.forEach(id -> choix.save(new ModePaiementStructure(structureId, id)));
        return pourStructure(structureId);
    }

    @Transactional(readOnly = true)
    public List<ModePaiementDto> catalogue() {
        return proposes().stream().map(m -> dto(m, true)).toList();
    }

    // --- Super-admin

    @Transactional(readOnly = true)
    public List<ModePaiementAdminDto> lister() {
        Map<String, Long> usages = new HashMap<>();
        for (Object[] l : choix.compterParMode()) usages.put((String) l[0], (Long) l[1]);
        return modes.findAll().stream().sorted(ORDRE)
                .map(m -> admin(m, usages.getOrDefault(m.getId(), 0L))).toList();
    }

    @Transactional
    public ModePaiementAdminDto creer(ModePaiementRequest req) {
        String nom = nom(req.nom());
        if (modes.existsByNomIgnoreCase(nom)) throw new ConflictException("Ce mode de paiement existe déjà.");
        ModePaiement m = new ModePaiement();
        m.setNom(nom);
        m.setActif(req.actif() == null || req.actif());
        m.setOrdre(req.ordre() != null ? req.ordre() : modes.findAll().stream().mapToInt(ModePaiement::getOrdre).max().orElse(0) + 1);
        return admin(modes.save(m), 0);
    }

    @Transactional
    public ModePaiementAdminDto modifier(String id, ModePaiementRequest req) {
        ModePaiement m = trouver(id);
        String nom = nom(req.nom());
        if (!nom.equalsIgnoreCase(m.getNom()) && modes.existsByNomIgnoreCase(nom)) {
            throw new ConflictException("Ce mode de paiement existe déjà.");
        }
        m.setNom(nom);
        if (req.actif() != null) m.setActif(req.actif());
        if (req.ordre() != null) m.setOrdre(req.ordre());
        return admin(m, choix.countByModeId(id));
    }

    @Transactional
    public void supprimer(String id) {
        ModePaiement m = trouver(id);
        long n = choix.countByModeId(id);
        if (n > 0) {
            throw new ConflictException(n + " business l'ont choisi : masquez-le plutôt que de le supprimer.");
        }
        modes.delete(m);
        logos.supprimer(m.getLogo());
    }

    @Transactional
    public ModePaiementAdminDto changerLogo(String id, MultipartFile fichier) {
        ModePaiement m = trouver(id);
        String ancien = m.getLogo();
        m.setLogo(logos.enregistrer(fichier));
        logos.supprimer(ancien);
        return admin(m, choix.countByModeId(id));
    }

    @Transactional
    public ModePaiementAdminDto retirerLogo(String id) {
        ModePaiement m = trouver(id);
        logos.supprimer(m.getLogo());
        m.setLogo(null);
        return admin(m, choix.countByModeId(id));
    }

    /**
     * Logos de départ dont le fichier a disparu (dossier de stockage perdu ou changé) :
     * on les réécrit, pour ne pas laisser de lien cassé.
     */
    @Transactional
    public void reparerLogos(Map<String, byte[]> logosParNom) {
        for (ModePaiement m : modes.findAll()) {
            byte[] logo = logosParNom.get(m.getNom());
            if (logo != null && m.getLogo() != null && logos.lire(m.getLogo()).isEmpty()) {
                m.setLogo(logos.enregistrer(logo));
            }
        }
    }

    /** Premier démarrage : les modes que l'application proposait jusqu'ici. */
    @Transactional
    public void initialiser(Map<String, byte[]> logosParNom, List<String> noms) {
        if (modes.count() > 0) return;
        int ordre = 1;
        for (String nom : noms) {
            ModePaiement m = new ModePaiement();
            m.setNom(nom);
            m.setOrdre(ordre++);
            byte[] logo = logosParNom.get(nom);
            if (logo != null) m.setLogo(logos.enregistrer(logo));
            modes.save(m);
        }
    }

    // ---

    private List<ModePaiement> proposes() {
        return modes.findAll().stream().filter(ModePaiement::isActif).sorted(ORDRE).toList();
    }

    private ModePaiement trouver(String id) {
        return modes.findById(id).orElseThrow(() -> new ResourceNotFoundException("Mode de paiement introuvable."));
    }

    private static String nom(String brut) {
        String nom = brut == null ? "" : brut.trim().replaceAll("\\s+", " ");
        if (nom.isEmpty()) throw new IllegalArgumentException("Indiquez un nom.");
        if (nom.equalsIgnoreCase("PENDING") || nom.toLowerCase().contains("crédit") || nom.toLowerCase().contains("credit")) {
            // Le serveur traite ces noms comme une vente à crédit
            throw new IllegalArgumentException("Ce nom est réservé aux ventes à crédit.");
        }
        return nom;
    }

    private static String url(ModePaiement m) {
        return m.getLogo() == null ? null : CHEMIN_LOGO + m.getLogo();
    }

    private static ModePaiementDto dto(ModePaiement m, boolean disponible) {
        return new ModePaiementDto(m.getId(), m.getNom(), url(m), m.getOrdre(), disponible);
    }

    private static ModePaiementAdminDto admin(ModePaiement m, long business) {
        return new ModePaiementAdminDto(m.getId(), m.getNom(), url(m), m.isActif(), m.getOrdre(), business);
    }
}
