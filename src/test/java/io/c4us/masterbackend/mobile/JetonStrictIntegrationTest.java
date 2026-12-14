package io.c4us.masterbackend.mobile;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Mode strict : toute route non publique exige le jeton de connexion. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "app.pokiboo.auth=strict",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class JetonStrictIntegrationTest {

    @Autowired MockMvc mvc;
    @MockitoBean JavaMailSender mailSender;

    @Test
    void sansJetonSeulesLesRoutesPubliquesRepondent() throws Exception {
        mvc.perform(get("/command/structure/X")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("CONNEXION_REQUISE"));
        mvc.perform(get("/user/quelquun")).andExpect(status().isUnauthorized());
        mvc.perform(post("/user").param("codeStructure", "ABC").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/app/version")).andExpect(status().isOk());
        mvc.perform(get("/product/image/absente.jpg")).andExpect(status().isNotFound());
        mvc.perform(post("/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"personne\",\"password\":\"0000\"}")).andExpect(status().isUnauthorized())
                .andExpect(content().string("Identifiants incorrects"));
        mvc.perform(options("/command/structure/X").header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "GET")).andExpect(status().is2xxSuccessful());
    }
}
