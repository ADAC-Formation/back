package com.adac.portail.service;

import com.adac.portail.entity.Formation;
import com.adac.portail.entity.User;
import com.adac.portail.entity.enums.EntityType;
import com.adac.portail.entity.enums.NotificationType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;

/**
 * Prévient le stagiaire de chaque inscription (cloche et e-mail), qu'elle vienne de la page de la formation ou de
 * la création de son compte, même jamais activé (décision M5 du front). Texte provisoire en attendant celui de
 * l'ADAC (question I5). Rien à la désinscription.
 */
@Component
@RequiredArgsConstructor
public class EnrolmentNotifier {

    private static final DateTimeFormatter FRENCH_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final NotificationService notificationService;

    public void notifyEnrolled(User stagiaire, Formation formation) {
        String content = "Vous êtes inscrit(e) à la formation « %s » du %s"
                .formatted(formation.getIntitule(), formation.getDateDebut().format(FRENCH_DATE));
        notificationService.notify(stagiaire.getId(), NotificationType.FORMATION_ENROLLED, content,
                EntityType.FORMATION, formation.getId());
    }
}
