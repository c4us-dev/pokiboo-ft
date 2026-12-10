package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.repo.ModePaiementStructureRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.saas.service.LogoStorage;
import io.c4us.masterbackend.service.ModePaiementBootstrap;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Modes de paiement : catalogue du super-admin et choix de chaque commerce. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class ModePaiementIntegrationTest {

    private static final String ADMIN = "/api/saas/plateforme/pokiboo/modes-paiement";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StructureRepo structures;
    @Autowired ModePaiementStructureRepo choixRepo;
    @Autowired LogoStorage logos;
    @Autowired ModePaiementBootstrap bootstrap;
    @MockitoBean JavaMailSender mailSender;

    private final String s = UUID.randomUUID().toString().substring(0, 6);

    @Test
    void lesModesHistoriquesSontCreesAvecLeursLogos() throws Exception {
        // liste complète (masqués compris) : la base de test est partagée avec d'autres essais
        JsonNode tous = lire(mvc.perform(auth(get(ADMIN), token(), null)).andExpect(status().isOk()));
        assertThat(tous.findValuesAsText("nom")).contains("Espèces", "Orange Money", "Moov Money", "Wave", "SANK");
        mvc.perform(get("/modepaiement")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].actif").doesNotExist());
        String logo = null;
        for (JsonNode m : tous) if (m.get("nom").asText().equals("Orange Money")) logo = m.get("logoUrl").asText();
        assertThat(logo).startsWith("/modepaiement/logo/");
        mvc.perform(get(logo)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age")));
        mvc.perform(get("/modepaiement/logo/..%2F..%2Fetc%2Fpasswd")).andExpect(status().is4xxClientError());
        mvc.perform(get("/modepaiement/logo/inconnu.png")).andExpect(status().isNotFound());
    }

    @Test
    void unLogoDeDepartPerduEstRecreeAuDemarrage() throws Exception {
        String t = token();
        String avant = logoDe(t, "Moov Money");
        logos.supprimer(avant.substring(avant.lastIndexOf('/') + 1)); // dossier de stockage perdu
        mvc.perform(get(avant)).andExpect(status().isNotFound());

        bootstrap.run(null);

        String apres = logoDe(t, "Moov Money");
        assertThat(apres).isNotEqualTo(avant);
        mvc.perform(get(apres)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG));
    }

    private String logoDe(String t, String nom) throws Exception {
        for (JsonNode m : lire(mvc.perform(auth(get(ADMIN), t, null)))) {
            if (m.get("nom").asText().equals(nom)) return m.get("logoUrl").asText();
        }
        throw new AssertionError(nom + " introuvable");
    }

    @Test
    void leSuperAdminGereLesModesEtLeursLogos() throws Exception {
        mvc.perform(get(ADMIN)).andExpect(status().isUnauthorized());
        String t = token();
        String id = lire(mvc.perform(auth(post(ADMIN), t, Map.of("nom", "  Telecel   Money " + s)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nom").value("Telecel Money " + s))
                .andExpect(jsonPath("$.actif").value(true))).get("id").asText();
        mvc.perform(auth(post(ADMIN), t, Map.of("nom", "telecel money " + s.toUpperCase()))).andExpect(status().isConflict());
        mvc.perform(auth(post(ADMIN), t, Map.of("nom", "Crédit client"))).andExpect(status().isBadRequest());

        String url = lire(mvc.perform(multipart(ADMIN + "/" + id + "/logo")
                        .file(new MockMultipartFile("file", "logo.png", "image/png", png()))
                        .with(r -> { r.setMethod("PUT"); return r; })
                        .header("Authorization", "Bearer " + t))
                .andExpect(status().isOk())).get("logoUrl").asText();
        mvc.perform(get(url)).andExpect(status().isOk());
        mvc.perform(multipart(ADMIN + "/" + id + "/logo")
                        .file(new MockMultipartFile("file", "logo.svg", "image/svg+xml", "<svg/>".getBytes()))
                        .with(r -> { r.setMethod("PUT"); return r; })
                        .header("Authorization", "Bearer " + t))
                .andExpect(status().isBadRequest());

        mvc.perform(auth(delete(ADMIN + "/" + id + "/logo"), t, null)).andExpect(jsonPath("$.logoUrl").isEmpty());
        mvc.perform(get(url)).andExpect(status().isNotFound());
        mvc.perform(auth(delete(ADMIN + "/" + id), t, null)).andExpect(status().isNoContent());
    }

    @Test
    void chaqueCommerceChoisitSesModes() throws Exception {
        String t = token();
        String a = creer(t, "Mode A " + s), b = creer(t, "Mode B " + s);
        String st = structure();

        // sans choix : tous les modes proposés sont disponibles
        JsonNode tous = lire(mvc.perform(get("/modepaiement/structure/" + st)).andExpect(status().isOk()));
        for (JsonNode m : tous) assertThat(m.get("disponible").asBoolean()).isTrue();

        mvc.perform(put("/modepaiement/structure/" + st).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + a + "\",\"inconnu\"]}")).andExpect(status().isOk());
        JsonNode choix = lire(mvc.perform(get("/modepaiement/structure/" + st)));
        assertThat(disponibles(choix)).containsExactly("Mode A " + s);

        mvc.perform(put("/modepaiement/structure/" + st).contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/modepaiement/structure/introuvable-" + s)).andExpect(status().isNotFound());

        // un mode choisi ne se supprime pas ; on le masque
        mvc.perform(auth(delete(ADMIN + "/" + a), t, null)).andExpect(status().isConflict());
        mvc.perform(auth(get(ADMIN), t, null)).andExpect(jsonPath("$[?(@.id == '" + a + "')].business").value(1));
        mvc.perform(auth(put(ADMIN + "/" + a), t, Map.of("nom", "Mode A " + s, "actif", false))).andExpect(status().isOk());
        JsonNode apres = lire(mvc.perform(get("/modepaiement/structure/" + st)));
        assertThat(apres.findValuesAsText("nom")).doesNotContain("Mode A " + s);
        // plus aucun mode choisi n'est proposé : le commerce retrouve tous les modes plutôt qu'aucun
        assertThat(disponibles(apres)).contains("Mode B " + s, "Espèces");

        mvc.perform(auth(delete(ADMIN + "/" + b), t, null)).andExpect(status().isNoContent());

        // ménage : la base de test est partagée
        choixRepo.deleteAll(choixRepo.findByStructureId(st));
        mvc.perform(auth(delete(ADMIN + "/" + a), t, null)).andExpect(status().isNoContent());
        structures.deleteById(st);
    }

    // ---

    private List<String> disponibles(JsonNode liste) {
        List<String> r = new java.util.ArrayList<>();
        for (JsonNode m : liste) if (m.get("disponible").asBoolean()) r.add(m.get("nom").asText());
        return r;
    }

    private String creer(String t, String nom) throws Exception {
        return lire(mvc.perform(auth(post(ADMIN), t, Map.of("nom", nom))).andExpect(status().isCreated())).get("id").asText();
    }

    private String structure() {
        Structure st = new Structure();
        st.setNomStructure("Business " + UUID.randomUUID());
        st.setCodeStructure("T" + s);
        return structures.save(st).getIdStructure();
    }

    private static byte[] png() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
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
