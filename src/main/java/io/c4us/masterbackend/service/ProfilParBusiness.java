package io.c4us.masterbackend.service;

import io.c4us.masterbackend.constant.Fonctionnalite;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.UserStructure;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.repo.UserStructureRepo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Profil et salaire d'une personne dans chacun de ses business. Un même compte (un numéro, un PIN) peut
 * être Gérant dans un business et Vente dans un autre : le profil est porté par le rattachement.
 *
 * <ul>
 *   <li>propriétaire du business (rôle PROPRIETAIRE) : profil propriétaire ;</li>
 *   <li>sinon le profil du rattachement ;</li>
 *   <li>rattachement d'avant (sans profil) : le profil du compte.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProfilParBusiness {

    public static final String ROLE_PROPRIETAIRE = "PROPRIETAIRE";

    private final UserStructureRepo rattachements;
    private final StructureRepo structures;
    private final io.c4us.masterbackend.repo.AppUserRepo utilisateurs;
    private final ProfilService profils;

    /** Identifiant du business désigné par son identifiant ou son code. */
    public Optional<String> idBusiness(String business) {
        if (business == null || business.isBlank()) return Optional.empty();
        return structures.findById(business).map(Structure::getIdStructure)
                .or(() -> structures.findFirstByCodeStructure(business).map(Structure::getIdStructure));
    }

    /** Rattachement de la personne au business, retiré ou non. */
    public Optional<UserStructure> lien(String userId, String business) {
        if (userId == null) return Optional.empty();
        return idBusiness(business).flatMap(id -> rattachements.findByUser_IdAndStructure_IdStructure(userId, id));
    }

    /** Rattachement en vigueur (ni retiré, ni désactivé). */
    public Optional<UserStructure> lienEnVigueur(String userId, String business) {
        return lien(userId, business).filter(UserStructure::enVigueur);
    }

    public static boolean proprietaire(UserStructure lien) {
        return lien != null && ROLE_PROPRIETAIRE.equalsIgnoreCase(String.valueOf(lien.getRoleInStructure()));
    }

    /** Profil de la personne dans ce rattachement. */
    public String profil(UserStructure lien) {
        if (lien == null) return null;
        if (proprietaire(lien)) return ProfilService.PROPRIETAIRE;
        if (lien.getProfil() != null && !lien.getProfil().isBlank()) return lien.getProfil();
        AppUser u = lien.getUser();
        return u == null ? null : u.getUserProfile();
    }

    /** Salaire de base dans ce rattachement (le propriétaire n'en a pas). */
    public Double salaire(UserStructure lien) {
        if (lien == null || proprietaire(lien)) return null;
        if (lien.getSalaireBase() != null || lien.getProfil() != null) return lien.getSalaireBase();
        AppUser u = lien.getUser();
        return u == null ? null : u.getSalaireBase();
    }

    /** Profil de la personne dans le business ; vide si elle n'en est pas membre. */
    public Optional<String> profil(String userId, String business) {
        return lienEnVigueur(userId, business).map(this::profil);
    }

    /** Fonctionnalités de la personne dans le business (aucune si elle n'en est pas membre). */
    public List<String> fonctionnalites(UserStructure lien) {
        String p = profil(lien);
        return p == null ? List.of() : profils.droitsDe(p).fonctionnalites();
    }

    /**
     * Droits de la personne dans le business ; aucun si elle n'en est pas membre. Un compte rattaché à
     * aucun business garde les droits du profil de son compte (comportement d'avant).
     */
    public Set<String> droits(String userId, String business) {
        Optional<UserStructure> l = lienEnVigueur(userId, business);
        if (l.isPresent()) return Set.copyOf(fonctionnalites(l.get()));
        if (sansBusiness(userId)) {
            return compte(userId);
        }
        return Set.of();
    }

    private Set<String> compte(String userId) {
        return utilisateurs.findById(userId).map(u -> Set.copyOf(profils.droitsDe(u.getUserProfile()).fonctionnalites()))
                .orElse(Set.of());
    }

    public boolean peut(String userId, String business, Fonctionnalite f) {
        return droits(userId, business).contains(f.name());
    }

    public boolean estProprietaire(String userId, String business) {
        // rôle PROPRIETAIRE, ou rattachement d'avant dont le profil est celui du propriétaire
        return lien(userId, business).filter(l -> !l.isDeleted())
                .map(l -> proprietaire(l) || profils.estProprietaire(profil(l))).orElse(false);
    }

    /** Compte rattaché à aucun business (comptes d'avant les business) : son profil et son salaire de compte valent. */
    public boolean sansBusiness(String userId) {
        return userId != null && rattachements.findByUser_Id(userId).isEmpty();
    }

    /** Rattachements en cours d'un business, par personne (dans l'ordre de la base). */
    public Map<String, UserStructure> equipe(String business) {
        Map<String, UserStructure> r = new LinkedHashMap<>();
        idBusiness(business).ifPresent(id -> rattachements.duBusiness(id).forEach(l -> {
            if (l.getUser() != null) r.putIfAbsent(l.getUser().getId(), l);
        }));
        return r;
    }

    /**
     * Reprise des rattachements d'avant : chacun reçoit le profil et le salaire du compte, puis les deux
     * évoluent séparément dans chaque business. Sans effet une fois faite.
     */
    @Transactional
    public void reprendre() {
        List<UserStructure> anciens = rattachements.sansProfil();
        for (UserStructure l : anciens) {
            AppUser u = l.getUser();
            if (u == null || u.getUserProfile() == null) continue;
            l.setProfil(u.getUserProfile());
            if (l.getSalaireBase() == null) l.setSalaireBase(u.getSalaireBase());
        }
        rattachements.saveAll(anciens);
        if (!anciens.isEmpty()) log.info("Profil par business : {} rattachement(s) repris du compte", anciens.size());
    }
}
