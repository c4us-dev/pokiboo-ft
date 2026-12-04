package io.c4us.masterbackend.service;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.util.List;

@Service
public class InscriptionMailService {

    private static final Logger log = LoggerFactory.getLogger(InscriptionMailService.class);

    private static final String COULEUR = "#007396";
    private static final String NOM_EXPEDITEUR = "C4US - Formation CommCare";

    public record Destinataire(String email, String prenom, String nom) {}

    /** Informations d'une formation pour l'email (valeurs null = à définir / absent). */
    public record FormationInfo(String titre, String dates, String lieu, String cout, String lien) {}

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String from;

    public InscriptionMailService(JavaMailSender mailSender) { this.mailSender = mailSender; }

    // ---------------------------------------------------------------- confirmation

    @Async
    public void envoyerConfirmation(String email, String prenom, List<FormationInfo> formations) {
        try {
            StringBuilder html = new StringBuilder();
            html.append(titre("Inscription enregistrée"))
                .append(paragraphe("Bonjour " + esc(prenom) + ","))
                .append(paragraphe("Nous avons bien enregistré votre inscription à la formation CommCare. "
                        + "Voici le récapitulatif :"));
            for (FormationInfo f : formations) html.append(fiche(f));
            html.append(paragraphe("Les informations non encore définies vous seront communiquées par email."))
                .append(signature());

            StringBuilder texte = new StringBuilder();
            texte.append("Bonjour ").append(prenom).append(",\n\n")
                 .append("Nous avons bien enregistré votre inscription à la formation CommCare :\n\n");
            for (FormationInfo f : formations) {
                texte.append("- ").append(f.titre()).append('\n')
                     .append("  Dates : ").append(orDefaut(f.dates())).append('\n')
                     .append("  Lieu : ").append(orDefaut(f.lieu())).append('\n')
                     .append("  Coût : ").append(f.cout()).append('\n');
                if (f.lien() != null) texte.append("  Lien : ").append(f.lien()).append('\n');
                texte.append('\n');
            }
            texte.append("Les informations non encore définies vous seront communiquées par email.\n\n")
                 .append("Cordialement,\nL'équipe C4US");

            envoyer(email, "Confirmation de votre inscription - Formation CommCare",
                    texte.toString(), gabarit("Confirmation d'inscription", html.toString()));
        } catch (Exception e) {
            // L'inscription reste valide même si l'email échoue
            log.error("Échec d'envoi de l'email de confirmation à {}", email, e);
        }
    }

    // ---------------------------------------------------------------- envoi groupé

