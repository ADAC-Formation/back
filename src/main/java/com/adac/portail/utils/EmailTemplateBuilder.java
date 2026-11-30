package com.adac.portail.utils;

import com.adac.portail.dto.request.FeedbackRequest;
import com.adac.portail.entity.enums.Role;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

@Component
public class EmailTemplateBuilder {

    private static final String PRIMARY = "#cc3d34";
    private static final String TEXT = "#1f2629";
    // 2,9:1 sur blanc : réservé à l'e-mail interne des retours, jamais au texte des e-mails des utilisateurs.
    private static final String MUTED = "#949598";
    private static final String BACKGROUND = "#faf8f5";
    private static final String SURFACE = "#ffffff";
    private static final String ON_PRIMARY = "#ffffff";

    // Signature de la charte graphique 2023 (décision M7 du front) : l'envoi est automatique, le service signe.
    private static final String SIGNATURE = """
            <div style="margin:24px 0 0;padding:16px;background:%1$s;border-radius:8px;color:%2$s;font-size:13px;line-height:1.5;">
              <p style="margin:0 0 8px;font-weight:700;">Accompagner, Dynamiser, Agir, Créer, le social autrement</p>
              <p style="margin:0;">Le service formation de l'ADAC</p>
              <p style="margin:0;">35 rue Pierre et Dominique Ponchardier, 42100 Saint-Étienne</p>
              <p style="margin:0;">04 77 33 65 34 · <a href="mailto:adac@adac.asso.fr" style="color:%2$s;">adac@adac.asso.fr</a></p>
            </div>
            <p style="color:%3$s;font-size:12px;line-height:1.5;margin:16px 0 0;">E-mail automatique du portail : merci de ne pas y répondre, écrivez-nous depuis la messagerie du portail.</p>
            <p style="color:%3$s;font-size:12px;line-height:1.5;margin:8px 0 0;">Ce message et ses éventuelles pièces jointes sont confidentiels et destinés au seul destinataire. Si vous l'avez reçu par erreur, merci de le supprimer et d'en informer l'ADAC à adac@adac.asso.fr.</p>
            """.formatted(PRIMARY, ON_PRIMARY, TEXT);

    /** E-mail de bienvenue envoyé à la création du compte (décision M6 du front). */
    public String buildActivationEmail(String prenom, String code, String activationUrl) {
        return userEmail("""
                <h1 style="color:%s;font-size:20px;margin:0 0 16px;">Bienvenue sur le portail de formation de l'ADAC</h1>
                <p style="color:%s;font-size:14px;line-height:1.5;margin:0 0 16px;">Bonjour %s,</p>
                <p style="color:%s;font-size:14px;line-height:1.5;margin:0 0 16px;">Un compte vient d'être créé pour vous sur le portail de formation de l'ADAC. Vous y retrouverez vos formations, vos documents et la messagerie avec l'équipe.</p>
                <p style="color:%s;font-size:14px;margin:0 0 8px;">Votre code d'activation :</p>
                %s
                %s
                <p style="color:%s;font-size:14px;line-height:1.5;margin:0;">Ce code expire dans 30 minutes. Passé ce délai, demandez-en un nouveau avec « Renvoyer le code » sur la page d'activation.</p>
                """.formatted(PRIMARY, TEXT, escapeText(prenom), TEXT, TEXT, codeBlock(code),
                        button(activationUrl, "Activer mon compte"), TEXT));
    }

    public String buildPasswordResetEmail(String prenom, String code) {
        return userEmail("""
                <h1 style="color:%s;font-size:20px;margin:0 0 16px;">Réinitialisation de votre mot de passe</h1>
                <p style="color:%s;font-size:14px;line-height:1.5;margin:0 0 16px;">Bonjour %s,</p>
                <p style="color:%s;font-size:14px;margin:0 0 8px;">Voici votre code de réinitialisation :</p>
                %s
                <p style="color:%s;font-size:14px;line-height:1.5;margin:0;">Il expire dans 30 minutes. Si vous n'êtes pas à l'origine de cette demande, ignorez cet e-mail.</p>
                """.formatted(PRIMARY, TEXT, escapeText(prenom), TEXT, codeBlock(code), TEXT));
    }

    /** Texte de la cloche et lien vers la page concernée, jamais le corps d'un message (décision M3 du front). */
    public String buildNotificationEmail(String content, String portalUrl) {
        return userEmail("""
                <h1 style="color:%s;font-size:20px;margin:0 0 16px;">Portail de formation de l'ADAC</h1>
                <p style="color:%s;font-size:14px;line-height:1.5;margin:0 0 16px;">%s</p>
                %s
                """.formatted(PRIMARY, TEXT, escapeText(content), button(portalUrl, "Ouvrir le portail")));
    }

    /** Email reçu par le développeur : chaque champ fourni par l'utilisateur est échappé. */
    public String buildFeedbackEmail(String authorName, Role authorRole, FeedbackRequest feedback) {
        String message = escapeText(feedback.message()).replaceAll("\\r?\\n", "<br>");
        return shell("""
                <h1 style="color:%s;font-size:20px;margin:0 0 16px;">%s — portail ADAC</h1>
                <p style="color:%s;font-size:14px;margin:0 0 16px;">De %s (%s)</p>
                <p style="color:%s;font-size:14px;line-height:1.5;margin:0 0 16px;">%s</p>
                <table style="color:%s;font-size:12px;border-collapse:collapse;">
                  %s%s%s%s
                </table>
                """.formatted(
                        PRIMARY, escapeText(feedback.type().label()),
                        TEXT, escapeText(authorName), roleLabel(authorRole),
                        TEXT, message,
                        MUTED,
                        contextRow("Page", feedback.page()),
                        contextRow("Navigateur", feedback.userAgent()),
                        contextRow("Fenêtre", feedback.viewport()),
                        contextRow("Version", feedback.appVersion())));
    }

    private static String contextRow(String label, String value) {
        return "<tr><td style=\"padding:2px 8px 2px 0;\">%s</td><td>%s</td></tr>"
                .formatted(label, escapeText(value == null ? "" : value));
    }

    // UTF-8 : n'échappe que le balisage (<, >, &, guillemets) et garde les accents lisibles.
    private static String escapeText(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }

    private static String roleLabel(Role role) {
        return switch (role) {
            case SUPER_ADMIN -> "Chargée de formation";
            case ADMIN -> "Formateur";
            case STAGIAIRE -> "Stagiaire";
        };
    }

    private static String codeBlock(String code) {
        return "<p style=\"color:%s;font-size:28px;font-weight:700;letter-spacing:4px;margin:0 0 16px;\">%s</p>"
                .formatted(PRIMARY, escapeText(code));
    }

    private static String button(String url, String label) {
        return """
                <p style="margin:0 0 16px;"><a href="%s" style="display:inline-block;background:%s;color:%s;font-size:14px;font-weight:700;text-decoration:none;padding:12px 20px;border-radius:6px;">%s</a></p>
                """.formatted(escapeText(url), PRIMARY, ON_PRIMARY, label);
    }

    private String userEmail(String innerHtml) {
        return shell(innerHtml + SIGNATURE);
    }

    private String shell(String innerHtml) {
        return """
                <!doctype html>
                <html lang="fr">
                  <body style="margin:0;padding:0;background:%s;font-family:Arial,Helvetica,sans-serif;">
                    <div style="max-width:480px;margin:0 auto;padding:32px 24px;">
                      <div style="background:%s;border-radius:8px;padding:24px;">
                        %s
                      </div>
                    </div>
                  </body>
                </html>
                """.formatted(BACKGROUND, SURFACE, innerHtml);
    }
}
