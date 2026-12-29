package io.c4us.masterbackend.service;

import static io.c4us.masterbackend.service.PaieService.arrondi;
import static io.c4us.masterbackend.service.PaieService.valeur;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.c4us.masterbackend.DTOs.PaieDtos.AVerifier;
import io.c4us.masterbackend.DTOs.PaieDtos.Jour;
import io.c4us.masterbackend.DTOs.PaieDtos.LignePaie;
import io.c4us.masterbackend.DTOs.PaieDtos.Membre;
import io.c4us.masterbackend.DTOs.PaieDtos.NonReglee;
import io.c4us.masterbackend.DTOs.PaieDtos.PaieDuMois;
import io.c4us.masterbackend.DTOs.PaieDtos.Produit;
import io.c4us.masterbackend.DTOs.PaieDtos.StockBas;
import io.c4us.masterbackend.DTOs.PaieDtos.TableauDeBord;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Command;
import io.c4us.masterbackend.domain.ReglementCommande;
import io.c4us.masterbackend.repo.ReglementCommandeRepo;
import io.c4us.masterbackend.domain.CommandLine;
import io.c4us.masterbackend.domain.Depense;
import io.c4us.masterbackend.domain.PaiementSalaire;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.CommandRepo;
import io.c4us.masterbackend.repo.DepenseRepo;
import io.c4us.masterbackend.repo.PaiementSalaireRepo;
import io.c4us.masterbackend.repo.ProductRepo;
import io.c4us.masterbackend.repo.UserStructureRepo;
import lombok.RequiredArgsConstructor;

/**
 * Tableau de bord d'une boutique sur une période : ventes, encaissements, commandes non réglées, dépenses,
 * paie (salaires et ristournes), équipe (ventes, encaissements, validations par QR) et points à vérifier.
 * Calculé ici pour que le web et le mobile affichent les mêmes chiffres.
 */
@Service
@RequiredArgsConstructor
public class TableauDeBordService {

    private static final int JOURS_MAX = 366;
    /** Commande non réglée depuis plus longtemps : signalée en retard. */
    public static final int RETARD_JOURS = 7;

    private final CommandRepo commandes;
    private final DepenseRepo depenses;
    private final PaiementSalaireRepo paiements;
    private final ProductRepo produits;
    private final UserStructureRepo membres;
    private final AppUserRepo utilisateurs;
    private final PaieService paie;
    private final ProfilParBusiness parBusiness;
    private final ReglementCommandeRepo reglements;

    @Transactional(readOnly = true)
    public TableauDeBord calculer(String structureId, LocalDate du, LocalDate au) {
        LocalDate fin = au != null ? au : LocalDate.now();
        LocalDate debut = du != null ? du : fin.withDayOfMonth(1);
        if (debut.isAfter(fin)) throw new IllegalArgumentException("La date de début est après la date de fin.");
        if (ChronoUnit.DAYS.between(debut, fin) > JOURS_MAX) throw new IllegalArgumentException("Choisissez une période d'un an au plus.");
        LocalDateTime t0 = debut.atStartOfDay(), t1 = fin.plusDays(1).atStartOfDay();

        List<Command> periode = commandes.ventesDeLaPeriode(structureId, t0, t1);
        List<Command> valides = periode.stream().filter(c -> !"CANCELLED".equals(c.getStatus())).toList();
        List<Command> annulees = periode.stream().filter(c -> "CANCELLED".equals(c.getStatus())).toList();

        double ventes = somme(valides, c -> valeur(c.getTotalAmount()) + valeur(c.getTotalCredit()));
        double encaisse = somme(valides, c -> valeur(c.getTotalAmount()));
        double nonRegle = somme(valides, c -> valeur(c.getTotalCredit()));

        // Dépenses de la période : hors salaires (comptés à part, une seule fois)
        List<Depense> deps = depenses.findByCodeStructure(structureId).stream()
                .filter(d -> d.getDateDepense() != null)
                .filter(d -> { LocalDate j = d.getDateDepense().toLocalDate(); return !j.isBefore(debut) && !j.isAfter(fin); })
                .toList();
        double depensesHorsSalaires = deps.stream().filter(d -> !PaieService.CATEGORIE_SALAIRES.equals(d.getCategorie()))
                .mapToDouble(d -> montant(d.getAmount())).sum();
        List<PaiementSalaire> verses = paiements.findByStructureIdAndDatePaiementGreaterThanEqualAndDatePaiementLessThan(structureId, t0, t1);
        double salairesVerses = verses.stream().mapToDouble(p -> valeur(p.getMontant())).sum();

        // Paie du mois de fin de période
        YearMonth moisPaie = YearMonth.from(fin).isAfter(YearMonth.now()) ? YearMonth.now() : YearMonth.from(fin);
        PaieDuMois p = paie.mois(structureId, moisPaie);
        Map<String, LignePaie> paieParEmploye = new HashMap<>();
        p.employes().forEach(l -> paieParEmploye.put(l.userId(), l));

        return new TableauDeBord(debut.toString(), fin.toString(), moisPaie.toString(),
                valides.size(), arrondi(ventes), arrondi(encaisse), arrondi(nonRegle), arrondi(depensesHorsSalaires),
                arrondi(salairesVerses), p.totalDu(), p.totalReste(),
                arrondi(encaisse - depensesHorsSalaires - salairesVerses),
                valides.isEmpty() ? 0 : arrondi(ventes / valides.size()),
                evolution(valides, deps, verses, debut, fin),
                modes(valides),
                equipe(structureId, valides, paieParEmploye, reglements.reglementsValides(structureId, t0, t1)),
                nonReglees(structureId),
                arrondi(commandes.nonReglees(structureId).stream().mapToDouble(c -> valeur(c.getTotalCredit())).sum()),
                topProduits(valides),
                new AVerifier(valides.stream().filter(c -> Boolean.TRUE.equals(c.getValidationSignalee())).count(),
                        annulees.size(), arrondi(somme(annulees, c -> valeur(c.getTotalAmount()) + valeur(c.getTotalCredit()))),
                        stockBas(structureId)));
    }

