package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.repo.AppUserRepo;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** « Mes informations » : nom librement ; e-mail avec le PIN, jamais celui d'un autre compte ; le numéro ne change pas. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class MesInformationsIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AppUserRepo users;
    @Autowired PasswordEncoder encodeur;
    @MockitoBean JavaMailSender mailSender;

    @Test
    void laPersonneChangeSonNomEtSonEmailMaisPasSonNumero() throws Exception {
        AppUser moi = compte("Awa", "4321", null);
        AppUser autre = compte("Autre", "1111", "autre-" + UUID.randomUUID().toString().substring(0, 6) + "@ex.com");
        try {
            // nom seul : pas de PIN
            envoyer(moi, "Awa Ouédraogo", moi.getUserPhone(), null, null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.userName").value("Awa Ouédraogo"));

            // un numéro envoyé (ancienne version de l'application) est ignoré : le numéro ne change pas
            envoyer(moi, "Awa Ouédraogo", numero(), null, "4321").andExpect(status().isOk())
                    .andExpect(jsonPath("$.userPhone").value(moi.getUserPhone()));
            assertThat(users.findById(moi.getId()).orElseThrow().getUserPhone()).isEqualTo(moi.getUserPhone());

            // e-mail : PIN obligatoire et juste
            String email = "awa-" + UUID.randomUUID().toString().substring(0, 6) + "@ex.com";
            envoyer(moi, "Awa Ouédraogo", null, email, null).andExpect(status().isUnauthorized());
            envoyer(moi, "Awa Ouédraogo", null, email, "0000").andExpect(status().isUnauthorized());
            envoyer(moi, "Awa Ouédraogo", null, email, "4321").andExpect(status().isOk());
            assertThat(users.findById(moi.getId()).orElseThrow().getUserEmail()).isEqualTo(email);

            // e-mail d'un autre compte : refusé ; nom vide refusé
            envoyer(moi, "Awa Ouédraogo", null, autre.getUserEmail(), "4321").andExpect(status().isBadRequest());
            envoyer(moi, " ", null, null, null).andExpect(status().isBadRequest());
        } finally {
            users.deleteAllById(List.of(moi.getId(), autre.getId()));
        }
    }

    private ResultActions envoyer(AppUser u, String nom, String tel, String email, String pin) throws Exception {
        Map<String, Object> corps = new HashMap<>();
        corps.put("userName", nom);
        if (tel != null) corps.put("userPhone", tel);
        corps.put("userEmail", email == null ? users.findById(u.getId()).orElseThrow().getUserEmail() : email);
        corps.put("pin", pin);
        return mvc.perform(put("/user/" + u.getId() + "/mes-informations").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(corps)));
    }

    private static String numero() {
        return "6" + String.format("%07d", Math.floorMod(System.nanoTime(), 10_000_000L));
    }

    private AppUser compte(String nom, String pin, String email) {
        AppUser u = new AppUser();
        u.setUserName(nom);
        u.setUserPhone(numero());
        u.setUserEmail(email);
        u.setUserPassword(encodeur.encode(pin));
        u.setUserProfile("Vente");
        return users.save(u);
    }
}
