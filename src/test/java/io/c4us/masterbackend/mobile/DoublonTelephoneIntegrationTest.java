package io.c4us.masterbackend.mobile;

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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Deux comptes avec le même numéro (créés avant la correction) : la connexion ne doit plus planter. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class DoublonTelephoneIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired AppUserRepo repo;
    @Autowired PasswordEncoder encoder;
    @MockitoBean JavaMailSender mailSender;

    private final List<String> crees = new ArrayList<>();

    @AfterEach
    void supprimer() {
        repo.deleteAllById(crees);
    }

    private AppUser compte(String nom, String tel, String pin) {
        AppUser u = new AppUser();
        u.setUserName(nom);
        u.setUserPhone(tel);
        u.setUserPassword(encoder.encode(pin));
        u.setFirstLogin(false);
        u.setActive(true);
        u.setUserProfile("ADMIN");
        u = repo.save(u);
        crees.add(u.getId());
        return u;
    }

    private ResultActions connexion(String id, String pin) throws Exception {
        return mvc.perform(post("/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"" + id + "\",\"password\":\"" + pin + "\"}"));
    }

    @Test
    void laConnexionChoisitLeCompteDontLePinCorrespond() throws Exception {
        String tel = "7" + UUID.randomUUID().toString().replaceAll("\\D", "").substring(0, 7);
        AppUser a = compte("Doublon A", tel, "1111");
        AppUser b = compte("Doublon B", tel, "2222");

        connexion(tel, "1111").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(a.getId()));
        connexion(tel, "2222").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(b.getId()));
        connexion(tel, "3333").andExpect(status().isUnauthorized());
    }

    @Test
    void onNePeutPasDonnerAUnMembreUnNumeroDejaPris() throws Exception {
        String tel = "7" + UUID.randomUUID().toString().replaceAll("\\D", "").substring(0, 7);
        compte("Titulaire", tel, "1111");
        AppUser autre = compte("Autre", tel + "9", "2222");

        mvc.perform(put("/user/update/" + autre.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userName\":\"Autre\",\"userPhone\":\" " + tel + " \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("déjà utilisé")));
        // Son propre numéro reste accepté
        mvc.perform(put("/user/update/" + autre.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userName\":\"Autre\",\"userPhone\":\"" + tel + "9\"}"))
                .andExpect(status().isOk());
    }
}
