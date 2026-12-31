package io.c4us.masterbackend.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.c4us.masterbackend.DTOs.FideliteDtos.RistourneVendeur;
import io.c4us.masterbackend.DTOs.PaieDtos.LignePaie;
import io.c4us.masterbackend.DTOs.PaieDtos.MaPaie;
import io.c4us.masterbackend.DTOs.PaieDtos.PaieDuMois;
import io.c4us.masterbackend.DTOs.PaieDtos.Paiement;
import io.c4us.masterbackend.DTOs.PaieDtos.PaiementRequest;
import io.c4us.masterbackend.constant.Fonctionnalite;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Depense;
import io.c4us.masterbackend.domain.PaiementSalaire;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.DepenseRepo;
import io.c4us.masterbackend.repo.PaiementSalaireRepo;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;

/**
 * Paie des employés d'une boutique : pour chaque mois, salaire de base + ristourne des ventes, moins le
 * trop-perçu du mois précédent (vente annulée après le paiement de sa ristourne). Paiement en une ou
 * plusieurs fois (avances) ; chaque paiement crée une dépense « Salaires ».
 */
@Service
@RequiredArgsConstructor
public class PaieService {

    public static final String CATEGORIE_SALAIRES = "SALAIRES";
    public static final String A_PAYER = "A_PAYER", PARTIEL = "PARTIEL", PAYE = "PAYE", RIEN = "RIEN";
    /** Au-delà, un trop-perçu n'est plus reporté (borne de calcul). */
    private static final int REPORT_MAX_MOIS = 12;

    private final PaiementSalaireRepo paiements;
    private final FideliteService fidelite;
    private final AppUserRepo utilisateurs;
    private final DepenseRepo depenses;
    private final ProfilService profils;
    private final ProfilParBusiness parBusiness;

    // --- Consultation

