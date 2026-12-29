package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.UserStructure;
import io.c4us.masterbackend.exception.ResourceNotFoundException;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.CommandRepo;
import io.c4us.masterbackend.repo.ReglementCommandeRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.repo.UserStructureRepo;
import io.c4us.masterbackend.saas.dto.StatistiquesDtos.*;
import io.c4us.masterbackend.service.ProfilParBusiness;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Statistiques du super-admin : commandes (passées, validées, en crédit, annulées) par jour ou par mois,
 * montant des ventes et ristournes sur une période, et personnes actives ou désactivées par profil.
 * Globales (avec le détail par business) ou pour un seul business.
 */
@Service
public class StatistiquesService {

    public static final String JOUR = "JOUR", MOIS = "MOIS";
    static final long JOURS_MAX = 366, JOURS_MAX_MOIS = 5 * 366;
    private static final String SANS_PROFIL = "Sans profil";

    private final CommandRepo commandes;
    private final StructureRepo structures;
    private final UserStructureRepo liens;
    private final AppUserRepo utilisateurs;
    private final ProfilParBusiness parBusiness;
    private final ReglementCommandeRepo reglements;

    public StatistiquesService(CommandRepo commandes, StructureRepo structures, UserStructureRepo liens,
                               AppUserRepo utilisateurs, ProfilParBusiness parBusiness, ReglementCommandeRepo reglements) {
        this.commandes = commandes;
        this.reglements = reglements;
        this.structures = structures;
        this.liens = liens;
        this.utilisateurs = utilisateurs;
        this.parBusiness = parBusiness;
    }

    @Transactional(readOnly = true)
    public Statistiques calculer(LocalDate du, LocalDate au, String pas, String structureId) {
        String p = MOIS.equalsIgnoreCase(pas) ? MOIS : JOUR;
        LocalDate fin = au != null ? au : LocalDate.now();
        LocalDate debut = du != null ? du : (MOIS.equals(p) ? fin.withDayOfYear(1) : fin.withDayOfMonth(1));
        if (debut.isAfter(fin)) throw new IllegalArgumentException("La date de début est après la date de fin.");
        long jours = ChronoUnit.DAYS.between(debut, fin);
        if (JOUR.equals(p) && jours > JOURS_MAX)
            throw new IllegalArgumentException("Par jour, choisissez une période d'un an au plus (ou affichez par mois).");
        if (jours > JOURS_MAX_MOIS) throw new IllegalArgumentException("Choisissez une période de cinq ans au plus.");

        String code = structureId == null || structureId.isBlank() ? null : structureId;
        Structure seule = code == null ? null : structures.findById(code)
                .orElseThrow(() -> new ResourceNotFoundException("Business introuvable."));

        // Commandes : une ligne par business, jour et statut
        Cumul total = new Cumul();
        Map<String, Cumul> serie = new TreeMap<>();
        Map<String, Cumul> parStructure = new HashMap<>();
        java.time.LocalDateTime t0 = debut.atStartOfDay(), t1 = fin.plusDays(1).atStartOfDay();
        for (Object[] r : commandes.statistiques(t0, t1, code)) {
            String cle = cle(r[1], p);
            String statut = (String) r[2];
            long n = ((Number) r[3]).longValue();
            double[] m = {nombre(r[4]), nombre(r[5]), nombre(r[6]), nombre(r[7])};
            total.ajouter(statut, n, m);
            serie.computeIfAbsent(cle, k -> new Cumul()).ajouter(statut, n, m);
            if (r[0] != null) parStructure.computeIfAbsent((String) r[0], k -> new Cumul()).ajouter(statut, n, m);
        }
        // Ristourne des crédits réglés : comptée le jour du règlement
        for (Object[] r : reglements.ristournesParJour(t0, t1, code)) {
            double ristourne = nombre(r[2]);
            total.ristournes += ristourne;
            serie.computeIfAbsent(cle(r[1], p), k -> new Cumul()).ristournes += ristourne;
            if (r[0] != null) parStructure.computeIfAbsent((String) r[0], k -> new Cumul()).ristournes += ristourne;
        }
        List<Point> points = new ArrayList<>();
        for (String cle : periodes(debut, fin, p)) points.add(new Point(cle, serie.getOrDefault(cle, new Cumul()).dto()));

        // Personnes
        List<UserStructure> rattachements = code == null ? liens.findAllActifsAvecUtilisateur() : liens.duBusiness(code);
        Utilisateurs personnes = code == null ? personnesGlobales(rattachements) : personnesDuBusiness(rattachements);

        List<LigneStructure> lignes = null;
        if (code == null) {
            Map<String, long[]> membres = new HashMap<>();
            for (UserStructure us : rattachements) {
                long[] a = membres.computeIfAbsent(us.getStructure().getIdStructure(), k -> new long[2]);
                a[actif(us) ? 0 : 1]++;
            }
            lignes = structures.findAll().stream()
                    .filter(s -> !s.isDeleted())
                    .map(s -> {
                        long[] a = membres.getOrDefault(s.getIdStructure(), new long[2]);
                        return new LigneStructure(s.getIdStructure(), s.getNomStructure(), Boolean.TRUE.equals(s.getSuspendu()),
                                parStructure.getOrDefault(s.getIdStructure(), new Cumul()).dto(), a[0], a[1]);
                    })
                    .sorted(Comparator.comparingDouble((LigneStructure l) -> l.valeurs().montantVentes()).reversed()
                            .thenComparing(l -> Objects.toString(l.nom(), ""), String.CASE_INSENSITIVE_ORDER))
                    .toList();
        }
        return new Statistiques(debut.toString(), fin.toString(), p, code, seule == null ? null : seule.getNomStructure(),
                total.dto(), points, personnes, lignes);
    }

