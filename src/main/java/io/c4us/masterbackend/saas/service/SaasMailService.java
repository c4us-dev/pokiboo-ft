package io.c4us.masterbackend.saas.service;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.util.List;
import java.util.Map;

/**
 * Emails envoyés au nom d'une organisation : nom d'expéditeur, logo et couleur de l'organisation,
 * réponse vers son adresse de contact. L'adresse d'envoi reste celle de la plateforme (SPF/DKIM).
 */
@Service
public class SaasMailService {

    private static final Logger log = LoggerFactory.getLogger(SaasMailService.class);

    /** Ce dont l'email a besoin, copié avant l'appel asynchrone (pas d'entité JPA hors transaction). */
    public record Marque(String nom, String logoUrl, String couleur, String emailContact) {}

    public record Ligne(String libelle, String valeur) {}

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String from;

    public SaasMailService(JavaMailSender mailSender) { this.mailSender = mailSender; }

    @Async
    public void confirmation(String destinataire, Marque marque, String titreFormulaire,
                             String message, List<Ligne> recapitulatif) {
        try {
            StringBuilder html = new StringBuilder()
                    .append("<h2 style=\"margin:0 0 16px;color:").append(marque.couleur()).append("\">")
                    .append(esc(titreFormulaire)).append("</h2>")
                    .append("<p>").append(esc(message).replace("\n", "<br>")).append("</p>")
                    .append("<table style=\"width:100%;border-collapse:collapse;margin-top:16px\">");
            StringBuilder texte = new StringBuilder(titreFormulaire).append("\n\n").append(message).append("\n\n");
            for (Ligne l : recapitulatif) {
                html.append("<tr><td style=\"padding:6px 8px;border-bottom:1px solid #eee;color:#666\">")
                    .append(esc(l.libelle())).append("</td><td style=\"padding:6px 8px;border-bottom:1px solid #eee\">")
                    .append(esc(l.valeur())).append("</td></tr>");
                texte.append(l.libelle()).append(" : ").append(l.valeur()).append('\n');
            }
            html.append("</table>");
            texte.append("\n").append(marque.nom());

            envoyer(destinataire, marque, "Confirmation : " + titreFormulaire, texte.toString(),
                    gabarit(marque, html.toString()));
        } catch (Exception e) {
            log.error("Échec d'envoi de la confirmation SaaS à {}", destinataire, e);
        }
    }

    private void envoyer(String to, Marque marque, String sujet, String texte, String html) throws Exception {
        MimeMessage msg = mailSender.createMimeMessage();
        MimeMessageHelper h = new MimeMessageHelper(msg, true, "UTF-8");
        h.setFrom(new InternetAddress(from, marque.nom(), "UTF-8"));
        if (marque.emailContact() != null) h.setReplyTo(marque.emailContact());
        h.setTo(to);
        h.setSubject(sujet.replaceAll("[\\r\\n]+", " "));
        h.setText(texte, html);
        mailSender.send(msg);
    }

    private static String gabarit(Marque m, String contenu) {
        String entete = m.logoUrl() != null
                ? "<img src=\"" + esc(m.logoUrl()) + "\" alt=\"" + esc(m.nom()) + "\" style=\"max-height:60px;max-width:220px\">"
                : "<span style=\"font-size:20px;font-weight:bold;color:#fff\">" + esc(m.nom()) + "</span>";
        String fondEntete = m.logoUrl() != null ? "#ffffff" : m.couleur();
        return """
               <!DOCTYPE html><html><body style="margin:0;background:#f4f5f7;font-family:Arial,sans-serif;color:#222">
               <table role="presentation" width="100%%" cellpadding="0" cellspacing="0"><tr><td align="center" style="padding:24px">
               <table role="presentation" width="600" cellpadding="0" cellspacing="0" style="max-width:600px;background:#fff;border-radius:8px;overflow:hidden">
               <tr><td style="padding:20px 24px;background:%s;border-bottom:4px solid %s">%s</td></tr>
               <tr><td style="padding:24px;font-size:15px;line-height:1.5">%s</td></tr>
               </table></td></tr></table></body></html>
               """.formatted(fondEntete, m.couleur(), entete, contenu);
    }

    private static String esc(String s) { return s == null ? "" : HtmlUtils.htmlEscape(s); }

    /** Valeur lisible d'une réponse pour le récapitulatif. */
    public static String lisible(Object v) {
        if (v instanceof Boolean b) return b ? "Oui" : "Non";
        if (v instanceof List<?> l) return String.join(", ", l.stream().map(String::valueOf).toList());
        if (v instanceof Map<?, ?>) return "";
        return String.valueOf(v);
    }
}
