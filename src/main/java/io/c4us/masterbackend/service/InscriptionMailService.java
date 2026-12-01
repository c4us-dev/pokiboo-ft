package io.c4us.masterbackend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class InscriptionMailService {

    private static final Logger log = LoggerFactory.getLogger(InscriptionMailService.class);

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String from;

    public InscriptionMailService(JavaMailSender mailSender) { this.mailSender = mailSender; }

    @Async
    public void envoyerConfirmation(String email, String prenom, List<String> formations) {
        try {
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setFrom(from);
            msg.setTo(email);
            msg.setSubject("Confirmation de votre inscription - Formation CommCare");
            msg.setText("""
                    Bonjour %s,

                    Nous avons bien enregistré votre inscription à la formation CommCare :

                    %s

                    Les dates et le lieu vous seront communiqués prochainement par email.

                    Cordialement,
                    L'équipe de formation
                    """.formatted(prenom, "- " + String.join("\n- ", formations)));
            mailSender.send(msg);
        } catch (Exception e) {
            // L'inscription reste valide même si l'email échoue
            log.error("Échec d'envoi de l'email de confirmation à {}", email, e);
        }
    }
}