    /** Dans un business : chaque rattachement, actif s'il est en vigueur et que le compte n'est pas désactivé. */
    private Utilisateurs personnesDuBusiness(List<UserStructure> rattachements) {
        Map<String, long[]> parProfil = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        long actifs = 0, desactives = 0;
        for (UserStructure us : rattachements) {
            boolean a = actif(us);
            if (a) actifs++; else desactives++;
            parProfil.computeIfAbsent(profil(us), k -> new long[2])[a ? 0 : 1]++;
        }
        return new Utilisateurs(actifs, desactives, lignes(parProfil));
    }

    /**
     * Sur toute la plateforme : chaque personne une fois (active si son compte l'est et qu'elle est active dans au
     * moins un business, ou n'a aucun business) ; par profil, une personne compte dans chacun de ses profils.
     */
    private Utilisateurs personnesGlobales(List<UserStructure> rattachements) {
        Map<String, List<UserStructure>> parPersonne = new HashMap<>();
        for (UserStructure us : rattachements) parPersonne.computeIfAbsent(us.getUser().getId(), k -> new ArrayList<>()).add(us);
        Map<String, long[]> parProfil = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        long actifs = 0, desactives = 0;
        for (AppUser u : utilisateurs.findAll()) {
            if (Boolean.TRUE.equals(u.getDeleted())) continue;
            List<UserStructure> siens = parPersonne.getOrDefault(u.getId(), List.of());
            boolean a = compteActif(u) && (siens.isEmpty() || siens.stream().anyMatch(this::actif));
            if (a) actifs++; else desactives++;
            if (siens.isEmpty()) {
                parProfil.computeIfAbsent(texte(u.getUserProfile()), k -> new long[2])[a ? 0 : 1]++;
                continue;
            }
            // Un même profil dans plusieurs business : la personne y compte une fois (active si elle l'est dans l'un)
            Map<String, Boolean> profils = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (UserStructure us : siens) profils.merge(profil(us), actif(us), Boolean::logicalOr);
            profils.forEach((pr, act) -> parProfil.computeIfAbsent(pr, k -> new long[2])[act ? 0 : 1]++);
        }
        return new Utilisateurs(actifs, desactives, lignes(parProfil));
    }

    private boolean actif(UserStructure us) { return us.enVigueur() && compteActif(us.getUser()); }

    private static boolean compteActif(AppUser u) { return u != null && !Boolean.FALSE.equals(u.getActive()); }

    private String profil(UserStructure us) { return texte(parBusiness.profil(us)); }

    private static String texte(String s) { return s == null || s.isBlank() ? SANS_PROFIL : s.trim(); }

    private static List<LigneProfil> lignes(Map<String, long[]> m) {
        return m.entrySet().stream().map(e -> new LigneProfil(e.getKey(), e.getValue()[0], e.getValue()[1])).toList();
    }

    private static List<String> periodes(LocalDate debut, LocalDate fin, String pas) {
        List<String> l = new ArrayList<>();
        if (MOIS.equals(pas)) {
            for (YearMonth m = YearMonth.from(debut); !m.isAfter(YearMonth.from(fin)); m = m.plusMonths(1)) l.add(m.toString());
        } else {
            for (LocalDate j = debut; !j.isAfter(fin); j = j.plusDays(1)) l.add(j.toString());
        }
        return l;
    }

    private static String cle(Object jour, String pas) {
        LocalDate j = jour instanceof java.sql.Date d ? d.toLocalDate() : LocalDate.parse(jour.toString());
        return MOIS.equals(pas) ? YearMonth.from(j).toString() : j.toString();
    }

    private static double nombre(Object o) { return o == null ? 0 : ((Number) o).doubleValue(); }

    private static double arrondi(double v) { return Math.round(v * 100) / 100.0; }

    /** Cumul de commandes ; les montants ne comptent pas les annulées. */
    private static final class Cumul {
        long commandes, validees, enCredit, annulees;
        double ventes, encaisse, credit, ristournes;

        void ajouter(String statut, long n, double[] m) {
            commandes += n;
            if ("CANCELLED".equals(statut)) { annulees += n; return; }
            if ("COMPLETED".equals(statut)) validees += n;
            else if ("PENDING".equals(statut)) enCredit += n;
            ventes += m[0];
            encaisse += m[1];
            credit += m[2];
            ristournes += m[3];
        }

        Compteurs dto() {
            return new Compteurs(commandes, validees, enCredit, annulees, arrondi(ventes), arrondi(encaisse),
                    arrondi(credit), arrondi(ristournes));
        }
    }
}