    @Transactional(readOnly = true)
    public PaieDuMois mois(String structureId, YearMonth mois) {
        YearMonth m = verifierMois(mois);
        Calcul calcul = new Calcul(structureId);
        Map<String, RistourneVendeur> equipe = new LinkedHashMap<>();
        for (RistourneVendeur r : calcul.ristournes(m).values()) {
            if (r.userId() != null) equipe.put(r.userId(), r);
        }
        // employé payé ce mois-ci mais qui n'est plus dans l'équipe : il reste visible
        Map<String, List<PaiementSalaire>> verses = new LinkedHashMap<>();
        for (PaiementSalaire p : paiements.findByStructureIdAndMoisOrderByDatePaiementAsc(structureId, m.toString())) {
            verses.computeIfAbsent(p.getUserId(), k -> new ArrayList<>()).add(p);
        }
        List<LignePaie> lignes = new ArrayList<>();
        Map<String, AppUser> users = new HashMap<>();
        utilisateurs.findAllById(concat(equipe.keySet(), verses.keySet())).forEach(u -> users.put(u.getId(), u));
        for (String userId : concat(equipe.keySet(), verses.keySet())) {
            AppUser u = users.get(userId);
            if (calcul.proprietaire(userId, u)) continue;
            lignes.add(calcul.ligne(userId, u, equipe.get(userId), verses.getOrDefault(userId, List.of()), m));
        }
        lignes.sort(Comparator.comparingDouble(LignePaie::reste).reversed()
                .thenComparing(LignePaie::userName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
        double du = arrondi(lignes.stream().mapToDouble(LignePaie::totalDu).sum());
        double verse = arrondi(lignes.stream().mapToDouble(LignePaie::verse).sum());
        double reste = arrondi(lignes.stream().mapToDouble(LignePaie::reste).sum());
        return new PaieDuMois(m.toString(), du, verse, reste, lignes);
    }

    /** Ce que l'employé a reçu pour le mois, toutes boutiques. */
    @Transactional(readOnly = true)
    public MaPaie maPaie(String userId, YearMonth mois) {
        YearMonth m = mois != null ? mois : YearMonth.now();
        List<Paiement> liste = paiements.findByUserIdAndMoisOrderByDatePaiementAsc(userId, m.toString()).stream().map(PaieService::dto).toList();
        return new MaPaie(m.toString(), arrondi(liste.stream().mapToDouble(Paiement::montant).sum()), liste);
    }

    // --- Paiement

    @Transactional
    public Paiement payer(String structureId, PaiementRequest req) {
        AppUser payeur = exigerDroit(req.payeParId(), structureId);
        if (req.userId() == null || req.userId().isBlank()) throw new IllegalArgumentException("Choisissez l'employé à payer.");
        YearMonth m = verifierMois(lireMois(req.mois()));
        double montant = req.montant() == null ? 0 : req.montant();
        if (Double.isNaN(montant) || montant <= 0) throw new IllegalArgumentException("Indiquez un montant supérieur à 0.");
        if (req.modePaiement() == null || req.modePaiement().isBlank()) throw new IllegalArgumentException("Choisissez le mode de paiement.");

        LignePaie ligne = mois(structureId, m).employes().stream().filter(l -> req.userId().equals(l.userId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Cet employé ne fait pas partie de la boutique."));
        if (montant > ligne.reste() + 0.01) {
            throw new IllegalArgumentException("Le montant dépasse le reste à payer (" + fcfa(ligne.reste()) + ").");
        }

        PaiementSalaire p = new PaiementSalaire();
        p.setId("PAIE-" + UUID.randomUUID());
        p.setStructureId(structureId);
        p.setUserId(ligne.userId());
        p.setUserName(ligne.userName());
        p.setMois(m.toString());
        p.setSalaireBase(ligne.salaireBase());
        p.setRistourne(ligne.ristourne());
        p.setRetenue(ligne.retenue());
        p.setMontant(arrondi(montant));
        p.setModePaiement(req.modePaiement().trim());
        p.setNote(req.note() == null || req.note().isBlank() ? null : req.note().trim());
        p.setPayeParId(payeur.getId());
        p.setPayeParNom(payeur.getUserName());
        p.setDatePaiement(LocalDateTime.now());

        Depense d = new Depense();
        d.setCodeStructure(structureId);
        d.setAmount(String.valueOf(p.getMontant()));
        d.setDateDepense(java.sql.Date.valueOf(LocalDate.now()));
        d.setIntitule("Salaire " + libelleMois(m) + " · " + ligne.userName() + (ligne.reste() - montant > 0.01 ? " (avance)" : ""));
        d.setCreatedBy(payeur.getId());
        d.setCategorie(CATEGORIE_SALAIRES);
        d.setPaiementSalaireId(p.getId());
        p.setDepenseId(depenses.save(d).getId());
        return dto(paiements.save(p));
    }

    /** Annule un paiement saisi par erreur (et sa dépense). */
    @Transactional
    public void annuler(String paiementId, String userId) {
        PaiementSalaire p = paiements.findById(paiementId).orElseThrow(() -> new EntityNotFoundException("Paiement introuvable."));
        exigerDroit(userId, p.getStructureId());
        if (p.getDepenseId() != null) depenses.deleteById(p.getDepenseId());
        paiements.delete(p);
    }

    // --- Calcul

    /** Calcul d'une boutique, avec les ristournes de chaque mois gardées le temps de la requête. */
    private final class Calcul {
        private final String structureId;
        private final Map<YearMonth, Map<String, RistourneVendeur>> parMois = new HashMap<>();

        /** Rattachements de l'équipe : profil et salaire de chacun dans ce business. */
        private final Map<String, io.c4us.masterbackend.domain.UserStructure> liens;

        Calcul(String structureId) {
            this.structureId = structureId;
            this.liens = parBusiness.equipe(structureId);
        }

        boolean proprietaire(String userId, AppUser u) {
            io.c4us.masterbackend.domain.UserStructure l = liens.get(userId);
            String profil = l != null ? parBusiness.profil(l) : u != null ? u.getUserProfile() : null;
            return ProfilService.PROPRIETAIRE.equalsIgnoreCase(String.valueOf(profil));
        }

        /** Salaire du mois : celui gardé au dernier paiement pour un mois passé, sinon le salaire actuel dans ce business. */
        Double salaire(String userId, List<PaiementSalaire> verses, YearMonth m) {
            if (m.isBefore(YearMonth.now()) && !verses.isEmpty()) return verses.get(verses.size() - 1).getSalaireBase();
            io.c4us.masterbackend.domain.UserStructure l = liens.get(userId);
            return l != null ? parBusiness.salaire(l) : null;
        }

        Map<String, RistourneVendeur> ristournes(YearMonth m) {
            return parMois.computeIfAbsent(m, x -> {
                LocalDate fin = x.atEndOfMonth().isAfter(LocalDate.now()) ? LocalDate.now() : x.atEndOfMonth();
                Map<String, RistourneVendeur> r = new LinkedHashMap<>();
                fidelite.ristournes(structureId, x.atDay(1), fin).forEach(v -> { if (v.userId() != null) r.put(v.userId(), v); });
                return r;
            });
        }

        LignePaie ligne(String userId, AppUser u, RistourneVendeur r, List<PaiementSalaire> verses, YearMonth m) {
            Double salaire = salaire(userId, verses, m);
            double ristourne = r == null ? 0 : r.ristourne();
            double retenue = tropPercu(userId, u, m.minusMonths(1), REPORT_MAX_MOIS);
            // Paie en francs entiers : pas de centimes impossibles à verser
            double du = FideliteService.francs(Math.max(0, valeur(salaire) + ristourne - retenue));
            double verse = arrondi(verses.stream().mapToDouble(p -> valeur(p.getMontant())).sum());
            double ecart = FideliteService.francs(valeur(salaire) + ristourne - retenue - verse);
            double reste = Math.max(0, ecart), trop = Math.max(0, -ecart);
            String statut = du <= 0 && verse == 0 ? RIEN : reste <= 0.01 ? PAYE : verse > 0 ? PARTIEL : A_PAYER;
            String nom = u != null ? u.getUserName() : r != null ? r.userName() : verses.isEmpty() ? userId : verses.get(0).getUserName();
            io.c4us.masterbackend.domain.UserStructure l = liens.get(userId);
            String profil = l != null ? parBusiness.profil(l) : u != null ? u.getUserProfile() : null;
            return new LignePaie(userId, nom, profil, u != null ? u.getUserPhoto() : null,
                    r == null ? 0 : r.nombreVentes(), r == null ? 0 : r.montantVentes(), salaire, ristourne, retenue, du,
                    verse, reste, trop, statut, verses.stream().map(PaieService::dto).toList());
        }

        /** Trop-perçu à la fin du mois {@code m}, reporté sur le mois suivant. */
        double tropPercu(String userId, AppUser u, YearMonth m, int profondeur) {
            if (profondeur <= 0) return 0;
            // aucun paiement jusqu'à ce mois : rien à reporter (évite de remonter 12 mois pour rien)
            if (!paiements.existsByStructureIdAndUserIdAndMoisLessThanEqual(structureId, userId, m.toString())) return 0;
            List<PaiementSalaire> verses = paiements.findByStructureIdAndUserIdAndMoisOrderByDatePaiementAsc(structureId, userId, m.toString());
            double report = tropPercu(userId, u, m.minusMonths(1), profondeur - 1);
            if (verses.isEmpty() && report == 0) return 0;
            RistourneVendeur r = ristournes(m).get(userId);
            double du = valeur(salaire(userId, verses, m)) + (r == null ? 0 : r.ristourne()) - report;
            double verse = verses.stream().mapToDouble(p -> valeur(p.getMontant())).sum();
            return arrondi(Math.max(0, verse - du));
        }
    }

    /** Droit « Payer les salaires » dans ce business. */
    private AppUser exigerDroit(String userId, String structureId) {
        AppUser u = userId == null ? null : utilisateurs.findById(userId).orElse(null);
        if (u == null || !parBusiness.peut(userId, structureId, Fonctionnalite.PAIE)) {
            throw new IllegalArgumentException("Votre profil ne permet pas de payer les salaires.");
        }
        return u;
    }

    private static YearMonth verifierMois(YearMonth m) {
        YearMonth x = m != null ? m : YearMonth.now();
        if (x.isAfter(YearMonth.now())) throw new IllegalArgumentException("Ce mois n'a pas encore commencé.");
        return x;
    }

    public static YearMonth lireMois(String mois) {
        if (mois == null || mois.isBlank()) return null;
        try {
            return YearMonth.parse(mois.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Mois invalide (format AAAA-MM).");
        }
    }

    private static Paiement dto(PaiementSalaire p) {
        return new Paiement(p.getId(), p.getUserId(), p.getUserName(), p.getMois(), valeur(p.getMontant()), p.getModePaiement(),
                p.getNote(), p.getPayeParNom(), p.getDatePaiement(), p.getSalaireBase(), valeur(p.getRistourne()), valeur(p.getRetenue()));
    }

    private static List<String> concat(java.util.Collection<String> a, java.util.Collection<String> b) {
        java.util.LinkedHashSet<String> s = new java.util.LinkedHashSet<>(a);
        s.addAll(b);
        return new ArrayList<>(s);
    }

    private static final String[] MOIS = {"janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août",
            "septembre", "octobre", "novembre", "décembre"};

    static String libelleMois(YearMonth m) {
        return MOIS[m.getMonthValue() - 1] + " " + m.getYear();
    }

    private static String fcfa(double v) {
        return String.format(java.util.Locale.FRANCE, "%,.0f FCFA", v).replace(' ', ' ').replace(' ', ' ');
    }

    static double valeur(Double d) {
        return d == null ? 0 : d;
    }

    static double arrondi(double d) {
        return Math.round(d * 100) / 100.0;
    }
}
