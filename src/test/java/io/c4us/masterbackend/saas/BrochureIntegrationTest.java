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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Détails de formation, réseaux sociaux, visuel de partage et page Open Graph. */
@SpringBootTest(properties = {
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "app.storage.dir=target/test-data",
        "app.api-url=https://api.exemple.test",
        "app.front-url=https://inscription.exemple.test",
        "logging.level.org.springframework.web=INFO",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class BrochureIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean JavaMailSender mailSender;

    @Test
    void brochureEtPartage() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 8);
        String t = lire(mvc.perform(post("/api/saas/auth/inscription").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("nomOrganisation", "Brochure " + sfx, "nom", "A",
                        "email", "br-" + sfx + "@t.io", "motDePasse", "motdepasse123"))))
                .andExpect(status().isCreated())).get("token").asText();

        // Réseaux : lien sans schéma complété, javascript: refusé
        call(put("/api/saas/org"), t, Map.of("nom", "Brochure <b>" + sfx + "</b>",
                "reseaux", Map.of("facebook", "facebook.com/c4us", "whatsapp", "+226 70 00 00 00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reseaux.facebook").value("https://facebook.com/c4us"))
                .andExpect(jsonPath("$.reseaux.whatsapp").value("+226 70 00 00 00"));
        call(put("/api/saas/org"), t, Map.of("nom", "X", "reseaux", Map.of("siteWeb", "javascript:alert(1)")))
                .andExpect(status().isBadRequest());

        // Formulaire avec détails de formation
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("accroche", "Maîtrisez la collecte \"terrain\" <vite>");
        details.put("dateDebut", "2027-03-10");
        details.put("dateFin", "2027-03-12");
        details.put("modalite", "PRESENTIEL");
        details.put("lieu", "Ouagadougou");
        details.put("programme", "Jour 1 : bases\nJour 2 : formulaires\nJour 3 : déploiement");
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("titre", "Formation Kobo");
        f.put("prix", 15000);
        f.put("champs", List.of(Map.of("cle", "email", "libelle", "Email", "type", "EMAIL", "requis", true)));
        f.put("details", details);
        JsonNode cree = lire(call(post("/api/saas/org/formulaires"), t, f).andExpect(status().isCreated()));
        String id = cree.get("id").asText(), slug = cree.get("slug").asText();
        assertThat(cree.get("details").get("dateDebut").asText()).isEqualTo("2027-03-10");
        assertThat(cree.get("urlPartage").asText()).isEqualTo("https://api.exemple.test/api/public/partage/brochure-" + sfx + "/" + slug);

        // Dates incohérentes refusées
        details.put("dateFin", "2027-03-01");
        call(put("/api/saas/org/formulaires/" + id), t, f).andExpect(status().isBadRequest());

        // Brouillon : ni formulaire public ni page de partage
        String orgSlug = "brochure-" + sfx;
        mvc.perform(get("/api/public/partage/" + orgSlug + "/" + slug)).andExpect(status().isNotFound());
        call(patch("/api/saas/org/formulaires/" + id + "/statut"), t, Map.of("statut", "PUBLIE")).andExpect(status().isOk());

        // Vue publique : détails relus depuis la base (JSON) + réseaux
        mvc.perform(get("/api/public/f/" + orgSlug + "/" + slug)).andExpect(status().isOk())
                .andExpect(jsonPath("$.details.lieu").value("Ouagadougou"))
                .andExpect(jsonPath("$.details.dateFin").value("2027-03-12"))
                .andExpect(jsonPath("$.reseaux.facebook").value("https://facebook.com/c4us"));

        // Visuel de partage
        String affiche = lire(mvc.perform(multipart("/api/saas/org/formulaires/" + id + "/affiche")
                        .file(new MockMultipartFile("fichier", "a.jpg", "image/jpeg", image("jpg")))
                        .header("Authorization", "Bearer " + t)).andExpect(status().isOk())).get("afficheUrl").asText();
        assertThat(affiche).startsWith("https://api.exemple.test/api/public/logos/").endsWith(".jpg");

        // Page Open Graph : balises, image, redirection, contenu échappé
        String html = mvc.perform(get("/api/public/partage/" + orgSlug + "/" + slug))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html)
                .contains("<meta property=\"og:title\" content=\"Formation Kobo\">")
                .contains("<meta property=\"og:image\" content=\"" + affiche + "\">")
                .contains("Du 10 mars 2027 au 12 mars 2027 · Ouagadougou")
                .contains("url=https://inscription.exemple.test/f/" + orgSlug + "/" + slug)
                .contains("&lt;b&gt;").contains("&quot;terrain&quot;")
                .doesNotContain("<b>").doesNotContain("<vite>");
    }

    private ResultActions call(MockHttpServletRequestBuilder r, String token, Object body) throws Exception {
        r.header("Authorization", "Bearer " + token);
        if (body != null) r.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(r);
    }

    private JsonNode lire(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static byte[] image(String format) throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(108, 135, BufferedImage.TYPE_INT_RGB), format, out);
        return out.toByteArray();
    }
}
