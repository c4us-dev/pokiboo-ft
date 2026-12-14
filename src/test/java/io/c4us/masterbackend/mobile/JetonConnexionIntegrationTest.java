package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.repo.AppUserRepo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Jeton de connexion Pokiboo en mode transition (défaut) : vérifié quand il est présent. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class JetonConnexionIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired AppUserRepo repo;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;
    @MockitoBean JavaMailSender mailSender;

    private final List<String> crees = new ArrayList<>();

    @AfterEach
    void supprimer() {
        repo.deleteAllById(crees);
    }

    private AppUser compte(String pin, String profil) {
        AppUser u = new AppUser();
        u.setUserName("Jeton " + UUID.randomUUID().toString().substring(0, 6));
        u.setUserPhone("5" + String.valueOf(System.nanoTime()).substring(6));
        u.setUserPassword(encoder.encode(pin));
        u.setFirstLogin(false);
        u.setActive(true);
        u.setUserProfile(profil);
        u = repo.save(u);
        crees.add(u.getId());
        return u;
    }

    private ResultActions connexion(AppUser u, String pin) throws Exception {
        return mvc.perform(post("/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"" + u.getUserPhone() + "\",\"password\":\"" + pin + "\"}"));
    }

    private String jeton(AppUser u, String pin) throws Exception {
        JsonNode r = json.readTree(connexion(u, pin).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(r.get("token").asText()).isNotBlank();
        return r.get("token").asText();
    }

    private static String bearer(String jeton) {
        return "Bearer " + jeton;
    }

    @Test
    void laConnexionDonneUnJetonQuiIdentifieLaPersonne() throws Exception {
        AppUser a = compte("1234", "Vente");
        AppUser b = compte("5678", "Vente");
        String ja = jeton(a, "1234");

        // ressource personnelle : la sienne oui, celle d'un autre non
        mvc.perform(get("/user/" + a.getId() + "/code-validation").header("Authorization", bearer(ja))).andExpect(status().isOk());
        mvc.perform(get("/user/" + b.getId() + "/code-validation").header("Authorization", bearer(ja)))
                .andExpect(status().isForbidden());
        // renouvellement
        mvc.perform(post("/user/jeton").header("Authorization", bearer(ja))).andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());
        // transition : sans jeton, les anciennes applications passent encore
        mvc.perform(get("/user/" + b.getId() + "/code-validation")).andExpect(status().isOk());
        mvc.perform(post("/user/jeton")).andExpect(status().isUnauthorized());
    }

    @Test
    void unJetonFauxOuRevoqueEstRefuse() throws Exception {
        AppUser a = compte("1234", "Vente");
        String ja = jeton(a, "1234");

        mvc.perform(get("/user/" + a.getId() + "/code-validation").header("Authorization", bearer(ja + "x")))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SESSION_EXPIREE"));
        // un vieux jeton n'empêche pas de se reconnecter
        mvc.perform(post("/user/login").header("Authorization", bearer("faux")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"" + a.getUserPhone() + "\",\"password\":\"1234\"}")).andExpect(status().isOk());

        // nouveau PIN : l'ancien jeton ne vaut plus, le nouveau oui
        String nouveau = json.readTree(mvc.perform(patch("/user/reset-password/" + a.getId()).header("Authorization", bearer(ja))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"oldPassword\":\"1234\",\"newPassword\":\"4321\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("token").asText();
        mvc.perform(get("/user/" + a.getId() + "/code-validation").header("Authorization", bearer(ja)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/user/" + a.getId() + "/code-validation").header("Authorization", bearer(nouveau)))
                .andExpect(status().isOk());

        // compte désactivé : jeton refusé
        AppUser d = repo.findById(a.getId()).orElseThrow();
        d.setActive(false);
        repo.save(d);
        mvc.perform(get("/user/" + a.getId() + "/code-validation").header("Authorization", bearer(nouveau)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void cinqCodesFauxBloquentLaConnexion() throws Exception {
        AppUser a = compte("1234", "Vente");
        for (int i = 1; i <= 4; i++) connexion(a, "0000").andExpect(status().isUnauthorized());
        connexion(a, "0000").andExpect(status().isTooManyRequests());
        // même le bon code est refusé pendant le blocage
        connexion(a, "1234").andExpect(status().isTooManyRequests())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Réessayez dans")));
        // fin du blocage : le bon code passe et remet le compteur à zéro
        AppUser u = repo.findById(a.getId()).orElseThrow();
        u.setPinBloqueJusqua(java.time.LocalDateTime.now().minusSeconds(1));
        repo.save(u);
        connexion(a, "1234").andExpect(status().isOk());
        assertThat(repo.findById(a.getId()).orElseThrow().getPinEchecs()).isZero();
    }

    @Test
    void onNAgitPasAuNomDUnAutre() throws Exception {
        AppUser vendeur = compte("1234", "Vente");
        AppUser gerant = compte("5678", "Gérant");
        String jv = jeton(vendeur, "1234");
        mvc.perform(put("/command/inexistante/cancel").header("Authorization", bearer(jv))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":\"" + gerant.getId() + "\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/paie/paiements/inexistant").param("userId", gerant.getId()).header("Authorization", bearer(jv)))
                .andExpect(status().isForbidden());
    }
}
