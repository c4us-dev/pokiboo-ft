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

    public record Destinataire(String email, String prenom, String nom) {}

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
            log.error("Échec d'envoi de l'email de confirmation à {}", email, e);
        }
    }

    /** Envoi individuel à chaque destinataire (les adresses ne sont pas visibles entre elles). */
    @Async
    public void envoyerGroupe(List<Destinataire> destinataires, String sujet, String message) {
        String sujetPropre = sujet.replaceAll("[\\r\\n]+", " ").trim();
        int ok = 0;
        int ko = 0;
        for (Destinataire d : destinataires) {
            try {
                SimpleMailMessage msg = new SimpleMailMessage();
                msg.setFrom(from);
                msg.setTo(d.email());
                msg.setSubject(sujetPropre);
                msg.setText(message
                        .replace("{prenom}", d.prenom())
                        .replace("{nom}", d.nom()));
                mailSender.send(msg);
                ok++;
                Thread.sleep(300); // évite de saturer le serveur SMTP
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                ko++;
                log.error("Échec d'envoi à {}", d.email(), e);
            }
        }
        log.info("Envoi groupé terminé : {} envoyé(s), {} échec(s)", ok, ko);
    }
}