    /** Ventes et dépenses (salaires compris) par jour, ou par mois au-delà de deux mois. */
    private static List<Jour> evolution(List<Command> ventes, List<Depense> deps, List<PaiementSalaire> verses, LocalDate debut, LocalDate fin) {
        boolean parMois = ChronoUnit.DAYS.between(debut, fin) > 62;
        TreeMap<String, double[]> serie = new TreeMap<>();
        for (LocalDate j = debut; !j.isAfter(fin); j = j.plusDays(1)) serie.putIfAbsent(cle(j, parMois), new double[2]);
        for (Command c : ventes) {
            if (c.getOrderDate() == null) continue;
            double[] v = serie.get(cle(c.getOrderDate().toLocalDate(), parMois));
            if (v != null) v[0] += valeur(c.getTotalAmount()) + valeur(c.getTotalCredit());
        }
        for (Depense d : deps) {
            if (PaieService.CATEGORIE_SALAIRES.equals(d.getCategorie())) continue;
            double[] v = serie.get(cle(d.getDateDepense().toLocalDate(), parMois));
            if (v != null) v[1] += montant(d.getAmount());
        }
        for (PaiementSalaire s : verses) {
            double[] v = serie.get(cle(s.getDatePaiement().toLocalDate(), parMois));
            if (v != null) v[1] += valeur(s.getMontant());
        }
        List<Jour> r = new ArrayList<>();
        serie.forEach((k, v) -> r.add(new Jour(k, arrondi(v[0]), arrondi(v[1]))));
        return r;
    }

    private static String cle(LocalDate j, boolean parMois) {
        return parMois ? YearMonth.from(j).toString() : j.toString();
    }

    /** Montants encaissés par mode de paiement (ventes payées et règlements de commandes). */
    private static Map<String, Double> modes(List<Command> ventes) {
        Map<String, Double> m = new LinkedHashMap<>();
        ventes.stream().filter(c -> valeur(c.getTotalAmount()) > 0).forEach(c -> {
            String mode = c.getPaymentMethod() == null || c.getPaymentMethod().isBlank() || "PENDING".equals(c.getPaymentMethod())
                    ? "Autre" : c.getPaymentMethod();
            m.merge(mode, valeur(c.getTotalAmount()), Double::sum);
        });
        Map<String, Double> trie = new LinkedHashMap<>();
        m.entrySet().stream().sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .forEach(e -> trie.put(e.getKey(), arrondi(e.getValue())));
        return trie;
    }

