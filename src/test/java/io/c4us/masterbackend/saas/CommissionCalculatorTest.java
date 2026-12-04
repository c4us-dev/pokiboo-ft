package io.c4us.masterbackend.saas;

import io.c4us.masterbackend.saas.domain.Organisation;
import io.c4us.masterbackend.saas.domain.ParametresPlateforme;
import io.c4us.masterbackend.saas.service.CommissionCalculator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class CommissionCalculatorTest {

    private final CommissionCalculator calc = new CommissionCalculator();

    @Test
    void fixePlusPourcentage() {
        var p = new ParametresPlateforme();
        p.setCommissionFixe(new BigDecimal("100"));
        p.setCommissionPourcentage(new BigDecimal("5"));
        var org = new Organisation();

        assertThat(calc.calculer(new BigDecimal("10000"), org, p)).isEqualByComparingTo("600");
        assertThat(calc.calculer(BigDecimal.ZERO, org, p)).isEqualByComparingTo("100");   // gratuit : fixe seul

        org.setCommissionPourcentage(new BigDecimal("2.5"));                           // surcharge
        assertThat(calc.calculer(new BigDecimal("10000"), org, p)).isEqualByComparingTo("350");
    }
}
