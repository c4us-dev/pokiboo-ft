package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.saas.domain.Organisation;
import io.c4us.masterbackend.saas.domain.ParametresPlateforme;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Commission d'une inscription = montant fixe + pourcentage du prix.
 * Les valeurs de l'organisation, si définies, remplacent les valeurs globales.
 */
@Component
public class CommissionCalculator {

    private static final BigDecimal CENT = BigDecimal.valueOf(100);

    public BigDecimal calculer(BigDecimal prix, Organisation org, ParametresPlateforme params) {
        BigDecimal fixe = org.getCommissionFixe() != null ? org.getCommissionFixe() : params.getCommissionFixe();
        BigDecimal pct = org.getCommissionPourcentage() != null
                ? org.getCommissionPourcentage() : params.getCommissionPourcentage();
        BigDecimal base = prix == null ? BigDecimal.ZERO : prix;
        return fixe.add(base.multiply(pct).divide(CENT, 2, RoundingMode.HALF_UP))
                   .setScale(2, RoundingMode.HALF_UP);
    }
}