    private List<Membre> equipe(String structureId, List<Command> ventes, Map<String, LignePaie> paieParEmploye,
                                List<ReglementCommande> reglementsPeriode) {
        // Ristourne des crédits réglés sur la période, par vendeur
        Map<String, Double> desReglements = new HashMap<>();
        reglementsPeriode.stream().filter(x -> x.getVendeurId() != null)
                .forEach(x -> desReglements.merge(x.getVendeurId(), valeur(x.getRistourne()), Double::sum));
        Map<String, AppUser> users = new LinkedHashMap<>();
        Map<String, io.c4us.masterbackend.domain.UserStructure> liens = parBusiness.equipe(structureId);
        liens.values().stream().map(io.c4us.masterbackend.domain.UserStructure::getUser).filter(Objects::nonNull)
                .filter(u -> !Boolean.TRUE.equals(u.getDeleted())).forEach(u -> users.put(u.getId(), u));
        java.util.stream.Stream.concat(ventes.stream().map(Command::getUserId), desReglements.keySet().stream())
                .filter(Objects::nonNull).filter(id -> !users.containsKey(id)).distinct()
                .forEach(id -> utilisateurs.findById(id).ifPresent(u -> users.put(id, u)));
        List<Command> enAttente = commandes.nonReglees(structureId);
        List<Membre> r = new ArrayList<>();
        for (AppUser u : users.values()) {
            String id = u.getId();
            List<Command> siennes = ventes.stream().filter(c -> id.equals(c.getUserId())).toList();
            // encaissé : ventes payées à la caisse par lui, et commandes qu'il a réglées (lui-même ou par son QR)
            double encaisse = ventes.stream().filter(c -> id.equals(c.getReglePar() != null ? c.getReglePar() : c.getUserId()))
                    .mapToDouble(c -> valeur(c.getTotalAmount())).sum();
            List<Command> sesNonReglees = enAttente.stream().filter(c -> id.equals(c.getUserId())).toList();
            LignePaie lp = paieParEmploye.get(id);
            io.c4us.masterbackend.domain.UserStructure lien = liens.get(id);
            r.add(new Membre(id, u.getUserName(), lien != null ? parBusiness.profil(lien) : u.getUserProfile(), siennes.size(),
                    arrondi(somme(siennes, c -> valeur(c.getTotalAmount()) + valeur(c.getTotalCredit()))),
                    arrondi(somme(siennes, Command::ristourneALaVente) + desReglements.getOrDefault(id, 0.0)), arrondi(encaisse),
                    siennes.stream().filter(c -> Boolean.TRUE.equals(c.getValideParQr())).count(),
                    sesNonReglees.size(), arrondi(somme(sesNonReglees, c -> valeur(c.getTotalCredit()))),
                    lien != null ? parBusiness.salaire(lien) : null, lp == null ? 0 : lp.totalDu(), lp == null ? 0 : lp.verse(), lp == null ? 0 : lp.reste()));
        }
        r.sort(Comparator.comparingDouble(Membre::montantVentes).reversed()
                .thenComparing(Membre::userName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
        return r;
    }

    private List<NonReglee> nonReglees(String structureId) {
        LocalDate aujourdhui = LocalDate.now(ZoneId.systemDefault());
        return commandes.nonReglees(structureId).stream().limit(20).map(c -> new NonReglee(c.getId(),
                c.getCustomerName() == null || c.getCustomerName().isBlank() ? "Client" : c.getCustomerName(),
                c.getUserName(), arrondi(valeur(c.getTotalCredit())), c.getOrderDate(),
                c.getOrderDate() == null ? 0 : ChronoUnit.DAYS.between(c.getOrderDate().toLocalDate(), aujourdhui))).toList();
    }

    private static List<Produit> topProduits(List<Command> ventes) {
        Map<String, double[]> m = new HashMap<>();
        for (Command c : ventes) {
            if (c.getItems() == null) continue;
            for (CommandLine l : c.getItems()) {
                String nom = l.getProductName() == null ? "Article" : l.getProductName();
                double[] v = m.computeIfAbsent(nom, k -> new double[2]);
                v[0] += l.getQuantity();
                v[1] += l.getQuantity() * l.getUnitPrice();
            }
        }
        return m.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue()[1], a.getValue()[1])).limit(5)
                .map(e -> new Produit(e.getKey(), e.getValue()[0], arrondi(e.getValue()[1]))).toList();
    }

    private List<StockBas> stockBas(String structureId) {
        return produits.findByLowStockAndStructure(structureId).stream()
                .filter(p -> p.isActive())
                .sorted(Comparator.comparingDouble(p -> valeur(p.getProductQte()) - valeur(p.getStockAlert())))
                .limit(10)
                .map(p -> new StockBas(p.getId(), p.getProductName(), valeur(p.getProductQte()), valeur(p.getStockAlert()))).toList();
    }

    private static double somme(List<Command> l, java.util.function.ToDoubleFunction<Command> f) {
        return l.stream().mapToDouble(f).sum();
    }

    private static double montant(String s) {
        try {
            return s == null ? 0 : Double.parseDouble(s.trim().replace(',', '.').replace(" ", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
