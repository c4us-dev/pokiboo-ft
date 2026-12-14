package io.c4us.masterbackend.securite;

import io.c4us.masterbackend.constant.Fonctionnalite;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.UserStructure;
import io.c4us.masterbackend.exception.ForbiddenException;
import io.c4us.masterbackend.repo.*;
import io.c4us.masterbackend.service.ProfilService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Contrôle d'accès des routes Pokiboo, côté serveur :
 * <ul>
 *   <li>la personne connectée doit être membre du business concerné (rattachement actif) ;</li>
 *   <li>pour une action réservée, son profil doit avoir le droit correspondant (mêmes cases que dans Profils).</li>
 * </ul>
 * Sans jeton (anciennes applications, mode transition), rien n'est vérifié ici : le filtre de jeton
 * décide. En mode strict, toute requête non publique porte un jeton, donc tout est vérifié.
 *
 * <p>Un business peut être désigné par son identifiant ou par son code : les colonnes et routes
 * nommées « codeStructure » contiennent en pratique l'identifiant.
 */
@Component
@RequiredArgsConstructor
public class Acces {

    private final AppUserRepo utilisateurs;
    private final UserStructureRepo rattachements;
    private final StructureRepo structures;
    private final ProfilService profils;
    private final ProductRepo produits;
    private final CategoryRepo categories;
    private final CommandRepo commandes;
    private final CustomerRepo clients;
    private final DepenseRepo depenses;
    private final PaiementSalaireRepo paiements;

    private static final String HORS_BUSINESS = "Vous n'avez pas accès à ce business.";

    // ------------------------------------------------------------------ business

    /** Membre du business (identifiant ou code). */
    public void membre(String business) {
        Appelant.id().ifPresent(moi -> exigerMembre(moi, business));
    }

    /** Membre du business et au moins un des droits donnés. */
    public void droit(String business, Fonctionnalite... unDe) {
        Appelant.id().ifPresent(moi -> {
            exigerMembre(moi, business);
            exigerDroit(moi, unDe);
        });
    }

    /** L'appelant a ce droit (sans jeton : oui, comportement d'avant). */
    public boolean peut(Fonctionnalite f) {
        return Appelant.id().map(moi -> droitsDe(moi).contains(f.name())).orElse(true);
    }

    /** Route sans usage légitime pour une application (liste de toutes les données, route retirée). */
    public void interdit() {
        if (Appelant.id().isPresent()) throw new ForbiddenException("Action non autorisée.");
    }

    /** Business dont l'appelant est membre (identifiants) ; vide sans jeton. */
    public Set<String> mesBusiness() {
        return Appelant.id().map(this::businessDe).orElse(Set.of());
    }

    // ------------------------------------------------------------------ personnes

    /** La personne elle-même, ou un membre ayant un des droits dans un business qu'ils partagent. */
    public void soiMemeOu(String userId, Fonctionnalite... unDe) {
        Appelant.id().ifPresent(moi -> {
            if (moi.equals(userId)) return;
            exigerDroit(moi, unDe);
            if (!partagentUnBusiness(moi, userId)) throw new ForbiddenException(HORS_BUSINESS);
        });
    }

    /** La personne elle-même ou un collègue d'un même business. */
    public void collegue(String userId) {
        Appelant.id().ifPresent(moi -> {
            if (!moi.equals(userId) && !partagentUnBusiness(moi, userId)) throw new ForbiddenException(HORS_BUSINESS);
        });
    }

    /**
     * Gérer un membre de l'équipe (modifier, activer, désactiver, supprimer) : droit Gérer l'équipe dans un
     * business partagé, et jamais le compte du propriétaire (sauf soi-même).
     */
    public void gererMembre(String userId) {
        Appelant.id().ifPresent(moi -> {
            if (moi.equals(userId)) return;
            soiMemeOu(userId, Fonctionnalite.EQUIPE);
            utilisateurs.findById(userId).ifPresent(u -> {
                if (profils.estProprietaire(u.getUserProfile())) {
                    throw new ForbiddenException("Le compte du propriétaire ne peut pas être modifié par un membre.");
                }
            });
        });
    }

    // ------------------------------------------------------------------ données d'un business

    public void produit(String id, Fonctionnalite... unDe) {
        surEntite(id, produits::findById, p -> p.getCodeStructure(), unDe);
    }

    public void categorie(String id, Fonctionnalite... unDe) {
        surEntite(id, categories::findById, c -> c.getCodeStructure(), unDe);
    }

    public void commande(String id, Fonctionnalite... unDe) {
        surEntite(id, commandes::findById, c -> c.getCodeStructure(), unDe);
    }

    public void client(String id, Fonctionnalite... unDe) {
        surEntite(id, clients::findById, c -> c.getCodeStructure(), unDe);
    }

    public void depense(Long id, Fonctionnalite... unDe) {
        surEntite(id, depenses::findById, d -> d.getCodeStructure(), unDe);
    }

    public void paiement(String id, Fonctionnalite... unDe) {
        surEntite(id, paiements::findById, p -> p.getStructureId(), unDe);
    }

    // ------------------------------------------------------------------ interne

    /** Donnée introuvable : on laisse la route répondre comme avant (404 ou vide). */
    private <K, T> void surEntite(K id, Function<K, Optional<T>> trouver, Function<T, String> business,
                                  Fonctionnalite... unDe) {
        if (Appelant.id().isEmpty() || id == null) return;
        trouver.apply(id).ifPresent(e -> {
            if (unDe.length == 0) membre(business.apply(e));
            else droit(business.apply(e), unDe);
        });
    }

    private void exigerMembre(String moi, String business) {
        if (business == null || business.isBlank()) throw new ForbiddenException(HORS_BUSINESS);
        Optional<String> id = structures.findById(business).map(Structure::getIdStructure)
                .or(() -> structures.findFirstByCodeStructure(business).map(Structure::getIdStructure));
        boolean membre = id.flatMap(s -> rattachements.findByUser_IdAndStructure_IdStructure(moi, s))
                .filter(us -> !us.isDeleted()).isPresent();
        if (!membre) throw new ForbiddenException(HORS_BUSINESS);
    }

    private void exigerDroit(String moi, Fonctionnalite... unDe) {
        if (unDe.length == 0) return;
        Set<String> miens = droitsDe(moi);
        if (Arrays.stream(unDe).noneMatch(f -> miens.contains(f.name()))) {
            throw new ForbiddenException("Votre profil n'a pas le droit « " + unDe[0].getLibelle() + " ».");
        }
    }

    private Set<String> droitsDe(String moi) {
        String profil = utilisateurs.findById(moi).map(AppUser::getUserProfile).orElse(null);
        return Set.copyOf(profils.droitsDe(profil).fonctionnalites());
    }

    private boolean partagentUnBusiness(String a, String b) {
        Set<String> deA = businessDe(a);
        return businessDe(b).stream().anyMatch(deA::contains);
    }

    private Set<String> businessDe(String userId) {
        List<UserStructure> liens = rattachements.findByUser_Id(userId);
        return liens.stream().filter(us -> !us.isDeleted() && us.getStructure() != null)
                .map(us -> us.getStructure().getIdStructure()).collect(Collectors.toSet());
    }
}
