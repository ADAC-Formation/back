package com.adac.portail.service;

import com.adac.portail.entity.User;
import com.adac.portail.entity.enums.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class NotificationEmailDispatcherTest {

    @Mock
    private EmailService emailService;

    @InjectMocks
    private NotificationEmailDispatcher dispatcher;

    private final User recipient = User.builder().id(5L).email("jane@adac.fr").role(Role.STAGIAIRE).build();

    @Test
    void sendDelegatesToTheEmailService() {
        dispatcher.send(recipient, "Nouveau message de Jane", "/messages/1");

        verify(emailService).sendNotificationEmail(recipient, "Nouveau message de Jane", "/messages/1");
    }

    // La notification est déjà enregistrée : un serveur de mail indisponible ne doit jamais faire échouer l'action.
    @Test
    void sendSwallowsAMailFailure() {
        doThrow(new MailSendException("boom"))
                .when(emailService).sendNotificationEmail(recipient, "Nouveau message de Jane", "/messages/1");

        assertThatCode(() -> dispatcher.send(recipient, "Nouveau message de Jane", "/messages/1"))
                .doesNotThrowAnyException();
    }
}
