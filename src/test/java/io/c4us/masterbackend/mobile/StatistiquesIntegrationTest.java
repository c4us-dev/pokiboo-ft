package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.UserStructure;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.CommandRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.repo.UserStructureRepo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Statistiques du super-admin : commandes par statut, par jour ou par mois, ventes, ristournes et personnes. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class StatistiquesIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StructureRepo structures;
    @Autowired AppUserRepo users;
    @Autowired UserStructureRepo membres;
    @Autowired CommandRepo commandes;
    @Autowired JdbcTemplate jdbc;
    @Autowired io.c4us.masterbackend.repo.ReglementCommandeRepo reglements;
    @MockitoBean JavaMailSender mailSender;

    private final List<String> crees = new ArrayList<>();
    private String boutique;

    // Le serveur n'accepte pas une date de vente de plus de 90 jours : mois M (il y a deux mois) et M + 1
    private final YearMonth m = YearMonth.now().minusMonths(2), m1 = m.plusMonths(1);
    private final LocalDate j1 = m.atDay(4), j2 = m.atDay(9), j3 = m1.atDay(2);

    @AfterEach
    void nettoyer() {
        if (boutique == null) return;
        reglements.findAll().stream().filter(x -> boutique.equals(x.getStructureId())).forEach(reglements::delete);
        commandes.findByCodeStructure(boutique).forEach(commandes::delete);
        membres.findAll().stream().filter(m -> m.getUser() != null && crees.contains(m.getUser().getId())).forEach(membres::delete);
        crees.forEach(users::deleteById);
        structures.deleteById(boutique);
    }

    @Test
    void commandesVentesRistournesEtPersonnes() throws Exception {
        Structure s = boutique();
        AppUser vendeur = membre(s, "Vendeur", "Vente", null);
        AppUser parti = membre(s, "Parti", "Vente", false);
        membre(s, "Gérant", "Gérant", null);

        vendre(vendeur, 1000, j1, "Espèces");
        String credit = vendre(vendeur, 3000, j1, "PENDING");      // à crédit
        String annulee = vendre(vendeur, 500, j2, "Espèces");
        vendre(vendeur, 2000, j3, "Espèces");
        jdbc.update("update commands set status = 'CANCELLED' where id = ?", annulee);

        String t = token();
        // Par jour, mois M, pour ce business
        JsonNode r = stats(t, m.atDay(1).toString(), m.atEndOfMonth().toString(), "JOUR", boutique);
        JsonNode tot = r.get("totaux");
        assertThat(tot.get("commandes").asLong()).isEqualTo(3);
        assertThat(tot.get("validees").asLong()).isEqualTo(1);
        assertThat(tot.get("enCredit").asLong()).isEqualTo(1);
        assertThat(tot.get("annulees").asLong()).isEqualTo(1);
        assertThat(tot.get("montantVentes").asDouble()).isEqualTo(4000.0);
        assertThat(tot.get("credit").asDouble()).isEqualTo(3000.0);
        assertThat(tot.get("ristournes").asDouble()).isEqualTo(50.0); // 5 % des 1 000 encaissés ; le crédit n'est pas réglé
        assertThat(r.get("serie").size()).isEqualTo(m.lengthOfMonth());
        assertThat(r.get("serie").get(3).get("periode").asText()).isEqualTo(j1.toString());
        assertThat(r.get("serie").get(3).get("valeurs").get("commandes").asLong()).isEqualTo(2);
        assertThat(r.get("serie").get(8).get("valeurs").get("annulees").asLong()).isEqualTo(1);
        assertThat(r.get("structureNom").asText()).isEqualTo(s.getNomStructure());
        assertThat(r.get("structures").isNull()).isTrue();

        JsonNode p = r.get("utilisateurs");
        assertThat(p.get("actifs").asLong()).isEqualTo(2);
        assertThat(p.get("desactives").asLong()).isEqualTo(1);
        Map<String, long[]> parProfil = new HashMap<>();
        p.get("parProfil").forEach(l -> parProfil.put(l.get("profil").asText(), new long[]{l.get("actifs").asLong(), l.get("desactives").asLong()}));
        assertThat(parProfil.get("Vente")).containsExactly(1, 1);
        assertThat(parProfil.get("Gérant")).containsExactly(1, 0);

        // Par mois, M et M + 1 : deux points
        r = stats(t, m.atDay(1).toString(), m1.atEndOfMonth().toString(), "MOIS", boutique);
        assertThat(r.get("serie").size()).isEqualTo(2);
        assertThat(r.get("serie").get(1).get("periode").asText()).isEqualTo(m1.toString());
        assertThat(r.get("serie").get(1).get("valeurs").get("montantVentes").asDouble()).isEqualTo(2000.0);

        // Global : le business figure dans le tableau avec ses chiffres
        r = stats(t, m.atDay(1).toString(), m1.atEndOfMonth().toString(), "MOIS", null);
        JsonNode ligne = null;
        for (JsonNode l : r.get("structures")) if (boutique.equals(l.get("id").asText())) ligne = l;
        assertThat(ligne).isNotNull();
        assertThat(ligne.get("valeurs").get("commandes").asLong()).isEqualTo(4);
        assertThat(ligne.get("membresDesactives").asLong()).isEqualTo(1);
        assertThat(r.get("totaux").get("commandes").asLong()).isGreaterThanOrEqualTo(4);

        // Le crédit du mois M réglé aujourd'hui : sa ristourne (5 % de 3 000) compte aujourd'hui, pas dans le mois M
        mvc.perform(put("/command/settle/" + credit).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountPaid\":3000,\"paymentMethod\":\"Espèces\"}")).andExpect(status().isOk());
        String auj = LocalDate.now().toString();
        assertThat(stats(t, auj, auj, "JOUR", boutique).get("totaux").get("ristournes").asDouble()).isEqualTo(150.0);
        assertThat(stats(t, m.atDay(1).toString(), m.atEndOfMonth().toString(), "JOUR", boutique)
                .get("totaux").get("ristournes").asDouble()).isEqualTo(50.0);
        JsonNode moisCourant = json.readTree(mvc.perform(get("/fidelite/" + boutique + "/ristournes"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        double duVendeur = 0;
        for (JsonNode l : moisCourant) if (vendeur.getId().equals(l.path("userId").asText())) duVendeur = l.get("ristourne").asDouble();
        assertThat(duVendeur).isEqualTo(150.0);

        // Période par jour trop longue : refusée ; sans jeton : refusé
        mvc.perform(get("/api/saas/plateforme/pokiboo/statistiques").header("Authorization", "Bearer " + t)
                .param("du", m.minusMonths(14).atDay(1).toString()).param("au", m.atDay(1).toString())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/saas/plateforme/pokiboo/statistiques")).andExpect(status().isUnauthorized());
    }

    // ---

    private JsonNode stats(String t, String du, String au, String pas, String structure) throws Exception {
        var r = get("/api/saas/plateforme/pokiboo/statistiques").header("Authorization", "Bearer " + t)
                .param("du", du).param("au", au).param("pas", pas);
        if (structure != null) r.param("structure", structure);
        return json.readTree(mvc.perform(r).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private Structure boutique() throws Exception {
        Structure s = new Structure();
        s.setNomStructure("Boutique stats " + UUID.randomUUID());
        s.setCodeStructure("S" + UUID.randomUUID().toString().substring(0, 5));
        s.setLoyaltyAccess(true);
        s = structures.save(s);
        boutique = s.getIdStructure();
        mvc.perform(put("/fidelite/" + boutique).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ristourneActive\":true,\"tauxRistourne\":5}")).andExpect(status().isOk());
        return s;
    }

    private AppUser membre(Structure s, String nom, String profil, Boolean actif) {
        AppUser u = new AppUser();
        u.setUserName(nom + " " + UUID.randomUUID().toString().substring(0, 4));
        u.setUserPhone("6" + String.valueOf(System.nanoTime()).substring(5));
        u.setUserProfile(profil);
        u = users.save(u);
        crees.add(u.getId());
        UserStructure us = new UserStructure();
        us.setUser(u);
        us.setStructure(s);
        us.setRoleInStructure("USER");
        us.setProfil(profil);
        us.setActif(actif);
        membres.save(us);
        return u;
    }

    private String vendre(AppUser vendeur, double montant, LocalDate jour, String mode) throws Exception {
        String id = "CMD-" + UUID.randomUUID();
        Map<String, Object> c = new HashMap<>();
        c.put("id", id);
        c.put("customerName", "Awa");
        c.put("paymentMethod", mode);
        c.put("codeStructure", boutique);
        c.put("totalAmount", montant);
        c.put("userId", vendeur.getId());
        c.put("userName", vendeur.getUserName());
        c.put("orderDate", jour.atTime(10, 0).toString());
        c.put("items", List.of(Map.of("productName", "Article", "quantity", 1, "unitPrice", montant)));
        mvc.perform(post("/command").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(c)))
                .andExpect(status().is2xxSuccessful());
        return id;
    }

    private String token() throws Exception {
        String body = json.writeValueAsString(Map.of("email", "root@pokiboo.test", "motDePasse", "motdepasse-super-admin"));
        return json.readTree(mvc.perform(post("/api/saas/auth/connexion").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("token").asText();
    }
}
