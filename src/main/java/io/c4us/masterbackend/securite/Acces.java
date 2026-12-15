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

import java.time.LocalDateTime;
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

    // ------------------------------------------------------------------ offre et abonnement

    public static final String ABONNEMENT_EXPIRE = "ABONNEMENT_EXPIRE";
    public static final String OFFRE_NON_INCLUSE = "OFFRE_NON_INCLUSE";

    /**
     * Fin de l'accès : fin d'abonnement + période de grâce (en jours) ; vide si l'abonnement n'a pas de fin.
     * Une offre gratuite (coût 0, copié de l'offre) n'expire pas, comme dans l'application mobile.
     */
    public static Optional<LocalDateTime> finAcces(Structure s) {
        if (s == null || s.getEndSub() == null || s.getCout() <= 0) return Optional.empty();
        int grace = s.getGracePeriode() == null ? 0 : Math.max(0, s.getGracePeriode());
        return Optional.of(s.getEndSub().plusDays(grace));
    }

    public static boolean expire(Structure s, LocalDateTime quand) {
        return finAcces(s).map(quand::isAfter).orElse(false);
    }


    /**
     * Abonnement en cours (période de grâce comprise). Expiré, il ne reste que les catégories et les produits :
     * ni vente, ni consultation des ventes, ni gestion. Vérifié avec ou sans jeton (règle commerciale).
     */
    public void abonnement(String business) {
        abonnementAu(business, LocalDateTime.now());
    }

    /** Idem pour une action datée (vente faite hors connexion avant l'expiration, envoyée après). */
    public void abonnementAu(String business, LocalDateTime quand) {
        trouver(business).ifPresent(s -> {
            if (expire(s, quand)) {
                throw new ForbiddenException(ABONNEMENT_EXPIRE, "L'abonnement de « " + s.getNomStructure()
                        + " » a expiré : seuls les catégories et les produits restent accessibles. "
                        + "Contactez Pokiboo pour le renouveler.");
            }
        });
    }

    /**
     * Règle d'une fonctionnalité vendue selon l'offre, pour l'appelant dans un business :
     * <ol>
     *   <li>membre du business, abonnement en cours ;</li>
     *   <li>l'offre du business inclut au moins une des fonctionnalités (sinon OFFRE_NON_INCLUSE,
     *       même si le profil l'a cochée) ;</li>
     *   <li>parmi celles que l'offre inclut, le profil de l'appelant en a au moins une.</li>
     * </ol>
     * L'offre est vérifiée avec ou sans jeton (règle commerciale) ; le profil, avec jeton.
     */
    public void fonctionnalite(String business, Fonctionnalite... unDe) {
        membre(business);
        abonnement(business);
        Fonctionnalite[] offertes = trouver(business)
                .map(s -> Arrays.stream(unDe).filter(f -> DroitsOffre.inclut(s, f)).toArray(Fonctionnalite[]::new))
                .orElse(unDe);
        if (offertes.length == 0) {
            Structure s = trouver(business).orElseThrow();
            throw new ForbiddenException(OFFRE_NON_INCLUSE, "L'offre " + (s.getPlanStructure() == null ? "" : s.getPlanStructure() + " ")
                    + "de ce business n'inclut pas « " + unDe[0].getLibelle() + " ».");
        }
        Appelant.id().ifPresent(moi -> exigerDroit(moi, offertes));
    }

    /** L'offre du business inclut cette fonctionnalité (et abonnement en cours), sans regarder le profil. */
    public void offre(String business, Fonctionnalite f) {
        abonnement(business);
        trouver(business).ifPresent(s -> {
            if (!DroitsOffre.inclut(s, f)) {
                throw new ForbiddenException(OFFRE_NON_INCLUSE, "L'offre " + (s.getPlanStructure() == null ? "" : s.getPlanStructure() + " ")
                        + "de ce business n'inclut pas « " + f.getLibelle() + " ».");
            }
        });
    }

    /** Abonnement du business d'une donnée désignée par son identifiant (vente, client, dépense, paiement). */
    public void abonnementDeCommande(String id) { if (id != null) commandes.findById(id).ifPresent(c -> abonnement(c.getCodeStructure())); }
    public void abonnementDeClient(String id) { if (id != null) clients.findById(id).ifPresent(c -> abonnement(c.getCodeStructure())); }
    public void abonnementDeDepense(Long id) { if (id != null) depenses.findById(id).ifPresent(d -> abonnement(d.getCodeStructure())); }
    public void abonnementDePaiement(String id) { if (id != null) paiements.findById(id).ifPresent(p -> abonnement(p.getStructureId())); }

    private Optional<Structure> trouver(String business) {
        if (business == null || business.isBlank()) return Optional.empty();
        return structures.findById(business).or(() -> structures.findFirstByCodeStructure(business));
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
