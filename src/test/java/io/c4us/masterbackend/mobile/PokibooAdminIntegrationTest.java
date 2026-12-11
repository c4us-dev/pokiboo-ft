package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.UserStructure;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.repo.UserStructureRepo;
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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Espace super-admin Pokiboo : référentiels, plans et suspension des structures. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class PokibooAdminIntegrationTest {

    private static final String BASE = "/api/saas/plateforme/pokiboo";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StructureRepo structures;
    @Autowired AppUserRepo users;
    @Autowired UserStructureRepo liens;
    @MockitoBean JavaMailSender mailSender;

    private final String s = UUID.randomUUID().toString().substring(0, 6);

    @Test
    void sansJetonSuperAdminToutEstRefuse() throws Exception {
        mvc.perform(get(BASE + "/types")).andExpect(status().isUnauthorized());
        mvc.perform(patch(BASE + "/structures/x/suspension").contentType(MediaType.APPLICATION_JSON)
                .content("{\"suspendue\":true}")).andExpect(status().isUnauthorized());
    }

    @Test
    void typesEtVilles() throws Exception {
        String t = token();
        String id = lire(mvc.perform(auth(post(BASE + "/types"), t, Map.of("nom", "  Boutique  " + s)))
                .andExpect(status().isCreated())).get("id").asText();
        mvc.perform(auth(post(BASE + "/types"), t, Map.of("nom", "boutique " + s.toUpperCase())))
                .andExpect(status().isConflict());

        Structure st = structure("Boutique " + s, "Koudougou " + s, "BASIC");
        Structure parId = structure(id, "Koudougou " + s, "BASIC"); // l'app mobile enregistre parfois l'identifiant
        // renommage répercuté sur la structure, utilisation comptée
        mvc.perform(auth(put(BASE + "/types/" + id), t, Map.of("nom", "Épicerie " + s, "actif", false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actif").value(false))
                .andExpect(jsonPath("$.utilisations").value(2));
        assertThat(structures.findById(st.getIdStructure()).orElseThrow().getTypeStructure()).isEqualTo("Épicerie " + s);
        mvc.perform(auth(get(BASE + "/structures"), t, null))
                .andExpect(jsonPath("$[?(@.id == '" + parId.getIdStructure() + "')].type").value("Épicerie " + s));
        // un type utilisé ne se supprime pas
        mvc.perform(auth(delete(BASE + "/types/" + id), t, null)).andExpect(status().isConflict());

        String ville = lire(mvc.perform(auth(post(BASE + "/villes"), t, Map.of("nom", "Banfora " + s)))
                .andExpect(status().isCreated())).get("id").asText();
        mvc.perform(auth(post(BASE + "/villes"), t, Map.of("nom", " "))).andExpect(status().isBadRequest());
        mvc.perform(auth(delete(BASE + "/villes/" + ville), t, null)).andExpect(status().isNoContent());
        mvc.perform(auth(get(BASE + "/villes"), t, null)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + ville + "')]").isEmpty());
    }

    @Test
    void plansEtChangementDePlan() throws Exception {
        String t = token();
        Map<String, Object> plan = Map.of("nom", "PRO " + s, "cout", 5000, "joursSouscription", 30,
                "produitsParBusiness", 200, "tableauDeBord", true, "gestionEquipe", true);
        long id = lire(mvc.perform(auth(post(BASE + "/plans"), t, plan)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.actif").value(true))
                .andExpect(jsonPath("$.produitsParBusiness").value(200))).get("id").asLong();
        mvc.perform(auth(post(BASE + "/plans"), t, Map.of("nom", "NEG " + s, "cout", -1)))
                .andExpect(status().isBadRequest());

        Structure st = structure("Boutique", "Ouagadougou", "BASIC");
        mvc.perform(auth(put(BASE + "/structures/" + st.getIdStructure() + "/plan"), t,
                        Map.of("plan", "PRO " + s, "finAbonnement", LocalDate.now().plusDays(90).toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("PRO " + s))
                .andExpect(jsonPath("$.finAbonnement").value(org.hamcrest.Matchers.startsWith(LocalDate.now().plusDays(90).toString())));
        Structure apres = structures.findById(st.getIdStructure()).orElseThrow();
        assertThat(apres.getNombreProdParBusiness()).isEqualTo(200);
        assertThat(apres.getUserManagement()).isTrue();

        // renommer le plan suit sur la structure ; il ne peut plus être supprimé
        mvc.perform(auth(put(BASE + "/plans/" + id), t, Map.of("nom", "PREMIUM " + s, "cout", 6000, "actif", false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.utilisations").value(1))
                .andExpect(jsonPath("$.actif").value(false));
        assertThat(structures.findById(st.getIdStructure()).orElseThrow().getPlanStructure()).isEqualTo("PREMIUM " + s);
        mvc.perform(auth(delete(BASE + "/plans/" + id), t, null)).andExpect(status().isConflict());
        mvc.perform(auth(put(BASE + "/structures/" + st.getIdStructure() + "/plan"), t,
                Map.of("plan", "PREMIUM " + s, "finAbonnement", "2020-01-01"))).andExpect(status().isBadRequest());
    }

    @Test
    void suspensionQueLeProprietaireNePeutPasLever() throws Exception {
        String t = token();
        Structure st = structure("Boutique", "Bobo-Dioulasso", "BASIC");

        mvc.perform(auth(get(BASE + "/structures"), t, null)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + st.getIdStructure() + "')].proprietaire").value("Awa " + s))
                .andExpect(jsonPath("$[?(@.id == '" + st.getIdStructure() + "')].membres").value(1));

        mvc.perform(auth(patch(BASE + "/structures/" + st.getIdStructure() + "/suspension"), t,
                        Map.of("suspendue", true, "motif", "Impayé")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suspendue").value(true))
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.motifSuspension").value("Impayé"));

        // l'app mobile voit la structure inactive et ne peut pas la réactiver elle-même
        mvc.perform(get("/structure/" + st.getIdStructure())).andExpect(status().isOk())
                .andExpect(jsonPath("$.suspendu").value(true));
        mvc.perform(patch("/structure/updateStatus/" + st.getIdStructure()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":true}")).andExpect(status().isBadRequest());
        assertThat(structures.findById(st.getIdStructure()).orElseThrow().isActive()).isFalse();

        mvc.perform(auth(patch(BASE + "/structures/" + st.getIdStructure() + "/suspension"), t, Map.of("suspendue", false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suspendue").value(false))
                .andExpect(jsonPath("$.active").value(true));
        mvc.perform(patch("/structure/updateStatus/" + st.getIdStructure()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false}")).andExpect(status().isOk());
    }

    private Structure structure(String type, String ville, String plan) {
        AppUser u = new AppUser();
        u.setUserName("Awa " + s);
        u.setUserPhone("7" + Math.abs(UUID.randomUUID().getLeastSignificantBits() % 10_000_000));
        u.setUserProfile("Administrateur");
        u.setUserPassword("x");
        u = users.save(u);
        Structure st = new Structure();
        st.setNomStructure("Business " + UUID.randomUUID());
        st.setTypeStructure(type);
        st.setVilleStructure(ville);
        st.setPlanStructure(plan);
        st.setCodeStructure("T" + s);
        st = structures.save(st);
        UserStructure lien = new UserStructure();
        lien.setUser(u);
        lien.setStructure(st);
        lien.setRoleInStructure("PROPRIETAIRE");
        lien.setDeleted(false);
        lien.setUpdatedAt(LocalDateTime.now());
        liens.save(lien);
        return st;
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
