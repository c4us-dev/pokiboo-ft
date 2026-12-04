package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.saas.repo.SoumissionRepo.TotauxFormulaire;

import java.math.BigDecimal;

/** Totaux d'un formulaire ou d'une organisation (inscriptions non annulées). */
public record Totaux(long inscriptions, BigDecimal montant, BigDecimal commission,
                     long payees, BigDecimal montantPaye, BigDecimal commissionPayee) {

    public static final Totaux VIDE = new Totaux(0, BigDecimal.ZERO, BigDecimal.ZERO, 0, BigDecimal.ZERO, BigDecimal.ZERO);

    public static Totaux de(TotauxFormulaire t) {
        return new Totaux(t.getInscriptions(), t.getMontant(), t.getCommission(),
                t.getPayees(), t.getMontantPaye(), t.getCommissionPayee());
    }

    public Totaux plus(Totaux o) {
        return new Totaux(inscriptions + o.inscriptions, montant.add(o.montant), commission.add(o.commission),
                payees + o.payees, montantPaye.add(o.montantPaye), commissionPayee.add(o.commissionPayee));
    }
}
