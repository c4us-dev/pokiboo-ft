package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.repo.ProfilRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.repo.SubscriptionPlanRepo;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Un profil ne peut donner que ce que son offre inclut ; un business ne propose que les profils que son offre permet. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class ProfilOffreIntegrationTest {

    private static final String BASE = "/api/saas/plateforme/pokiboo";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProfilRepo profils;
    @Autowired SubscriptionPlanRepo plans;
    @Autowired StructureRepo structures;
    @MockitoBean JavaMailSender mailSender;

    private final String s = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    private final List<String> profilsCrees = new ArrayList<>();
    private final List<String> plansCrees = new ArrayList<>();
    private final List<String> business = new ArrayList<>();

    @AfterEach
    void menage() {
        profilsCrees.forEach(n -> profils.findByNomIgnoreCase(n).ifPresent(profils::delete));
        plansCrees.forEach(n -> plans.findByNameIgnoreCase(n).ifPresent(plans::delete));
        business.forEach(structures::deleteById);
    }

    @Test
    void unProfilNeRecoitQueLesFonctionnalitesDeSonOffre() throws Exception {
        String t = token();
        String offre = "ESSENTIEL " + s;
        long planId = lire(mvc.perform(auth(post(BASE + "/plans"), t, Map.of("nom", offre, "cout", 2000,
                        "tableauDeBord", true, "gestionEquipe", true))).andExpect(status().isCreated())).get("id").asLong();
        plansCrees.add(offre);
        JsonNode plan = lire(mvc.perform(auth(get(BASE + "/plans"), t, null)));
        List<String> exclues = new ArrayList<>();
        for (JsonNode p : plan) if (p.get("nom").asText().equals(offre)) p.get("fonctionnalitesExclues").forEach(c -> exclues.add(c.asText()));
        assertThat(exclues).containsExactlyInAnyOrder("FIDELITE", "ASSISTANT_IA", "MINI_TABLEAU_BORD");

        // Fidélité non incluse : refusé
        String nom = "Chef " + s;
        mvc.perform(auth(post(BASE + "/profils"), t, Map.of("nom", nom, "offre", offre, "fonctionnalites", List.of("CAISSE", "FIDELITE"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("n'inclut pas « Fidélité et ristourne »")));
        String id = lire(mvc.perform(auth(post(BASE + "/profils"), t, Map.of("nom", nom, "offre", offre.toLowerCase(),
                        "fonctionnalites", List.of("CAISSE", "EQUIPE", "TABLEAU_BORD"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.offre").value(offre))).get("id").asText();
        profilsCrees.add(nom);
        mvc.perform(auth(put(BASE + "/profils/" + id), t, Map.of("nom", nom, "offre", offre, "fonctionnalites", List.of("ASSISTANT_IA"))))
                .andExpect(status().isBadRequest());
        // désactiver le profil (sans les fonctionnalités) garde son offre
        mvc.perform(auth(put(BASE + "/profils/" + id), t, Map.of("nom", nom, "actif", false)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.offre").value(offre));
        mvc.perform(auth(post(BASE + "/profils"), t, Map.of("nom", "X " + s, "offre", "INCONNUE " + s, "fonctionnalites", List.of())))
                .andExpect(status().isBadRequest());

        // l'offre perd la gestion d'équipe et change de nom : le profil suit
        String renomme = "ESSENTIEL+ " + s;
        mvc.perform(auth(put(BASE + "/plans/" + planId), t, Map.of("nom", renomme, "cout", 2000, "tableauDeBord", true)))
                .andExpect(status().isOk());
        plansCrees.add(renomme);
        var p = profils.findByNomIgnoreCase(nom).orElseThrow();
        assertThat(p.getOffre()).isEqualTo(renomme);
        assertThat(p.getFonctionnalites()).containsExactlyInAnyOrder("CAISSE", "TABLEAU_BORD");

        // une offre qui a des profils ne se supprime pas
        mvc.perform(auth(delete(BASE + "/plans/" + planId), t, null)).andExpect(status().isConflict());
    }

    @Test
    void unBusinessNeProposeQueLesProfilsQueSonOffrePermet() throws Exception {
        String t = token();
        String fidele = "Fidelite " + s;
        mvc.perform(auth(post(BASE + "/profils"), t, Map.of("nom", fidele, "fonctionnalites", List.of("CAISSE", "FIDELITE"))))
                .andExpect(status().isCreated());
        profilsCrees.add(fidele);

        Structure sans = business(false);
        Structure avec = business(true);
        assertThat(noms(mvc.perform(get("/profil")))).contains(fidele, "Vente");
        assertThat(noms(mvc.perform(get("/profil").param("business", sans.getIdStructure())))).doesNotContain(fidele).contains("Vente");
        assertThat(noms(mvc.perform(get("/profil").param("business", avec.getCodeStructure())))).contains(fidele);

        // un ancien écran qui envoie quand même ce profil est refusé
        mvc.perform(post("/user").param("codeStructure", sans.getCodeStructure()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("userName", "Membre " + s, "userPhone", "5" + System.nanoTime() % 100000000,
                                "userPassword", "1234", "userProfile", fidele))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("n'inclut pas")));
    }

    private Structure business(boolean fidelite) {
        Structure b = new Structure();
        b.setNomStructure("Biz " + s);
        b.setCodeStructure("PO" + UUID.randomUUID().toString().substring(0, 6).toUpperCase());
        b.setLoyaltyAccess(fidelite);
        b.setUserManagement(true);
        b = structures.save(b);
        business.add(b.getIdStructure());
        return b;
    }

    private List<String> noms(ResultActions r) throws Exception {
        return lire(r.andExpect(status().isOk())).findValuesAsText("nom");
    }

    private String token() throws Exception {
        String body = json.writeValueAsString(Map.of("email", "root@pokiboo.test", "motDePasse", "motdepasse-super-admin"));
        return lire(mvc.perform(post("/api/saas/auth/connexion").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())).get("token").asText();
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder r, String token, Object corps) throws Exception {
        r.header("Authorization", "Bearer " + token);
        if (corps != null) r.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(corps));
        return r;
    }

    private JsonNode lire(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }
}
