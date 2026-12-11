package io.c4us.masterbackend.mobile;

import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.repo.AppUserRepo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Routes du code PIN utilisées par l'application mobile. */
@SpringBootTest(properties = {
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class CodePinIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired AppUserRepo repo;
    @Autowired PasswordEncoder encoder;
    @MockitoBean JavaMailSender mailSender;

    private AppUser user;

    @BeforeEach
    void creerUtilisateur() {
        String sfx = UUID.randomUUID().toString().substring(0, 8);
        user = new AppUser();
        user.setUserName("Test PIN " + sfx);
        user.setUserEmail("pin-" + sfx + "@test.local");
        user.setUserPhone("+000" + sfx);
        user.setUserPassword(encoder.encode("1234"));
        user.setFirstLogin(false);
        user.setActive(true);
        user.setUserProfile("ADMIN");
        user = repo.save(user);
    }

    @AfterEach
    void supprimer() {
        repo.deleteById(user.getId());
    }

    @Test
    void lEmpreinteDuPinNEstJamaisRenvoyee() throws Exception {
        mvc.perform(get("/user/" + user.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userPassword").doesNotExist())
                .andExpect(jsonPath("$.confirmationToken").doesNotExist())
                .andExpect(jsonPath("$.userName").value(user.getUserName()));
    }

    @Test
    void changerSonPinExigeLAncien() throws Exception {
        patchJson("/user/reset-password/" + user.getId(), "{\"newPassword\":\"9999\"}").andExpect(status().isUnauthorized());
        patchJson("/user/reset-password/" + user.getId(), "{\"oldPassword\":\"0000\",\"newPassword\":\"9999\"}")
                .andExpect(status().isUnauthorized());
        patchJson("/user/reset-password/" + user.getId(), "{\"oldPassword\":\"1234\",\"newPassword\":\"12\"}")
                .andExpect(status().isBadRequest());
        patchJson("/user/reset-password/" + user.getId(), "{\"oldPassword\":\"1234\",\"newPassword\":\"9999\"}")
                .andExpect(status().isOk());
        assertThat(encoder.matches("9999", repo.findById(user.getId()).orElseThrow().getUserPassword())).isTrue();
    }

    @Test
    void lePremierPinNeSertQuApresUnPinTemporaire() throws Exception {
        // Compte déjà configuré : la route du premier PIN est refusée
        patchJson("/user/change-password/" + user.getId(), "{\"newPassword\":\"5555\"}").andExpect(status().isForbidden());
    }

    @Test
    void pinOublieEnvoieUnPinTemporaireQuiDoitEtreChange() throws Exception {
        postJson("/user/forgot-password", "{\"identifier\":\"inconnu@nulle-part.test\"}").andExpect(status().isOk());
        verify(mailSender, never()).send(any(SimpleMailMessage.class));

        postJson("/user/forgot-password", "{\"identifier\":\"" + user.getUserEmail() + "\"}").andExpect(status().isOk());
        var captured = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captured.capture());
        String pin = captured.getValue().getText().replaceAll("(?s).*temporaire : (\\d{4}).*", "$1");
        assertThat(pin).matches("\\d{4}");

        AppUser apres = repo.findById(user.getId()).orElseThrow();
        assertThat(apres.getFirstLogin()).isTrue();
        assertThat(encoder.matches(pin, apres.getUserPassword())).isTrue();

        // Une deuxième demande dans les 5 minutes ne renvoie rien (pas de bombardement d'emails)
        postJson("/user/forgot-password", "{\"identifier\":\"" + user.getUserEmail() + "\"}").andExpect(status().isOk());
        verify(mailSender, times(1)).send(any(SimpleMailMessage.class));

        // Premier PIN : le PIN temporaire doit être fourni et juste
        patchJson("/user/change-password/" + user.getId(), "{\"oldPassword\":\"" + autre(pin) + "\",\"newPassword\":\"4321\"}")
                .andExpect(status().isUnauthorized());
        patchJson("/user/change-password/" + user.getId(), "{\"oldPassword\":\"" + pin + "\",\"newPassword\":\"4321\"}")
                .andExpect(status().isOk());
        assertThat(repo.findById(user.getId()).orElseThrow().getFirstLogin()).isFalse();
    }

    @Test
    void personneNeDevientSuperAdminParLaMiseAJour() throws Exception {
        mvc.perform(put("/user/update/" + user.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userName\":\"X\",\"userPhone\":\"1\",\"userProfile\":\"SUPER_ADMIN\"}"))
                .andExpect(status().isOk());
        // jamais le profil propriétaire « Administrateur » : une ancienne demande « SUPER_ADMIN » donne « Gérant »
        assertThat(repo.findById(user.getId()).orElseThrow().getUserProfile()).isEqualTo("Gérant");
    }

    private static String autre(String pin) {
        return pin.equals("0000") ? "1111" : "0000";
    }

    private org.springframework.test.web.servlet.ResultActions patchJson(String url, String body) throws Exception {
        return mvc.perform(patch(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private org.springframework.test.web.servlet.ResultActions postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
