package io.c4us.masterbackend.mobile;

import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.repo.AppUserRepo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Photo de profil choisie par l'utilisateur. */
@SpringBootTest(properties = {"spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class PhotoProfilIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired AppUserRepo users;
    @MockitoBean JavaMailSender mailSender;

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};

    @Test
    void lUtilisateurChangeEtRetireSaPhoto() throws Exception {
        AppUser u = new AppUser();
        u.setUserName("Photo " + UUID.randomUUID());
        u.setUserPhone("4" + String.valueOf(System.nanoTime()).substring(6));
        u = users.save(u);
        try {
            String premiere = envoyer(u.getId(), "image/png").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            String nom1 = users.findById(u.getId()).orElseThrow().getUserPhoto();
            assertThat(premiere).contains(nom1);
            mvc.perform(get("/user/image/" + nom1)).andExpect(status().isOk()).andExpect(content().bytes(PNG));

            // une nouvelle photo remplace l'ancienne (fichier supprimé)
            envoyer(u.getId(), "image/png").andExpect(status().isOk());
            String nom2 = users.findById(u.getId()).orElseThrow().getUserPhoto();
            assertThat(nom2).isNotEqualTo(nom1);
            mvc.perform(get("/user/image/" + nom1)).andExpect(status().isNotFound());

            // le format vient du contenu : type annoncé quelconque accepté, PDF refusé
            envoyer(u.getId(), "application/octet-stream").andExpect(status().isOk());
            nom2 = users.findById(u.getId()).orElseThrow().getUserPhoto();
            mvc.perform(multipart(HttpMethod.PUT, "/user/" + u.getId() + "/photo")
                    .file(new MockMultipartFile("file", "x.png", "image/png", "%PDF-1.4".getBytes()))).andExpect(status().isBadRequest());
            mvc.perform(delete("/user/" + u.getId() + "/photo")).andExpect(status().isNoContent());
            assertThat(users.findById(u.getId()).orElseThrow().getUserPhoto()).isNull();
            mvc.perform(get("/user/image/" + nom2)).andExpect(status().isNotFound());
        } finally {
            users.deleteById(u.getId());
        }
    }

    private org.springframework.test.web.servlet.ResultActions envoyer(String id, String type) throws Exception {
        return mvc.perform(multipart(HttpMethod.PUT, "/user/" + id + "/photo")
                .file(new MockMultipartFile("file", "moi.png", type, PNG)));
    }
}
