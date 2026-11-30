package com.adac.portail.service;

import com.adac.portail.config.AsyncConfig;
import com.adac.portail.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Envoie l'e-mail d'une notification hors du fil de la requête : un message groupé à trente stagiaires
 * n'attend pas trente envois SMTP. Bean à part pour que {@code @Async} passe par le proxy Spring.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationEmailDispatcher {

    private final EmailService emailService;

    // La notification est déjà enregistrée : un serveur de mail indisponible ne fait jamais échouer l'action.
    @Async(AsyncConfig.NOTIFICATION_EMAIL_EXECUTOR)
    public void send(User recipient, String content, String path) {
        try {
            emailService.sendNotificationEmail(recipient, content, path);
        } catch (RuntimeException e) {
            log.warn("Notification email to user {} failed", recipient.getId(), e);
        }
    }
}
