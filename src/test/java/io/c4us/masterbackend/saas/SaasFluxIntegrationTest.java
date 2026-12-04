package io.c4us.masterbackend.saas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Parcours complet : inscription d'organisation, formulaire, soumissions publiques, isolation, super-admin. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@plateforme.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "app.storage.dir=target/test-data",
        "logging.level.org.springframework.web=INFO",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class SaasFluxIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean JavaMailSender mailSender;

    private final String suffixe = UUID.randomUUID().toString().substring(0, 8);

    @Test
    void parcoursComplet() throws Exception {
        // --- super-admin : commission 100 fixe + 10 %
        String superToken = connexion("root@plateforme.test", "motdepasse-super-admin");
        mvc.perform(auth(put("/api/saas/plateforme/parametres"), superToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"commissionFixe\":100,\"commissionPourcentage\":10,\"devise\":\"XOF\"}"))
                .andExpect(status().isOk());

        // --- deux organisations
        String tokenA = inscrireOrg("Ecole A " + suffixe, "a-" + suffixe + "@test.io");
        String tokenB = inscrireOrg("Ecole B " + suffixe, "b-" + suffixe + "@test.io");
        String slugA = lire(mvc.perform(auth(get("/api/saas/org"), tokenA))).get("slug").asText();

        // --- logo
        mvc.perform(auth(multipart("/api/saas/org/logo").file(new MockMultipartFile("fichier", "l.png", "image/png", png())), tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.logoUrl").value(org.hamcrest.Matchers.containsString("/api/public/logos/")));
        mvc.perform(auth(multipart("/api/saas/org/logo").file(new MockMultipartFile("fichier", "x.svg", "image/svg+xml", "<svg/>".getBytes())), tokenA))
                .andExpect(status().isBadRequest());

        // --- formulaire payant (5000), capacité 2
        String formulaire = """
                {"titre":"Atelier Data","prix":5000,"capacite":2,"champs":[
                  {"cle":"nom","libelle":"Nom","type":"TEXTE","requis":true},
                  {"cle":"email","libelle":"Email","type":"EMAIL","requis":true},
                  {"cle":"niveau","libelle":"Niveau","type":"LISTE","requis":true,"options":["Débutant","Avancé"]}]}""";
        JsonNode f = lire(mvc.perform(auth(post("/api/saas/org/formulaires"), tokenA)
                .contentType(MediaType.APPLICATION_JSON).content(formulaire)).andExpect(status().isCreated()));
        String id = f.get("id").asText();
        String url = "/api/public/f/" + slugA + "/" + f.get("slug").asText();

        // brouillon : invisible publiquement
        mvc.perform(get(url)).andExpect(status().isNotFound());
        mvc.perform(auth(patch("/api/saas/org/formulaires/" + id + "/statut"), tokenA)
                .contentType(MediaType.APPLICATION_JSON).content("{\"statut\":\"PUBLIE\"}")).andExpect(status().isOk());
        mvc.perform(get(url)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ouvert").value(true))
                .andExpect(jsonPath("$.champs.length()").value(3));

        // --- logo propre au formulaire : remplace celui de l'organisation, puis repli après suppression
        String logoOrg = lire(mvc.perform(auth(get("/api/saas/org"), tokenA))).get("logoUrl").asText();
        mvc.perform(get(url)).andExpect(jsonPath("$.logoUrl").value(logoOrg));
        String logoForm = lire(mvc.perform(auth(multipart("/api/saas/org/formulaires/" + id + "/logo")
                        .file(new MockMultipartFile("fichier", "f.png", "image/png", png())), tokenA))
                .andExpect(status().isOk())).get("logoUrl").asText();
        assertThat(logoForm).contains("/api/public/logos/").isNotEqualTo(logoOrg);
        mvc.perform(get(url)).andExpect(jsonPath("$.logoUrl").value(logoForm));
        mvc.perform(auth(multipart("/api/saas/org/formulaires/" + id + "/logo")
                        .file(new MockMultipartFile("fichier", "f.png", "image/png", png())), tokenB))
                .andExpect(status().isNotFound());
        mvc.perform(auth(delete("/api/saas/org/formulaires/" + id + "/logo"), tokenA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.logoUrl").doesNotExist());
        mvc.perform(get(url)).andExpect(jsonPath("$.logoUrl").value(logoOrg));

        // --- soumissions publiques
        soumettre(url, Map.of("nom", "Awa", "email", "awa@ex.com", "niveau", "Avancé")).andExpect(status().isCreated());
        soumettre(url, Map.of("nom", "Awa", "email", "AWA@ex.com", "niveau", "Avancé")).andExpect(status().isConflict());
        soumettre(url, Map.of("nom", "Moussa", "email", "moussa@ex.com", "niveau", "Expert")).andExpect(status().isBadRequest());
        soumettre(url, Map.of("nom", "Moussa", "email", "moussa@ex.com", "niveau", "Débutant")).andExpect(status().isCreated());
        soumettre(url, Map.of("nom", "Ines", "email", "ines@ex.com", "niveau", "Débutant"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("maximum")));

        // --- espace organisation
        mvc.perform(auth(get("/api/saas/org/formulaires/" + id + "/inscriptions"), tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].commission").value(600.0));   // 100 + 10 % de 5000
        String csv = mvc.perform(auth(get("/api/saas/org/formulaires/" + id + "/inscriptions.csv"), tokenA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(csv).contains("\"Nom\";\"Email\";\"Niveau\"").contains("moussa@ex.com");
        mvc.perform(auth(get("/api/saas/org/stats"), tokenA))
                .andExpect(jsonPath("$.inscriptions").value(2))
                .andExpect(jsonPath("$.commissionDue").value(1200.0));

        // --- isolation et rôles
        mvc.perform(auth(get("/api/saas/org/formulaires/" + id), tokenB)).andExpect(status().isNotFound());
        mvc.perform(auth(get("/api/saas/org/formulaires/" + id + "/inscriptions.csv"), tokenB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/saas/org/formulaires")).andExpect(status().isUnauthorized());
        mvc.perform(auth(get("/api/saas/plateforme/stats"), tokenA)).andExpect(status().isForbidden());
        mvc.perform(auth(get("/api/saas/org/formulaires"), superToken)).andExpect(status().isForbidden());

        // --- super-admin : stats et suspension
        JsonNode stats = lire(mvc.perform(auth(get("/api/saas/plateforme/stats"), superToken)).andExpect(status().isOk()));
        assertThat(stats.get("parOrganisation").findValuesAsText("slug")).contains(slugA);
        String orgIdA = lire(mvc.perform(auth(get("/api/saas/org"), tokenA))).get("id").asText();
        mvc.perform(auth(patch("/api/saas/plateforme/organisations/" + orgIdA + "/statut"), superToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"statut\":\"SUSPENDUE\"}")).andExpect(status().isOk());
        mvc.perform(get(url)).andExpect(status().isNotFound());
    }

    private String inscrireOrg(String nom, String email) throws Exception {
        String body = json.writeValueAsString(Map.of("nomOrganisation", nom, "nom", "Admin", "email", email,
                "motDePasse", "motdepasse123"));
        return lire(mvc.perform(post("/api/saas/auth/inscription").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())).get("token").asText();
    }

    private String connexion(String email, String mdp) throws Exception {
        String body = json.writeValueAsString(Map.of("email", email, "motDePasse", mdp));
        return lire(mvc.perform(post("/api/saas/auth/connexion").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())).get("token").asText();
    }

    private org.springframework.test.web.servlet.ResultActions soumettre(String url, Map<String, Object> donnees) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("donnees", donnees))));
    }

    private static MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder r, String token) {
        return r.header("Authorization", "Bearer " + token);
    }

    private JsonNode lire(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private static byte[] png() throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }
}
