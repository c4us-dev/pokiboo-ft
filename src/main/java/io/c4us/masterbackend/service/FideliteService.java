package io.c4us.masterbackend.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.c4us.masterbackend.DTOs.FideliteDtos.ClientPoints;
import io.c4us.masterbackend.DTOs.FideliteDtos.MonMois;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.exception.ResourceNotFoundException;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.UserStructureRepo;
import io.c4us.masterbackend.DTOs.FideliteDtos.Programme;
import io.c4us.masterbackend.DTOs.FideliteDtos.RistourneVendeur;
import io.c4us.masterbackend.domain.Command;
import io.c4us.masterbackend.domain.Customer;
import io.c4us.masterbackend.domain.ProgrammeFidelite;
import io.c4us.masterbackend.domain.ReglementCommande;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.repo.CommandRepo;
import io.c4us.masterbackend.repo.CustomerRepo;
import io.c4us.masterbackend.repo.ProgrammeFideliteRepo;
import io.c4us.masterbackend.repo.ReglementCommandeRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Programme de fidélité de chaque boutique : ses clients (un même numéro est un client distinct dans
 * chaque boutique), les points qu'ils gagnent et la ristourne de chaque vendeur sur ses ventes.
 * Les réglages sont ceux de la boutique ; ils ne s'appliquent que si son abonnement inclut la fidélité.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class FideliteService {

    private final ProgrammeFideliteRepo programmes;
    private final CustomerRepo clients;
    private final CommandRepo ventes;
    private final StructureRepo structures;
    private final UserStructureRepo membres;
    private final AppUserRepo utilisateurs;
    private final ProfilParBusiness parBusiness;
    private final ReglementCommandeRepo reglements;

    // --- Réglages

    @Transactional(readOnly = true)
    public Programme lire(String structureId) {
        return dto(programme(structureId), inclus(structureId));
    }

    @Transactional
    public Programme enregistrer(String structureId, Programme demande) {
        if (!inclus(structureId)) {
            throw new IllegalStateException("Le programme de fidélité n'est pas inclus dans l'abonnement de ce business.");
        }
        ProgrammeFidelite p = programmes.findById(structureId).orElseGet(() -> new ProgrammeFidelite(structureId));
        String mode = demande.modePoints() == null ? ProgrammeFidelite.POURCENTAGE : demande.modePoints().trim().toUpperCase();
        if (!mode.equals(ProgrammeFidelite.POURCENTAGE) && !mode.equals(ProgrammeFidelite.MONTANT)) {
            throw new IllegalArgumentException("Mode de points inconnu : " + demande.modePoints());
        }
        p.setPointsActifs(demande.pointsActifs());
        p.setModePoints(mode);
        p.setPourcentagePoints(borne(demande.pourcentagePoints(), p.getPourcentagePoints(), 0, 100, "Le pourcentage de points"));
        p.setPointsParTranche(borne(demande.pointsParTranche(), p.getPointsParTranche(), 0, 1_000_000, "Le nombre de points"));
        p.setMontantTranche(borne(demande.montantTranche(), p.getMontantTranche(), 1, 1_000_000_000, "La tranche de montant"));
        p.setMontantMinimum(borne(demande.montantMinimum(), p.getMontantMinimum(), 0, 1_000_000_000, "Le montant minimum"));
        p.setRistourneActive(demande.ristourneActive());
        p.setTauxRistourne(borne(demande.tauxRistourne(), p.getTauxRistourne(), 0, 100, "Le taux de ristourne"));
        if (p.isPointsActifs() && pointsPour(p, 1_000_000) <= 0) {
            throw new IllegalArgumentException("Avec ces réglages, aucun point ne serait jamais donné.");
        }
        p.setModifieLe(LocalDateTime.now());
        return dto(programmes.save(p), true);
    }

    // --- Ventes (appelé par CommandService)

    /** Points gagnés pour {@code montantPaye} ; 0 si le programme est coupé ou hors abonnement. */
    @Transactional(readOnly = true)
    public double points(String structureId, double montantPaye) {
        Optional<ProgrammeFidelite> p = programmes.findById(structureId);
        if (p.isEmpty() || !p.get().isPointsActifs() || !inclus(structureId)) return 0;
        return pointsPour(p.get(), montantPaye);
    }

    static double pointsPour(ProgrammeFidelite p, double montant) {
        if (montant <= 0 || montant < valeur(p.getMontantMinimum())) return 0;
        if (ProgrammeFidelite.MONTANT.equals(p.getModePoints())) {
            double tranche = valeur(p.getMontantTranche());
            return tranche <= 0 ? 0 : Math.floor(montant / tranche) * valeur(p.getPointsParTranche());
        }
        return Math.floor(montant * valeur(p.getPourcentagePoints()) / 100);
    }

    /** Taux de ristourne du vendeur (%) ; 0 si la ristourne est coupée ou hors abonnement. */
    @Transactional(readOnly = true)
    public double tauxRistourne(String structureId) {
        return programmes.findById(structureId)
                .filter(ProgrammeFidelite::isRistourneActive)
                .filter(p -> inclus(structureId))
                .map(p -> valeur(p.getTauxRistourne())).orElse(0.0);
    }

    /**
     * Client de la boutique pour ce numéro, créé s'il n'existe pas : chaque boutique a son propre fichier
     * clients (le même numéro dans une autre boutique est un autre client, avec ses propres points).
     */
    @Transactional
    public Optional<Customer> client(String numero, String nom, String structureId) {
        if (numero == null || numero.isBlank() || structureId == null) return Optional.empty();
        String num = numero.trim();
        Optional<Customer> existant = clients.findAllByNumCustAndCodeStructure(num, structureId).stream()
                .min(Comparator.comparing(Customer::getCreatedDate, Comparator.nullsLast(Comparator.naturalOrder())));
        if (existant.isPresent()) {
            Customer c = existant.get();
            if ((c.getCustomerName() == null || c.getCustomerName().isBlank()) && nom != null && !nom.isBlank()) {
                c.setCustomerName(nom.trim());
            }
            return existant;
        }
        Customer c = new Customer();
        c.setId("CUST-" + UUID.randomUUID());
        c.setNumCust(num);
        c.setCustomerName(nom == null || nom.isBlank() ? num : nom.trim());
        c.setCodeStructure(structureId);
        c.setNombreDePoints(0.0);
        c.setCreatedDate(LocalDateTime.now());
        return Optional.of(clients.save(c));
    }

    /** Ajoute (ou retire, si négatif) des points au client ; le solde ne descend pas sous zéro. */
    @Transactional
    public void crediter(Customer c, double points) {
        if (points == 0) return;
        double solde = valeur(c.getNombreDePoints()) + points;
        c.setNombreDePoints(Math.max(0, solde));
        clients.save(c);
    }

    // --- Consultation

    /** Clients de la boutique, du plus grand nombre de points au plus petit. */
    @Transactional(readOnly = true)
    public List<ClientPoints> clients(String structureId) {
        Map<String, Long> achats = ventes.findByCodeStructure(structureId).stream()
                .filter(v -> !"CANCELLED".equals(v.getStatus()) && v.getCustomerNum() != null)
                .collect(Collectors.groupingBy(v -> v.getCustomerNum().trim(), Collectors.counting()));
        return clients.findByCodeStructureOrderByNombreDePointsDesc(structureId).stream()
                .map(c -> new ClientPoints(c.getId(), c.getCustomerName(), c.getNumCust(), valeur(c.getNombreDePoints()),
                        achats.getOrDefault(c.getNumCust() == null ? "" : c.getNumCust().trim(), 0L)))
                .toList();
    }

    /**
     * Ce qui revient à chaque employé sur la période [du, au] (jours inclus) : ristourne de ses ventes non
     * annulées dans la boutique, plus son salaire de base. Les membres sans vente du mois figurent aussi.
     */
    @Transactional(readOnly = true)
    public List<RistourneVendeur> ristournes(String structureId, LocalDate du, LocalDate au) {
        LocalDate fin = au != null ? au : LocalDate.now();
        LocalDate debut = du != null ? du : fin.withDayOfMonth(1);
        if (debut.isAfter(fin)) throw new IllegalArgumentException("La date de début est après la date de fin.");
        LocalDateTime t0 = debut.atStartOfDay(), t1 = fin.plusDays(1).atStartOfDay();
        Map<String, List<Command>> parVendeur = ventes.ventesValides(structureId, t0, t1)
                .stream()
                .collect(Collectors.groupingBy(v -> Objects.requireNonNullElse(v.getUserId(), ""), LinkedHashMap::new, Collectors.toList()));
        // Ristourne des crédits réglés sur la période (ventes de la période ou d'avant)
        Map<String, Double> desReglements = new HashMap<>();
        for (ReglementCommande r : reglements.reglementsValides(structureId, t0, t1))
            desReglements.merge(Objects.requireNonNullElse(r.getVendeurId(), ""), valeur(r.getRistourne()), Double::sum);
        desReglements.keySet().forEach(id -> parVendeur.putIfAbsent(id, new ArrayList<>()));
        Map<String, AppUser> equipe = new LinkedHashMap<>();
        Map<String, io.c4us.masterbackend.domain.UserStructure> liens = parBusiness.equipe(structureId);
        liens.values().forEach(l -> equipe.put(l.getUser().getId(), l.getUser()));
        List<RistourneVendeur> lignes = new ArrayList<>();
        parVendeur.forEach((userId, liste) -> {
            AppUser u = equipe.remove(userId);
            if (u == null && !userId.isEmpty()) u = utilisateurs.findById(userId).orElse(null);
            String nom = u != null && u.getUserName() != null ? u.getUserName()
                    : liste.stream().map(Command::getUserName).filter(n -> n != null && !n.isBlank())
                            .reduce((x, y) -> y).orElse(userId.isEmpty() ? "Vendeur inconnu" : userId);
            double montant = liste.stream().mapToDouble(v -> valeur(v.getTotalAmount()) + valeur(v.getTotalCredit())).sum();
            double ristourne = francs(liste.stream().mapToDouble(Command::ristourneALaVente).sum()
                    + desReglements.getOrDefault(userId, 0.0));
            // salaire de base dans ce business (un ancien membre n'en a plus)
            Double salaire = liens.containsKey(userId) ? parBusiness.salaire(liens.get(userId))
                    : u != null && parBusiness.sansBusiness(userId) ? u.getSalaireBase() : null;
            lignes.add(new RistourneVendeur(userId.isEmpty() ? null : userId, nom, liste.size(), montant, ristourne,
                    salaire, arrondi(valeur(salaire) + ristourne)));
        });
        // membres de l'équipe sans vente sur la période (hors propriétaire, qui n'a pas de salaire)
        equipe.values().stream()
                .filter(u -> !ProfilService.PROPRIETAIRE.equalsIgnoreCase(String.valueOf(parBusiness.profil(liens.get(u.getId())))))
                .filter(u -> !Boolean.TRUE.equals(u.getDeleted()))
                .forEach(u -> {
                    Double salaire = parBusiness.salaire(liens.get(u.getId()));
                    lignes.add(new RistourneVendeur(u.getId(), u.getUserName(), 0, 0, 0, salaire, valeur(salaire)));
                });
        lignes.sort(Comparator.comparingDouble(RistourneVendeur::totalAVerser).reversed()
                .thenComparing(RistourneVendeur::userName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
        return lignes;
    }

    /**
     * Mois d'un utilisateur ({@code mois} au format AAAA-MM, mois en cours par défaut), toutes boutiques.
     * {@code business} : son profil et son salaire dans ce business ; sinon son profil de compte et la somme
     * de ses salaires dans tous ses business.
     */
    @Transactional(readOnly = true)
    public MonMois monMois(String userId, YearMonth mois, String business) {
        AppUser u = utilisateurs.findById(userId).orElseThrow(() -> new ResourceNotFoundException("Utilisateur introuvable."));
        YearMonth m = mois != null ? mois : YearMonth.now();
        LocalDateTime t0 = m.atDay(1).atStartOfDay(), t1 = m.plusMonths(1).atDay(1).atStartOfDay();
        List<Command> liste = ventes.ventesDuVendeur(userId, t0, t1);
        double montant = liste.stream().mapToDouble(v -> valeur(v.getTotalAmount()) + valeur(v.getTotalCredit())).sum();
        double ristourne = francs(liste.stream().mapToDouble(Command::ristourneALaVente).sum()
                + reglements.reglementsDuVendeur(userId, t0, t1).stream().mapToDouble(r -> valeur(r.getRistourne())).sum());
        String profil = u.getUserProfile();
        Double salaire;
        java.util.Optional<io.c4us.masterbackend.domain.UserStructure> ici = parBusiness.lienEnVigueur(userId, business);
        if (ici.isPresent()) {
            profil = parBusiness.profil(ici.get());
            salaire = parBusiness.salaire(ici.get());
        } else {
            List<Double> salaires = membres.findByUser_Id(userId).stream().filter(io.c4us.masterbackend.domain.UserStructure::enVigueur)
                    .map(parBusiness::salaire).filter(Objects::nonNull).toList();
            salaire = salaires.isEmpty() ? (parBusiness.sansBusiness(userId) ? u.getSalaireBase() : null)
                    : arrondi(salaires.stream().mapToDouble(Double::doubleValue).sum());
        }
        return new MonMois(u.getId(), u.getUserName(), profil, m.toString(), liste.size(), montant, ristourne,
                salaire, arrondi(valeur(salaire) + ristourne), u.getUserPhoto());
    }

    private static double arrondi(double d) {
        return Math.round(d * 100) / 100.0;
    }

    /**
     * Ristourne du mois en francs entiers (le franc CFA n'a pas de centimes) : 95,60 F devient 96 F.
     * Sans cela, l'écran affichait 96 F mais refusait de payer plus de 95,60 F, et 0,60 F restait dû.
     */
    static double francs(double d) {
        return Math.round(d);
    }

    // --- Outils

    private ProgrammeFidelite programme(String structureId) {
        return programmes.findById(structureId).orElseGet(() -> new ProgrammeFidelite(structureId));
    }

    /** L'abonnement de la boutique inclut-il la fidélité ? */
    private boolean inclus(String structureId) {
        if (structureId == null) return false;
        Optional<Structure> s = structures.findById(structureId);
        if (s.isEmpty()) s = structures.findByCodeStructure(structureId).stream().findFirst();
        return s.map(Structure::getLoyaltyAccess).map(Boolean.TRUE::equals).orElse(false);
    }

    private static Programme dto(ProgrammeFidelite p, boolean inclus) {
        return new Programme(p.isPointsActifs(), p.getModePoints(), p.getPourcentagePoints(), p.getPointsParTranche(),
                p.getMontantTranche(), p.getMontantMinimum(), p.isRistourneActive(), p.getTauxRistourne(), inclus);
    }

    private static double borne(Double v, Double defaut, double min, double max, String quoi) {
        double x = v != null ? v : valeur(defaut);
        if (Double.isNaN(x) || x < min || x > max) {
            throw new IllegalArgumentException(quoi + " doit être compris entre " + fmt(min) + " et " + fmt(max) + ".");
        }
        return x;
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.format("%,.0f", d).replace(',', ' ') : String.valueOf(d);
    }

    static double valeur(Double d) {
        return d == null ? 0 : d;
    }

}
