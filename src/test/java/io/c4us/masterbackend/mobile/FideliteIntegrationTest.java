package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.repo.CustomerRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Programme de fidélité par boutique : points des clients et ristourne des vendeurs. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class FideliteIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StructureRepo structures;
    @Autowired CustomerRepo clients;
    @Autowired io.c4us.masterbackend.repo.CommandRepo commandes;
    @Autowired io.c4us.masterbackend.repo.AppUserRepo users;
    @Autowired io.c4us.masterbackend.repo.ReglementCommandeRepo reglements;
    @MockitoBean JavaMailSender mailSender;

    private final String tel = "9" + String.valueOf(System.nanoTime()).substring(6);

    @Test
    void chaqueBoutiqueDonneSesPointsEtLaRistourneDuVendeur() throws Exception {
        String a = boutique(true), b = boutique(true);
        // A : 2 % en points, ristourne 5 % ; B : 1 point par tranche de 1 000 F à partir de 2 000 F
        regler(a, Map.of("pointsActifs", true, "modePoints", "POURCENTAGE", "pourcentagePoints", 2,
                "ristourneActive", true, "tauxRistourne", 5)).andExpect(status().isOk())
                .andExpect(jsonPath("$.inclusDansLAbonnement").value(true));
        regler(b, Map.of("pointsActifs", true, "modePoints", "MONTANT", "pointsParTranche", 1, "montantTranche", 1000,
                "montantMinimum", 2000)).andExpect(status().isOk());

        vendre(a, "Espèces", 10_000, "U1", "Binta");
        vendre(a, "Espèces", 5_000, "U2", "Moussa");
        vendre(b, "Espèces", 1_500, "U1", "Binta");   // sous le minimum : aucun point
        vendre(b, "Espèces", 3_700, "U1", "Binta");   // 3 tranches

        // même numéro, deux fiches clients distinctes
        assertThat(points(a)).isEqualTo(300.0);
        assertThat(points(b)).isEqualTo(3.0);
        JsonNode liste = lire(mvc.perform(get("/fidelite/" + a + "/clients")).andExpect(status().isOk()));
        assertThat(liste.get(0).get("numCust").asText()).isEqualTo(tel);
        assertThat(liste.get(0).get("nombreAchats").asLong()).isEqualTo(2);

        // ristournes du mois : 5 % de chaque vente de la boutique A, B sans ristourne
        JsonNode r = lire(mvc.perform(get("/fidelite/" + a + "/ristournes")).andExpect(status().isOk()));
        assertThat(r.get(0).get("userName").asText()).isEqualTo("Binta");
        assertThat(r.get(0).get("ristourne").asDouble()).isEqualTo(500.0);
        assertThat(r.get(1).get("ristourne").asDouble()).isEqualTo(250.0);
        assertThat(lire(mvc.perform(get("/fidelite/" + b + "/ristournes"))).get(0).get("ristourne").asDouble()).isZero();
    }

    @Test
    void creditAnnulationEtAbonnement() throws Exception {
        String a = boutique(true);
        regler(a, Map.of("pointsActifs", true, "modePoints", "POURCENTAGE", "pourcentagePoints", 10,
                "ristourneActive", true, "tauxRistourne", 2)).andExpect(status().isOk());

        // à crédit : ni points ni ristourne tant que rien n'est payé, puis au fur et à mesure des règlements
        String credit = vendre(a, "PENDING", 4_000, "U1", "Binta");
        assertThat(points(a)).isZero();
        assertThat(commandes.findById(credit).orElseThrow().getRistourne()).isZero();
        assertThat(ristourneDe(a, "U1")).isZero();
        mvc.perform(put("/command/settle/" + credit).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountPaid\":1000,\"paymentMethod\":\"Espèces\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.pointsAttribues").value(100.0))
                .andExpect(jsonPath("$.ristourne").value(20.0));
        assertThat(points(a)).isEqualTo(100.0);
        assertThat(ristourneDe(a, "U1")).isEqualTo(20.0);
        assertThat(reglements.findAll().stream().filter(x -> credit.equals(x.getCommandId())).count()).isEqualTo(1);

        String vente = vendre(a, "Espèces", 2_000, "U1", "Binta");
        assertThat(points(a)).isEqualTo(300.0);
        // une vente réglée ne s'annule que par le gérant (identité obligatoire)
        io.c4us.masterbackend.domain.AppUser gerant = new io.c4us.masterbackend.domain.AppUser();
        gerant.setUserName("Gérant " + tel);
        gerant.setUserProfile("Gérant");
        gerant = users.save(gerant);
        try {
            mvc.perform(put("/command/" + vente + "/cancel").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"userId\":\"" + gerant.getId() + "\"}")).andExpect(status().isOk());
        } finally {
            users.deleteById(gerant.getId());
        }
        assertThat(points(a)).isEqualTo(100.0);
        JsonNode r = lire(mvc.perform(get("/fidelite/" + a + "/ristournes")));
        assertThat(r.get(0).get("nombreVentes").asLong()).isEqualTo(1);
        // vente comptant annulée : sa ristourne (40) ne compte plus ; reste celle du règlement
        assertThat(ristourneDe(a, "U1")).isEqualTo(20.0);
        // solde du crédit : ristourne sur les 3 000 restants, 80 au total (2 % de 4 000)
        mvc.perform(put("/command/settle/" + credit).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountPaid\":3000,\"paymentMethod\":\"Espèces\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ristourne").value(80.0)).andExpect(jsonPath("$.status").value("COMPLETED"));
        assertThat(ristourneDe(a, "U1")).isEqualTo(80.0);

        // la fiche envoyée par un téléphone rejoint celle créée par la vente, sans toucher aux points
        mvc.perform(post("/customer").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                        "id", "CUST-tel-" + tel, "numCust", tel, "customerName", "Awa", "codeStructure", a, "nombreDePoints", 9999))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.nombreDePoints").value(400.0))
                .andExpect(jsonPath("$.customerName").value("Awa"));
        assertThat(clients.findAllByNumCustAndCodeStructure(tel, a)).hasSize(1);

        // abonnement sans fidélité : réglages refusés et plus de points
        String sans = boutique(false);
        regler(sans, Map.of("pointsActifs", true, "pourcentagePoints", 5)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("OFFRE_NON_INCLUSE"));
        vendre(sans, "Espèces", 10_000, "U1", "Binta");
        assertThat(points(sans)).isZero();
        regler(a, Map.of("pointsActifs", true, "pourcentagePoints", 150)).andExpect(status().isBadRequest());
    }

    @Test
    void lesInfosDuClientNeSontGardeesQueSiLAdminActiveLaCollecte() throws Exception {
        String a = boutique(true);
        mvc.perform(put("/structure/" + a + "/collecte-client").contentType(MediaType.APPLICATION_JSON)
                .content("{\"actif\":false}")).andExpect(status().isOk()).andExpect(jsonPath("$.actif").value(false));
        // collecte désactivée : ni nom ni numéro, même envoyés par une ancienne version de l'application
        String id = vendre(a, "PENDING", 5_000, "U1", "Binta");
        assertThat(commandes.findById(id).orElseThrow().getCustomerNum()).isNull();
        assertThat(commandes.findById(id).orElseThrow().getCustomerName()).isNull();
        mvc.perform(post("/customer").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                "id", "CUST-tel-" + tel, "numCust", tel, "customerName", "Awa", "codeStructure", a)))).andExpect(status().is2xxSuccessful());
        assertThat(clients.findAllByNumCustAndCodeStructure(tel, a)).isEmpty();

        // collecte activée : nom et numéro gardés, fiche du client créée
        mvc.perform(put("/structure/" + a + "/collecte-client").contentType(MediaType.APPLICATION_JSON)
                .content("{\"actif\":true}")).andExpect(status().isOk());
        mvc.perform(get("/structure/" + a + "/collecte-client")).andExpect(jsonPath("$.actif").value(true));
        String id2 = vendre(a, "Espèces", 5_000, "U1", "Binta");
        assertThat(commandes.findById(id2).orElseThrow().getCustomerNum()).isEqualTo(tel);
        assertThat(commandes.findById(id2).orElseThrow().getCustomerName()).isEqualTo("Awa");
        assertThat(clients.findAllByNumCustAndCodeStructure(tel, a)).hasSize(1);
    }

    @Test
    void leSalaireDeBaseEtLaRistourneDonnentLeTotalDuMois() throws Exception {
        String a = boutique(true);
        regler(a, Map.of("ristourneActive", true, "tauxRistourne", 3)).andExpect(status().isOk());
        io.c4us.masterbackend.domain.AppUser u = new io.c4us.masterbackend.domain.AppUser();
        u.setUserName("Binta " + tel);
        u.setUserPhone("8" + tel);
        u.setUserProfile("Vente");
        u.setSalaireBase(60_000.0);
        u = users.save(u);
        try {
            vendre(a, "Espèces", 20_000, u.getId(), "Binta");
            vendre(a, "PENDING", 10_000, u.getId(), "Binta");
            // 3 % des 20 000 F encaissés = 600 F (le crédit non réglé n'en donne pas encore), plus 60 000 F de salaire
            mvc.perform(get("/fidelite/vendeur/" + u.getId())).andExpect(status().isOk())
                    .andExpect(jsonPath("$.nombreVentes").value(2))
                    .andExpect(jsonPath("$.ristourne").value(600.0))
                    .andExpect(jsonPath("$.salaireBase").value(60000.0))
                    .andExpect(jsonPath("$.totalAVerser").value(60600.0));
            JsonNode r = lire(mvc.perform(get("/fidelite/" + a + "/ristournes")));
            assertThat(r.get(0).get("totalAVerser").asDouble()).isEqualTo(60600.0);
            // salaire modifiable, jamais négatif
            mvc.perform(put("/user/update/" + u.getId()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                    "userName", u.getUserName(), "userPhone", u.getUserPhone(), "salaireBase", 75000)))).andExpect(status().isOk());
            assertThat(users.findById(u.getId()).orElseThrow().getSalaireBase()).isEqualTo(75000.0);
            mvc.perform(put("/user/update/" + u.getId()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                    "userName", u.getUserName(), "userPhone", u.getUserPhone(), "salaireBase", -1)))).andExpect(status().is4xxClientError());
        } finally {
            users.deleteById(u.getId());
        }
    }

    // ---

    private String boutique(boolean fidelite) {
        Structure s = new Structure();
        s.setNomStructure("Boutique " + UUID.randomUUID());
        s.setCodeStructure("F" + UUID.randomUUID().toString().substring(0, 5));
        s.setLoyaltyAccess(fidelite);
        s.setCollecteClient(true);
        return structures.save(s).getIdStructure();
    }

    private ResultActions regler(String id, Map<String, Object> reglages) throws Exception {
        return mvc.perform(put("/fidelite/" + id).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(reglages)));
    }

    private String vendre(String boutique, String mode, double montant, String userId, String vendeur) throws Exception {
        String id = "CMD-" + UUID.randomUUID();
        Map<String, Object> c = new HashMap<>();
        c.put("id", id);
        c.put("customerName", "Awa");
        c.put("customerNum", tel);
        c.put("paymentMethod", mode);
        c.put("codeStructure", boutique);
        c.put("totalAmount", montant);
        c.put("userId", userId);
        c.put("userName", vendeur);
        c.put("items", List.of(Map.of("productName", "Article", "quantity", 1, "unitPrice", montant)));
        mvc.perform(post("/command").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(c)))
                .andExpect(status().is2xxSuccessful());
        return id;
    }

    /** Ristourne du mois en cours d'un vendeur dans la boutique (0 s'il n'apparaît pas). */
    private double ristourneDe(String boutique, String userId) throws Exception {
        for (JsonNode l : lire(mvc.perform(get("/fidelite/" + boutique + "/ristournes"))))
            if (userId.equals(l.path("userId").asText())) return l.get("ristourne").asDouble();
        return 0;
    }

    private double points(String boutique) {
        return clients.findAllByNumCustAndCodeStructure(tel, boutique).stream()
                .mapToDouble(c -> c.getNombreDePoints() == null ? 0 : c.getNombreDePoints()).sum();
    }

    private JsonNode lire(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }
}
