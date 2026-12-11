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

        // à crédit : pas de points tant que rien n'est payé, ristourne sur la vente entière
        String credit = vendre(a, "PENDING", 4_000, "U1", "Binta");
        assertThat(points(a)).isZero();
        mvc.perform(put("/command/settle/" + credit).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountPaid\":1000,\"paymentMethod\":\"Espèces\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.pointsAttribues").value(100.0))
                .andExpect(jsonPath("$.ristourne").value(80.0));
        assertThat(points(a)).isEqualTo(100.0);

        String vente = vendre(a, "Espèces", 2_000, "U1", "Binta");
        assertThat(points(a)).isEqualTo(300.0);
        mvc.perform(put("/command/" + vente + "/cancel")).andExpect(status().isOk());
        assertThat(points(a)).isEqualTo(100.0);
        JsonNode r = lire(mvc.perform(get("/fidelite/" + a + "/ristournes")));
        assertThat(r.get(0).get("nombreVentes").asLong()).isEqualTo(1);

        // la fiche envoyée par un téléphone rejoint celle créée par la vente, sans toucher aux points
        mvc.perform(post("/customer").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                        "id", "CUST-tel-" + tel, "numCust", tel, "customerName", "Awa", "codeStructure", a, "nombreDePoints", 9999))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.nombreDePoints").value(100.0))
                .andExpect(jsonPath("$.customerName").value("Awa"));
        assertThat(clients.findAllByNumCustAndCodeStructure(tel, a)).hasSize(1);

        // abonnement sans fidélité : réglages refusés et plus de points
        String sans = boutique(false);
        regler(sans, Map.of("pointsActifs", true, "pourcentagePoints", 5)).andExpect(status().isBadRequest());
        vendre(sans, "Espèces", 10_000, "U1", "Binta");
        assertThat(points(sans)).isZero();
        regler(a, Map.of("pointsActifs", true, "pourcentagePoints", 150)).andExpect(status().isBadRequest());
    }

    // ---

    private String boutique(boolean fidelite) {
        Structure s = new Structure();
        s.setNomStructure("Boutique " + UUID.randomUUID());
        s.setCodeStructure("F" + UUID.randomUUID().toString().substring(0, 5));
        s.setLoyaltyAccess(fidelite);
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

    private double points(String boutique) {
        return clients.findAllByNumCustAndCodeStructure(tel, boutique).stream()
                .mapToDouble(c -> c.getNombreDePoints() == null ? 0 : c.getNombreDePoints()).sum();
    }

    private JsonNode lire(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }
}
