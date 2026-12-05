package io.c4us.masterbackend.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;

class DateDeVenteTest {

    @Test
    void garderLaDateDuTelephone() {
        LocalDateTime hier = LocalDateTime.now().minusDays(1).truncatedTo(ChronoUnit.MILLIS);
        assertThat(CommandService.dateDeVente(hier.toString())).isEqualTo(hier);
        // Format envoyé par Dart (toIso8601String : heure locale, millisecondes, sans fuseau)
        String dart = LocalDateTime.now().minusHours(3).truncatedTo(ChronoUnit.MILLIS).toString();
        assertThat(CommandService.dateDeVente(dart)).isEqualTo(LocalDateTime.parse(dart));
    }

    @Test
    void ignorerUneDateAbsenteIllisibleOuAbsurde() {
        LocalDateTime avant = LocalDateTime.now().minusSeconds(1);
        assertThat(CommandService.dateDeVente(null)).isAfter(avant);
        assertThat(CommandService.dateDeVente("pas une date")).isAfter(avant);
        assertThat(CommandService.dateDeVente(LocalDateTime.now().plusDays(10).toString()))
                .isBefore(LocalDateTime.now().plusSeconds(1));
        assertThat(CommandService.dateDeVente("2001-01-01T00:00:00")).isAfter(avant);
    }
}
