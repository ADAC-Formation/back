package com.adac.portail.service;

import com.adac.portail.entity.Formation;
import com.adac.portail.entity.User;
import com.adac.portail.entity.enums.EntityType;
import com.adac.portail.entity.enums.NotificationType;
import com.adac.portail.entity.enums.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class EnrolmentNotifierTest {

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private EnrolmentNotifier enrolmentNotifier;

    // M5 (decisions-emails.md) : texte provisoire, à remplacer par celui de l'ADAC (I5).
    @Test
    void notifyEnrolledSendsAFormationEnrolledNotificationLinkedToTheFormation() {
        User stagiaire = User.builder().id(5L).role(Role.STAGIAIRE).build();
        Formation formation = Formation.builder().id(7L).intitule("Accueil du public")
                .dateDebut(LocalDate.of(2027, 1, 12)).build();

        enrolmentNotifier.notifyEnrolled(stagiaire, formation);

        verify(notificationService).notify(5L, NotificationType.FORMATION_ENROLLED,
                "Vous êtes inscrit(e) à la formation « Accueil du public » du 12/01/2027",
                EntityType.FORMATION, 7L);
    }
}
