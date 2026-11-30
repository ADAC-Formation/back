package com.adac.portail.utils;

import com.adac.portail.dto.request.FeedbackRequest;
import com.adac.portail.dto.request.FeedbackType;
import com.adac.portail.entity.enums.Role;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EmailTemplateBuilderTest {

    private static final String ACTIVATION_URL = "https://portail.adac.asso.fr/activation?email=jane%40adac.fr";
    private static final String PORTAL_URL = "https://portail.adac.asso.fr/formations/12";
    private static final String MOTTO = "Accompagner, Dynamiser, Agir, Créer, le social autrement";

    private final EmailTemplateBuilder builder = new EmailTemplateBuilder();

    // M6 (decisions-emails.md) : l'e-mail d'activation devient un e-mail de bienvenue.
    @Test
    void activationEmailWelcomesLinksToTheActivationPageAndExplainsHowToGetANewCode() {
        String html = builder.buildActivationEmail("Jane", "123456", ACTIVATION_URL);

        assertThat(html)
                .contains("Bienvenue sur le portail de formation de l'ADAC")
                .contains("href=\"https://portail.adac.asso.fr/activation?email=jane%40adac.fr\"")
                .contains("Activer mon compte")
                .contains("30 minutes")
                .contains("Renvoyer le code");
    }

    // M3 : le texte de la cloche et un bouton vers la page concernée, jamais le corps du message.
    @Test
    void notificationEmailLinksToThePortalPage() {
        String html = builder.buildNotificationEmail("Nouveau message de Marie", PORTAL_URL);

        assertThat(html)
                .contains("href=\"https://portail.adac.asso.fr/formations/12\"")
                .contains("Ouvrir le portail");
    }

    @Test
    void notificationEmailEscapesTheLink() {
        String html = builder.buildNotificationEmail("x", "https://portail.adac.asso.fr/\"><script>");

        assertThat(html).doesNotContain("\"><script>");
    }

    // M7 : signature « service formation » de la charte 2023 sur chaque e-mail envoyé aux utilisateurs.
    @Test
    void everyUserEmailEndsWithTheAdacSignature() {
        List<String> emails = List.of(
                builder.buildActivationEmail("Jane", "123456", ACTIVATION_URL),
                builder.buildPasswordResetEmail("Jane", "654321"),
                builder.buildNotificationEmail("Nouveau message de Marie", PORTAL_URL));

        for (String html : emails) {
            assertThat(html)
                    .contains(MOTTO)
                    .contains("Le service formation de l'ADAC")
                    .contains("35 rue Pierre et Dominique Ponchardier, 42100 Saint-Étienne")
                    .contains("04 77 33 65 34")
                    .contains("adac@adac.asso.fr")
                    .contains("merci de ne pas y répondre")
                    .contains("confidentiels");
        }
    }

    // M7 : le gris #949598 n'a que 2,9:1 de contraste sur blanc : jamais pour du texte.
    @Test
    void userEmailsNeverUseTheLowContrastGreyForText() {
        assertThat(builder.buildActivationEmail("Jane", "123456", ACTIVATION_URL)).doesNotContain("#949598");
        assertThat(builder.buildPasswordResetEmail("Jane", "654321")).doesNotContain("#949598");
        assertThat(builder.buildNotificationEmail("x", PORTAL_URL)).doesNotContain("#949598");
    }

    @Test
    void activationEmailContainsTheCodeAndTheFirstName() {
        String html = builder.buildActivationEmail("Jane", "123456", ACTIVATION_URL);

        assertThat(html).contains("123456").contains("Jane");
    }

    @Test
    void activationEmailIsAdacBrandedHtml() {
        String html = builder.buildActivationEmail("Jane", "123456", ACTIVATION_URL);

        assertThat(html).containsIgnoringCase("<html").contains("#cc3d34");
    }

    @Test
    void passwordResetEmailContainsTheCodeAndTheFirstName() {
        String html = builder.buildPasswordResetEmail("Jane", "654321");

        assertThat(html).contains("654321").contains("Jane");
    }

    @Test
    void notificationEmailContainsTheGivenContent() {
        String html = builder.buildNotificationEmail("Nouveau message de Marie", PORTAL_URL);

        assertThat(html).contains("Nouveau message de Marie");
    }

    @Test
    void notificationEmailEscapesHtmlInContent() {
        String html = builder.buildNotificationEmail("<b>test</b>", PORTAL_URL);

        assertThat(html).contains("&lt;b&gt;test&lt;/b&gt;").doesNotContain("<b>test</b>");
    }

    @Test
    void activationEmailEscapesHtmlInPrenom() {
        String html = builder.buildActivationEmail("<script>alert(1)</script>", "123456", ACTIVATION_URL);

        assertThat(html).doesNotContain("<script>");
    }
    private static FeedbackRequest feedback(String message) {
        return new FeedbackRequest(FeedbackType.BUG, message, "/formations/12",
                "Mozilla/5.0 Firefox/140.0", "1280x720", "0.0.0+local");
    }

    @Test
    void feedbackEmailContainsTheMessageAuthorRoleAndContext() {
        String html = builder.buildFeedbackEmail("Jane Doe", Role.ADMIN, feedback("Le bouton ne répond pas"));

        assertThat(html)
                .contains("Le bouton ne répond pas")
                .contains("Jane Doe")
                .contains("Formateur")
                .contains("Bug")
                .contains("/formations/12")
                .contains("Mozilla/5.0 Firefox/140.0")
                .contains("1280x720")
                .contains("0.0.0+local");
    }

    @Test
    void feedbackEmailShowsTheTrainingOfficerRoleLabel() {
        String html = builder.buildFeedbackEmail("Marie Martin", Role.SUPER_ADMIN, feedback("Une suggestion utile"));

        assertThat(html).contains("Chargée de formation");
    }

    @Test
    void feedbackEmailEscapesEveryUserSuppliedField() {
        FeedbackRequest hostile = new FeedbackRequest(FeedbackType.SUGGESTION,
                "<img src=x onerror=alert(1)>", "/<script>", "<b>ua</b>", "<i>1x1</i>", "<u>v</u>");

        String html = builder.buildFeedbackEmail("<s>Jane</s>", Role.ADMIN, hostile);

        assertThat(html)
                .contains("&lt;img src=x onerror=alert(1)&gt;")
                .doesNotContain("<img")
                .doesNotContain("<script>")
                .doesNotContain("<b>ua</b>")
                .doesNotContain("<i>1x1</i>")
                .doesNotContain("<u>v</u>")
                .doesNotContain("<s>Jane</s>");
    }

    @Test
    void feedbackEmailKeepsLineBreaksOfTheMessage() {
        String html = builder.buildFeedbackEmail("Jane Doe", Role.ADMIN, feedback("Ligne 1\nLigne <2>"));

        assertThat(html).contains("Ligne 1<br>Ligne &lt;2&gt;");
    }
}
