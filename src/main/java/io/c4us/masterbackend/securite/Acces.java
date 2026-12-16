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
    private final io.c4us.masterbackend.service.ProfilParBusiness parBusiness;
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
            exigerDroit(moi, business, unDe);
        });
    }

    /**
     * L'appelant a ce droit par le profil de son compte (sans jeton : oui, comportement d'avant). Pour une
     * action hors de tout business (créer un business) ; dans un business, voir {@link #peutDans}.
     */
    public boolean peut(Fonctionnalite f) {
        return Appelant.id().map(moi -> droitsDuCompte(moi).contains(f.name())).orElse(true);
    }

    /** L'appelant a ce droit dans ce business, par son profil dans le business (sans jeton : oui). */
    public boolean peutDans(String business, Fonctionnalite f) {
        return Appelant.id().map(moi -> parBusiness.peut(moi, business, f)).orElse(true);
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
                        + "Pour le renouveler, " + io.c4us.masterbackend.service.Limites.CONTACT + ".");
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
            throw new ForbiddenException(OFFRE_NON_INCLUSE, horsOffre(s, unDe[0]));
        }
        Appelant.id().ifPresent(moi -> exigerDroit(moi, business, offertes));
    }

    /** L'offre du business inclut cette fonctionnalité (et abonnement en cours), sans regarder le profil. */
    public void offre(String business, Fonctionnalite f) {
        abonnement(business);
        trouver(business).ifPresent(s -> {
            if (!DroitsOffre.inclut(s, f)) {
                throw new ForbiddenException(OFFRE_NON_INCLUSE, horsOffre(s, f));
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
            Set<String> communs = businessCommuns(moi, userId);
            if (communs.isEmpty()) throw new ForbiddenException(HORS_BUSINESS);
            if (communs.stream().noneMatch(b -> aUnDroit(moi, b, unDe))) throw refus(unDe);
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
            if (businessCommuns(moi, userId).stream().anyMatch(b -> parBusiness.estProprietaire(userId, b))) {
                throw new ForbiddenException(PROPRIETAIRE_INTOUCHABLE);
            }
        });
    }

    /**
     * Gérer un membre dans ce business : droit Gérer l'équipe dans le business, la personne en fait partie
     * et n'en est pas le propriétaire. Un business ne touche qu'à son propre rattachement.
     */
    public void gererMembre(String userId, String business) {
        Appelant.id().ifPresent(moi -> {
            if (moi.equals(userId)) return;
            droit(business, Fonctionnalite.EQUIPE);
            if (parBusiness.lien(userId, business).filter(l -> !l.isDeleted()).isEmpty()) {
                throw new ForbiddenException("Cette personne ne fait pas partie de ce business.");
            }
            if (parBusiness.estProprietaire(userId, business)) throw new ForbiddenException(PROPRIETAIRE_INTOUCHABLE);
        });
    }

    /**
     * Business où l'appelant peut gérer cette personne (droit Gérer l'équipe, elle n'en est pas propriétaire) ;
     * sans jeton : tous ses business (comportement d'avant).
     */
    public Set<String> businessOuGerer(String userId) {
        return Appelant.id()
                .map(moi -> nonRetires(userId).stream().filter(businessDe(moi)::contains)
                        .filter(b -> parBusiness.peut(moi, b, Fonctionnalite.EQUIPE))
                        .filter(b -> !parBusiness.estProprietaire(userId, b))
                        .collect(Collectors.toSet()))
                .orElseGet(() -> nonRetires(userId));
    }

    /** Business de la personne, y compris ceux où elle est désactivée (pas ceux d'où elle a été retirée). */
    private Set<String> nonRetires(String userId) {
        return rattachements.findByUser_Id(userId).stream()
                .filter(us -> !us.isDeleted() && us.getStructure() != null)
                .map(us -> us.getStructure().getIdStructure()).collect(Collectors.toSet());
    }

    /** La personne fait-elle partie d'un business que l'appelant ne gère pas ? (sans jeton : non) */
    public boolean aussiAilleurs(String userId) {
        if (Appelant.id().isEmpty()) return false;
        Set<String> geres = businessOuGerer(userId);
        return nonRetires(userId).stream().anyMatch(b -> !geres.contains(b));
    }

    private static final String PROPRIETAIRE_INTOUCHABLE = "Le compte du propriétaire ne peut pas être modifié par un membre.";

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
        if (parBusiness.lienEnVigueur(moi, business).isEmpty()) throw new ForbiddenException(HORS_BUSINESS);
    }

    /** Un des droits, par le profil de l'appelant dans ce business. */
    private void exigerDroit(String moi, String business, Fonctionnalite... unDe) {
        if (unDe.length == 0) return;
        if (!aUnDroit(moi, business, unDe)) throw refus(unDe);
    }

    private boolean aUnDroit(String moi, String business, Fonctionnalite... unDe) {
        if (unDe.length == 0) return true;
        Set<String> miens = parBusiness.droits(moi, business);
        return Arrays.stream(unDe).anyMatch(f -> miens.contains(f.name()));
    }

    private static ForbiddenException refus(Fonctionnalite... unDe) {
        return new ForbiddenException("Votre profil ne donne pas accès à « " + unDe[0].getLibelle()
                + " » dans ce business. Demandez à la personne qui gère l'équipe de vous donner ce droit.");
    }

    private static String horsOffre(Structure s, Fonctionnalite f) {
        String plan = s.getPlanStructure() == null || s.getPlanStructure().isBlank() ? "" : s.getPlanStructure() + " ";
        return "L'offre " + plan + "de « " + s.getNomStructure() + " » n'inclut pas « " + f.getLibelle()
                + " ». Pour l'ajouter, passez à une offre supérieure : " + io.c4us.masterbackend.service.Limites.CONTACT + ".";
    }

    private Set<String> droitsDuCompte(String moi) {
        String profil = utilisateurs.findById(moi).map(AppUser::getUserProfile).orElse(null);
        return Set.copyOf(profils.droitsDe(profil).fonctionnalites());
    }

    /** Business où les deux personnes sont rattachées (rattachements en vigueur). */
    private Set<String> businessCommuns(String a, String b) {
        Set<String> deA = businessDe(a);
        return businessDe(b).stream().filter(deA::contains).collect(Collectors.toSet());
    }

    private boolean partagentUnBusiness(String a, String b) {
        return !businessCommuns(a, b).isEmpty();
    }

    private Set<String> businessDe(String userId) {
        List<UserStructure> liens = rattachements.findByUser_Id(userId);
        return liens.stream().filter(us -> us.enVigueur() && us.getStructure() != null)
                .map(us -> us.getStructure().getIdStructure()).collect(Collectors.toSet());
    }
}
