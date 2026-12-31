package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.UserStructure;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.CommandRepo;
import io.c4us.masterbackend.repo.DepenseRepo;
import io.c4us.masterbackend.repo.PaiementSalaireRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.repo.UserStructureRepo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Paie des employés (salaire + ristourne, avances, trop-perçu reporté) et tableau de bord. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class PaieIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StructureRepo structures;
    @Autowired AppUserRepo users;
    @Autowired UserStructureRepo membres;
    @Autowired CommandRepo commandes;
    @Autowired DepenseRepo depenses;
    @Autowired PaiementSalaireRepo paiements;
    @MockitoBean JavaMailSender mailSender;

    private final List<String> crees = new ArrayList<>();
    private String boutique;

    @AfterEach
    void nettoyer() {
        if (boutique == null) return;
        paiements.findAll().stream().filter(p -> boutique.equals(p.getStructureId())).forEach(paiements::delete);
        depenses.findByCodeStructure(boutique).forEach(depenses::delete);
        commandes.findByCodeStructure(boutique).forEach(commandes::delete);
        membres.findAll().stream().filter(m -> m.getUser() != null && crees.contains(m.getUser().getId())).forEach(membres::delete);
        crees.forEach(users::deleteById);
    }

    @Test
    void payerLeSalaireEtLaRistourneEnPlusieursFois() throws Exception {
        Structure s = boutique();
        AppUser gerant = membre(s, "Gérante", "Gérant", null);
        AppUser binta = membre(s, "Binta", "Vente", 50_000.0);
        String mois = YearMonth.now().toString();
        String vente = vendre(binta, 10_000, LocalDate.now());   // ristourne 5 % = 500

        JsonNode p = paie(mois);
        JsonNode l = ligne(p, binta);
        assertThat(l.get("totalDu").asDouble()).isEqualTo(50_500.0);
        assertThat(l.get("statut").asText()).isEqualTo("A_PAYER");
        assertThat(ligne(p, gerant).get("totalDu").asDouble()).isZero();

        // sans le droit « Payer les salaires » : refusé
        payer(binta, mois, 1000, binta).andExpect(status().isBadRequest());
        // avance
        String avance = json.readTree(payer(binta, mois, 20_000, gerant).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
        l = ligne(paie(mois), binta);
        assertThat(l.get("statut").asText()).isEqualTo("PARTIEL");
        assertThat(l.get("reste").asDouble()).isEqualTo(30_500.0);
        // la dépense « Salaires » est créée, et ne se supprime que depuis la paie
        var dep = depenses.findByCodeStructure(boutique).stream().filter(d -> "SALAIRES".equals(d.getCategorie())).findFirst().orElseThrow();
        assertThat(dep.getAmount()).isEqualTo("20000.0");
        mvc.perform(delete("/depense/" + dep.getId())).andExpect(status().isBadRequest());
        // plus que le reste : refusé ; solde : payé
        payer(binta, mois, 40_000, gerant).andExpect(status().isBadRequest());
        payer(binta, mois, 30_500, gerant).andExpect(status().isCreated());
        assertThat(ligne(paie(mois), binta).get("statut").asText()).isEqualTo("PAYE");
        mvc.perform(get("/paie/employe/" + binta.getId()).param("mois", mois)).andExpect(jsonPath("$.verse").value(50_500.0));

        // vente annulée après paiement : trop-perçu de 500
        mvc.perform(put("/command/" + vente + "/cancel").contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":\"" + gerant.getId() + "\"}")).andExpect(status().isOk());
        l = ligne(paie(mois), binta);
        assertThat(l.get("tropPercu").asDouble()).isEqualTo(500.0);
        assertThat(l.get("reste").asDouble()).isZero();

        // annuler un paiement retire aussi sa dépense
        mvc.perform(delete("/paie/paiements/" + avance).param("userId", gerant.getId())).andExpect(status().isNoContent());
        assertThat(ligne(paie(mois), binta).get("verse").asDouble()).isEqualTo(30_500.0);
        assertThat(depenses.findByCodeStructure(boutique)).hasSize(1);
    }

    @Test
    void leTropPercuEstRetireLeMoisSuivantEtLeTableauDeBordResume() throws Exception {
        Structure s = boutique();
        AppUser gerant = membre(s, "Gérante", "Gérant", null);
        AppUser binta = membre(s, "Binta", "Vente", 50_000.0);
        YearMonth precedent = YearMonth.now().minusMonths(1);
        String vente = vendre(binta, 10_000, precedent.atDay(10));
        payer(binta, precedent.toString(), 50_500, gerant).andExpect(status().isCreated());
        mvc.perform(put("/command/" + vente + "/cancel").contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":\"" + gerant.getId() + "\"}")).andExpect(status().isOk());

        JsonNode l = ligne(paie(YearMonth.now().toString()), binta);
        assertThat(l.get("retenue").asDouble()).isEqualTo(500.0);
        assertThat(l.get("totalDu").asDouble()).isEqualTo(49_500.0);

        // tableau de bord du mois précédent
        vendre(binta, 3_000, precedent.atDay(12));
        String credit = vendreCredit(binta, 2_000, precedent.atDay(13));
        JsonNode t = json.readTree(mvc.perform(get("/tableau-de-bord/" + boutique)
                        .param("du", precedent.atDay(1).toString()).param("au", precedent.atEndOfMonth().toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(t.get("ventes").asDouble()).isEqualTo(5_000.0);
        assertThat(t.get("encaisse").asDouble()).isEqualTo(3_000.0);
        assertThat(t.get("nonRegle").asDouble()).isEqualTo(2_000.0);
        assertThat(t.get("aVerifier").get("annulees").asLong()).isEqualTo(1);
        assertThat(t.get("nonReglees").get(0).get("id").asText()).isEqualTo(credit);
        assertThat(t.get("nonReglees").get(0).get("jours").asLong()).isGreaterThanOrEqualTo(RETARD_MIN);
        assertThat(t.get("modes").get("Espèces").asDouble()).isEqualTo(3_000.0);
        assertThat(t.get("topProduits").get(0).get("nom").asText()).isEqualTo("Article");
        JsonNode membre = null;
        for (JsonNode m : t.get("equipe")) if (binta.getId().equals(m.get("userId").asText())) membre = m;
        assertThat(membre).isNotNull();
        assertThat(membre.get("nombreVentes").asLong()).isEqualTo(2);
        assertThat(membre.get("nonReglees").asLong()).isEqualTo(1);
        // le salaire du mois précédent est payé à une date du mois en cours : pas dans cette période
        assertThat(t.get("salairesVerses").asDouble()).isZero();
        assertThat(t.get("evolution").size()).isEqualTo(precedent.lengthOfMonth());
    }

    private static final long RETARD_MIN = 1;

    // ---

    @Test
    void laRistourneSePaieEnFrancsEntiers() throws Exception {
        Structure s = boutique();
        AppUser gerant = membre(s, "Gérante", "Gérant", null);
        AppUser awa = membre(s, "Awa", "Vente", null);
        String mois = YearMonth.now().toString();
        vendre(awa, 1_912, LocalDate.now());   // 5 % = 95,60 F

        JsonNode l = ligne(paie(mois), awa);
        assertThat(l.get("ristourne").asDouble()).isEqualTo(96.0);
        assertThat(l.get("reste").asDouble()).isEqualTo(96.0);
        // 96 F se paient d'un coup, sans 0,60 F qui resteraient dus
        payer(awa, mois, 96, gerant).andExpect(status().isCreated());
        l = ligne(paie(mois), awa);
        assertThat(l.get("reste").asDouble()).isZero();
        assertThat(l.get("statut").asText()).isEqualTo("PAYE");
    }

    private Structure boutique() throws Exception {
        Structure s = new Structure();
        s.setNomStructure("Boutique paie " + UUID.randomUUID());
        s.setCodeStructure("P" + UUID.randomUUID().toString().substring(0, 5));
        s.setLoyaltyAccess(true);
        s.setDashboard(true);
        s = structures.save(s);
        boutique = s.getIdStructure();
        mvc.perform(put("/fidelite/" + boutique).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ristourneActive\":true,\"tauxRistourne\":5}")).andExpect(status().isOk());
        return s;
    }

    private AppUser membre(Structure s, String nom, String profil, Double salaire) {
        AppUser u = new AppUser();
        u.setUserName(nom + " " + UUID.randomUUID().toString().substring(0, 4));
        u.setUserPhone("6" + String.valueOf(System.nanoTime()).substring(5));
        u.setUserProfile(profil);
        u.setSalaireBase(salaire);
        u = users.save(u);
        crees.add(u.getId());
        UserStructure us = new UserStructure();
        us.setUser(u);
        us.setStructure(s);
        us.setRoleInStructure("USER");
        membres.save(us);
        return u;
    }

    private String vendre(AppUser vendeur, double montant, LocalDate jour) throws Exception {
        return commande(vendeur, montant, jour, "Espèces");
    }

    private String vendreCredit(AppUser vendeur, double montant, LocalDate jour) throws Exception {
        return commande(vendeur, montant, jour, "PENDING");
    }

    private String commande(AppUser vendeur, double montant, LocalDate jour, String mode) throws Exception {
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

    private JsonNode paie(String mois) throws Exception {
        return json.readTree(mvc.perform(get("/paie/" + boutique).param("mois", mois)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static JsonNode ligne(JsonNode paie, AppUser u) {
        for (JsonNode l : paie.get("employes")) if (u.getId().equals(l.get("userId").asText())) return l;
        throw new AssertionError("Employé absent de la paie : " + u.getUserName());
    }

    private ResultActions payer(AppUser employe, String mois, double montant, AppUser payeur) throws Exception {
        return mvc.perform(post("/paie/" + boutique + "/paiements").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("userId", employe.getId(), "mois", mois, "montant", montant,
                        "modePaiement", "Espèces", "payeParId", payeur.getId()))));
    }
}
