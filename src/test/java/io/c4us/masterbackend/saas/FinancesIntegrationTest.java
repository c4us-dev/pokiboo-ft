package io.c4us.masterbackend.saas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Totaux par formulaire, paiements manuels, solde, demandes de retrait et fiche organisation (super-admin). */
@SpringBootTest(properties = {
        "app.superadmin.email=root-fin@plateforme.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "app.storage.dir=target/test-data",
        "logging.level.org.springframework.web=INFO",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class FinancesIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean JavaMailSender mailSender;

    private final String sfx = UUID.randomUUID().toString().substring(0, 8);

    @Test
    void soldeEtRetraits() throws Exception {
        String root = token(post("/api/saas/auth/connexion"), Map.of("email", "root-fin@plateforme.test",
                "motDePasse", "motdepasse-super-admin"), 200);
        // Commission personnalisée pour ne pas dépendre des paramètres globaux : 0 fixe + 10 %
        String a = token(post("/api/saas/auth/inscription"), Map.of("nomOrganisation", "Fin A " + sfx, "nom", "A",
                "email", "fa-" + sfx + "@t.io", "motDePasse", "motdepasse123"), 201);
        String b = token(post("/api/saas/auth/inscription"), Map.of("nomOrganisation", "Fin B " + sfx, "nom", "B",
                "email", "fb-" + sfx + "@t.io", "motDePasse", "motdepasse123"), 201);
        JsonNode orgA = lire(call(get("/api/saas/org"), a, null));
        String orgId = orgA.get("id").asText(), slug = orgA.get("slug").asText();
        call(put("/api/saas/plateforme/organisations/" + orgId + "/commission"), root,
                Map.of("commissionFixe", 0, "commissionPourcentage", 10)).andExpect(status().isOk());

        // Deux formulaires : payant (10 000) et gratuit
        String payant = creerFormulaire(a, "Payant " + sfx, 10000);
        String gratuit = creerFormulaire(a, "Gratuit " + sfx, 0);
        String url = "/api/public/f/" + slug + "/";
        String s1 = inscrire(url + slugDe(a, payant), "un@x.io");
        inscrire(url + slugDe(a, payant), "deux@x.io");
        String g1 = inscrire(url + slugDe(a, gratuit), "trois@x.io");

        // Totaux par formulaire
        JsonNode liste = lire(call(get("/api/saas/org/formulaires"), a, null));
        JsonNode fp = trouver(liste, payant);
        assertThat(fp.get("inscriptions").asLong()).isEqualTo(2);
        assertThat(fp.get("montant").decimalValue()).isEqualByComparingTo("20000");
        assertThat(fp.get("commission").decimalValue()).isEqualByComparingTo("2000");
        assertThat(trouver(liste, gratuit).get("inscriptions").asLong()).isEqualTo(1);

        // Rien de payé : solde 0, retrait refusé
        call(get("/api/saas/org/finances"), a, null).andExpect(jsonPath("$.disponible").value(0));
        call(post("/api/saas/org/retraits"), a, retrait(1000)).andExpect(status().isBadRequest());

        // Paiement manuel par la plateforme ; gratuit non encaissable ; organisation sans droit
        call(patch("/api/saas/plateforme/inscriptions/" + s1 + "/paiement"), a, Map.of("payee", true))
                .andExpect(status().isForbidden());
        call(patch("/api/saas/plateforme/inscriptions/" + g1 + "/paiement"), root, Map.of("payee", true))
                .andExpect(status().isBadRequest());
        call(patch("/api/saas/plateforme/inscriptions/" + s1 + "/paiement"), root, Map.of("payee", true, "reference", "OM-123"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.referencePaiement").value("OM-123"));
        call(get("/api/saas/org/finances"), a, null)
                .andExpect(jsonPath("$.montantPaye").value(10000.0))
                .andExpect(jsonPath("$.netPaye").value(9000.0))
                .andExpect(jsonPath("$.disponible").value(9000.0));

        // Une inscription payée ne peut pas être annulée par l'organisation
        call(patch("/api/saas/org/inscriptions/" + s1 + "/statut"), a, Map.of("statut", "ANNULEE"))
                .andExpect(status().isBadRequest());

        // Retraits : au-delà du solde refusé, puis 6 000 demandés -> 3 000 disponibles
        call(post("/api/saas/org/retraits"), a, retrait(9001)).andExpect(status().isBadRequest());
        String r1 = lire(call(post("/api/saas/org/retraits"), a, retrait(6000)).andExpect(status().isCreated())).get("id").asText();
        call(get("/api/saas/org/finances"), a, null)
                .andExpect(jsonPath("$.enCours").value(6000.0)).andExpect(jsonPath("$.disponible").value(3000.0));
        call(post("/api/saas/org/retraits"), a, retrait(3001)).andExpect(status().isBadRequest());
        // Le paiement ne peut plus être retiré : la somme est engagée
        call(patch("/api/saas/plateforme/inscriptions/" + s1 + "/paiement"), root, Map.of("payee", false))
                .andExpect(status().isBadRequest());

        // Isolation : B ne voit pas et ne peut pas annuler la demande de A
        call(patch("/api/saas/org/retraits/" + r1 + "/annulation"), b, null).andExpect(status().isNotFound());
        assertThat(lire(call(get("/api/saas/org/retraits"), b, null)).size()).isZero();

        // Plateforme : demande visible, refus sans motif impossible, puis paiement
        assertThat(lire(call(get("/api/saas/plateforme/retraits?statut=DEMANDE"), root, null)).findValuesAsText("id")).contains(r1);
        call(patch("/api/saas/plateforme/retraits/" + r1), root, Map.of("statut", "REFUSE")).andExpect(status().isBadRequest());
        call(patch("/api/saas/plateforme/retraits/" + r1), root, Map.of("statut", "PAYE", "reference", "TX-9"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.statut").value("PAYE"));
        call(patch("/api/saas/plateforme/retraits/" + r1), root, Map.of("statut", "REFUSE", "motif", "x"))
                .andExpect(status().isBadRequest());
        call(get("/api/saas/org/finances"), a, null)
                .andExpect(jsonPath("$.retire").value(6000.0)).andExpect(jsonPath("$.disponible").value(3000.0));

        // Une demande refusée rend la somme ; une demande annulée aussi
        String r2 = lire(call(post("/api/saas/org/retraits"), a, retrait(3000)).andExpect(status().isCreated())).get("id").asText();
        call(patch("/api/saas/plateforme/retraits/" + r2), root, Map.of("statut", "REFUSE", "motif", "Numéro invalide"))
                .andExpect(status().isOk());
        String r3 = lire(call(post("/api/saas/org/retraits"), a, retrait(3000)).andExpect(status().isCreated())).get("id").asText();
        call(patch("/api/saas/org/retraits/" + r3 + "/annulation"), a, null).andExpect(jsonPath("$.statut").value("ANNULE"));
        call(get("/api/saas/org/finances"), a, null).andExpect(jsonPath("$.disponible").value(3000.0));

        // Fiche organisation (super-admin) et inscriptions d'un formulaire
        JsonNode d = lire(call(get("/api/saas/plateforme/organisations/" + orgId), root, null).andExpect(status().isOk()));
        assertThat(d.get("comptes").size()).isEqualTo(1);
        assertThat(d.get("formulaires").size()).isEqualTo(2);
        assertThat(d.get("retraits").size()).isEqualTo(3);
        assertThat(d.get("finances").get("disponible").decimalValue()).isEqualByComparingTo("3000");
        call(get("/api/saas/plateforme/organisations/" + orgId + "/formulaires/" + payant + "/inscriptions"), root, null)
                .andExpect(jsonPath("$.totalElements").value(2));
        JsonNode resume = lire(call(get("/api/saas/plateforme/organisations"), root, null));
        for (JsonNode r : resume) {
            if (r.get("organisation").get("id").asText().equals(orgId)) {
                assertThat(r.get("formulaires").asLong()).isEqualTo(2);
                assertThat(r.get("inscriptions").asLong()).isEqualTo(3);
            }
        }
        call(get("/api/saas/plateforme/organisations/" + orgId), a, null).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ outils

    private String creerFormulaire(String t, String titre, int prix) throws Exception {
        Map<String, Object> f = Map.of("titre", titre, "prix", prix, "champs", java.util.List.of(
                Map.of("cle", "email", "libelle", "Email", "type", "EMAIL", "requis", true)));
        String id = lire(call(post("/api/saas/org/formulaires"), t, f).andExpect(status().isCreated())).get("id").asText();
        call(patch("/api/saas/org/formulaires/" + id + "/statut"), t, Map.of("statut", "PUBLIE")).andExpect(status().isOk());
        return id;
    }

    private String slugDe(String t, String id) throws Exception {
        return lire(call(get("/api/saas/org/formulaires/" + id), t, null)).get("slug").asText();
    }

    private String inscrire(String url, String email) throws Exception {
        return lire(mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("donnees", Map.of("email", email)))))
                .andExpect(status().isCreated())).get("id").asText();
    }

    private static Map<String, Object> retrait(int montant) {
        return Map.of("montant", montant, "moyen", "ORANGE_MONEY", "numero", "70000000", "titulaire", "Test");
    }

    private static JsonNode trouver(JsonNode liste, String id) {
        for (JsonNode n : liste) if (n.get("id").asText().equals(id)) return n;
        throw new AssertionError("formulaire absent : " + id);
    }

    private String token(MockHttpServletRequestBuilder r, Map<String, Object> body, int attendu) throws Exception {
        return lire(mvc.perform(r.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().is(attendu))).get("token").asText();
    }

    private ResultActions call(MockHttpServletRequestBuilder r, String token, Object body) throws Exception {
        r.header("Authorization", "Bearer " + token);
        if (body != null) r.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(r);
    }

    private JsonNode lire(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }
}