    /** Envoi individuel à chaque destinataire (les adresses ne sont pas visibles entre elles). */
    @Async
    public void envoyerGroupe(List<Destinataire> destinataires, String sujet, String message) {
        String sujetPropre = sujet.replaceAll("[\\r\\n]+", " ").trim();
        int ok = 0;
        int ko = 0;
        for (Destinataire d : destinataires) {
            try {
                String perso = message.replace("{prenom}", d.prenom()).replace("{nom}", d.nom());
                String html = titre(sujetPropre) + paragraphes(perso) + signature();
                String texte = perso + "\n\nCordialement,\nL'équipe C4US";
                envoyer(d.email(), sujetPropre, texte, gabarit(sujetPropre, html));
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

    // ---------------------------------------------------------------- technique

    private void envoyer(String to, String sujet, String texte, String html) throws Exception {
        MimeMessage mime = mailSender.createMimeMessage();
        MimeMessageHelper h = new MimeMessageHelper(mime, true, "UTF-8");
        h.setFrom(new InternetAddress(from, NOM_EXPEDITEUR, "UTF-8"));
        h.setReplyTo(from);
        h.setTo(to);
        h.setSubject(sujet);
        h.setText(texte, html);                                             // texte + HTML
        h.addInline("logo", new ClassPathResource("email/logo.png"), "image/png"); // après setText
        mailSender.send(mime);
    }

    // ---------------------------------------------------------------- gabarit HTML

    private String gabarit(String titrePage, String contenu) {
        return """
                <!DOCTYPE html>
                <html lang="fr">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1.0">
                  <title>%s</title>
                </head>
                <body style="margin:0;padding:0;background:#eef4fb;font-family:Arial,Helvetica,sans-serif;color:#16233a;">
                  <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#eef4fb;padding:24px 12px;">
                    <tr><td align="center">
                      <table role="presentation" width="600" cellpadding="0" cellspacing="0" style="width:100%%;max-width:600px;background:#ffffff;border-radius:12px;overflow:hidden;">
                        <tr><td align="left" style="padding:28px 32px 20px 32px;">
                          <img src="cid:logo" alt="C4US - Challenge for us" width="180" style="display:block;border:0;height:auto;">
                        </td></tr>
                        <tr><td style="height:4px;background:%s;font-size:0;line-height:0;">&nbsp;</td></tr>
                        <tr><td style="padding:28px 32px;font-size:15px;line-height:1.6;color:#16233a;">%s</td></tr>
                        <tr><td style="padding:20px 32px;background:#f6f9fd;font-size:12px;line-height:1.5;color:#5b6b82;">
                          <strong style="color:#16233a;">C4US - Challenge for us</strong><br>
                          Vous recevez ce message dans le cadre de votre inscription à la formation CommCare.
                          Pour toute question, répondez à cet email ou écrivez à %s.
                        </td></tr>
                      </table>
                    </td></tr>
                  </table>
                </body>
                </html>
                """.formatted(esc(titrePage), COULEUR, contenu, esc(from));
    }

    private String titre(String t) {
        return "<p style=\"margin:0 0 18px;font-size:22px;font-weight:bold;color:" + COULEUR + ";\">"
                + esc(t) + "</p>";
    }

    private String paragraphe(String htmlDejaEchappe) {
        return "<p style=\"margin:0 0 14px;\">" + htmlDejaEchappe + "</p>";
    }

    /** Texte libre de l'admin : échappé, lignes vides = paragraphes, retours à la ligne conservés. */
    private String paragraphes(String texte) {
        StringBuilder sb = new StringBuilder();
        for (String bloc : texte.trim().split("\\R{2,}")) {
            sb.append(paragraphe(esc(bloc).replaceAll("\\R", "<br>")));
        }
        return sb.toString();
    }

    private String signature() {
        return "<p style=\"margin:22px 0 0;\">Cordialement,<br><strong>L'équipe C4US</strong></p>";
    }

    private String fiche(FormationInfo f) {
        StringBuilder sb = new StringBuilder();
        sb.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" ")
          .append("style=\"margin:0 0 14px;border:1px solid #d7e2f0;border-left:4px solid ").append(COULEUR)
          .append(";border-radius:8px;\"><tr><td style=\"padding:16px 18px;\">")
          .append("<div style=\"font-size:17px;font-weight:bold;color:#16233a;margin-bottom:8px;\">")
          .append(esc(f.titre())).append("</div>")
          .append(ligne("Dates", orDefaut(f.dates())))
          .append(ligne("Lieu", orDefaut(f.lieu())))
          .append(ligne("Coût", f.cout()));
        if (f.lien() != null) {
            sb.append("<div style=\"margin-top:12px;\"><a href=\"").append(esc(f.lien()))
              .append("\" style=\"display:inline-block;background:").append(COULEUR)
              .append(";color:#ffffff;text-decoration:none;padding:10px 20px;border-radius:8px;")
              .append("font-weight:bold;font-size:14px;\">Accéder à la session</a></div>");
        }
        sb.append("</td></tr></table>");
        return sb.toString();
    }

    private String ligne(String label, String valeur) {
        return "<div style=\"font-size:14px;color:#5b6b82;margin:3px 0;\"><strong style=\"color:#16233a;\">"
                + label + " :</strong> " + esc(valeur) + "</div>";
    }

    private String orDefaut(String s) { return s == null || s.isBlank() ? "À définir" : s; }

    private String esc(String s) { return HtmlUtils.htmlEscape(s == null ? "" : s); }
}