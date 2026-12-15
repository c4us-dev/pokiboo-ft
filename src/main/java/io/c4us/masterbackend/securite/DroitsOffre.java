package io.c4us.masterbackend.securite;

import io.c4us.masterbackend.constant.Fonctionnalite;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.SubscriptionPlan;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static io.c4us.masterbackend.constant.Fonctionnalite.*;

/**
 * Fonctionnalités de profil vendues selon l'offre (options du plan, copiées sur chaque business) ;
 * toutes les autres sont incluses dans toutes les offres.
 */
public final class DroitsOffre {

    private DroitsOffre() {}

    /** Fonctionnalités qu'une offre avec ces options n'inclut pas. */
    public static Set<Fonctionnalite> exclues(Boolean tableauBord, Boolean tableauBordWeb, Boolean miniTableauBord,
                                              Boolean equipe, Boolean fidelite, Boolean ia) {
        Set<Fonctionnalite> e = EnumSet.noneOf(Fonctionnalite.class);
        if (!vrai(tableauBord) && !vrai(tableauBordWeb)) e.add(TABLEAU_BORD);
        if (!vrai(miniTableauBord)) e.add(MINI_TABLEAU_BORD);
        if (!vrai(equipe)) e.add(EQUIPE);
        if (!vrai(fidelite)) e.add(FIDELITE);
        if (!vrai(ia)) e.add(ASSISTANT_IA);
        return e;
    }

    public static Set<Fonctionnalite> exclues(SubscriptionPlan p) {
        return exclues(p.getDashboard(), p.getDashboardWeb(), p.getMiniDashboard(), p.getUserManagement(),
                p.getLoyaltyAccess(), p.getIaActive());
    }

    public static Set<Fonctionnalite> exclues(Structure s) {
        return exclues(s.getDashboard(), s.getDashboardWeb(), s.getMiniDashboard(), s.getUserManagement(),
                s.getLoyaltyAccess(), s.getIaActive());
    }

    /** L'offre du business inclut-elle cette fonctionnalité ? */
    public static boolean inclut(Structure s, Fonctionnalite f) {
        return !exclues(s).contains(f);
    }

    /** Parmi ces codes de fonctionnalités, ceux que l'offre n'inclut pas (dans l'ordre du catalogue). */
    public static List<Fonctionnalite> horsOffre(Set<Fonctionnalite> exclues, Collection<String> codes) {
        return exclues.stream().filter(f -> codes.contains(f.name())).toList();
    }

    private static boolean vrai(Boolean b) { return Boolean.TRUE.equals(b); }
}
