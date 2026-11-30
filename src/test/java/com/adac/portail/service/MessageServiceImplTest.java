package com.adac.portail.service;

import com.adac.portail.dto.request.MessageFilterType;
import com.adac.portail.dto.request.SendMessageRequest;
import com.adac.portail.dto.response.ConversationFormationResponse;
import com.adac.portail.dto.response.ConversationResponse;
import com.adac.portail.dto.response.MessageResponse;
import com.adac.portail.dto.response.UserResponse;
import com.adac.portail.entity.Formation;
import com.adac.portail.entity.Inscription;
import com.adac.portail.entity.Message;
import com.adac.portail.entity.MessageRecipient;
import com.adac.portail.entity.User;
import com.adac.portail.entity.enums.EntityType;
import com.adac.portail.entity.enums.FormationStatus;
import com.adac.portail.entity.enums.NotificationType;
import com.adac.portail.entity.enums.Role;
import com.adac.portail.exception.BadRequestException;
import com.adac.portail.exception.ResourceNotFoundException;
import com.adac.portail.exception.UnauthorizedException;
import com.adac.portail.mapper.MessageMapper;
import com.adac.portail.mapper.UserMapper;
import com.adac.portail.repository.FormationRepository;
import com.adac.portail.repository.ConversationArchiveRepository;
import com.adac.portail.repository.InscriptionRepository;
import com.adac.portail.repository.MessageRecipientRepository;
import com.adac.portail.repository.MessageRepository;
import com.adac.portail.repository.UserRepository;
import com.adac.portail.security.AdacUserDetails;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MessageServiceImplTest {

    @Mock
    private MessageRepository messageRepository;

    @Mock
    private MessageRecipientRepository messageRecipientRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private MessageMapper messageMapper;

    @Mock
    private UserMapper userMapper;

    @Mock
    private NotificationService notificationService;

    @Mock
    private FormationService formationService;

    @Mock
    private InscriptionRepository inscriptionRepository;

    @Mock
    private FormationRepository formationRepository;

    @Mock
    private ActivationService activationService;

    @Mock
    private ConversationArchiveRepository conversationArchiveRepository;

    @InjectMocks
    private MessageServiceImpl messageService;

    private static User user(long id, Role role, boolean active) {
        return User.builder().id(id).nom("Doe").prenom("Jane").role(role).isActive(active).build();
    }

    private static AdacUserDetails principal(User user) {
        return new AdacUserDetails(user);
    }

    @ParameterizedTest(name = "{0} -> {1} (target active={2}) allowed={3}")
    @CsvSource({
            "SUPER_ADMIN, SUPER_ADMIN, true,  true",
            "SUPER_ADMIN, ADMIN,       false, true",
            "SUPER_ADMIN, STAGIAIRE,   false, true",
            "ADMIN,       SUPER_ADMIN, true,  true",
            "ADMIN,       SUPER_ADMIN, false, true",
            "ADMIN,       ADMIN,       true,  true",
            "ADMIN,       ADMIN,       false, false",
            "ADMIN,       STAGIAIRE,   true,  true",
            "ADMIN,       STAGIAIRE,   false, false",
            "STAGIAIRE,   SUPER_ADMIN, true,  true",
            "STAGIAIRE,   ADMIN,       true,  true",
            "STAGIAIRE,   ADMIN,       false, false",
            "STAGIAIRE,   STAGIAIRE,   true,  false",
            "STAGIAIRE,   STAGIAIRE,   false, false",
    })
    void sendMessageEnforcesTheFullRoleMatrix(Role senderRole, Role targetRole, boolean targetActive, boolean allowed) {
        User sender = user(1L, senderRole, true);
        User target = user(2L, targetRole, targetActive);
        when(userRepository.findById(2L)).thenReturn(Optional.of(target));

        if (allowed) {
            stubSendSucceeds(sender, target);
            assertThat(messageService.sendMessage(principal(sender), new SendMessageRequest("Salut", List.of(2L), null)))
                    .isNotNull();
        } else {
            assertThatThrownBy(() -> messageService.sendMessage(principal(sender),
                    new SendMessageRequest("Salut", List.of(2L), null)))
                    .isInstanceOf(UnauthorizedException.class);
            verify(messageRepository, never()).save(any());
        }
    }

    @Test
    void sendMessageWithUnknownRecipientThrowsUnauthorizedNotNotFound() {
        User sender = user(1L, Role.SUPER_ADMIN, true);
        when(userRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> messageService.sendMessage(principal(sender),
                new SendMessageRequest("Salut", List.of(404L), null)))
                .isInstanceOf(UnauthorizedException.class);

        verify(messageRepository, never()).save(any());
    }

    @Test
    void sendMessageWithNullRecipientIdsThrowsBadRequest() {
        User sender = user(1L, Role.SUPER_ADMIN, true);

        assertThatThrownBy(() -> messageService.sendMessage(principal(sender),
                new SendMessageRequest("Salut", null, null)))
                .isInstanceOf(BadRequestException.class);

        verify(userRepository, never()).findById(any());
    }

    @Test
    void sendMessageWithMoreThanOneRecipientIdThrowsBadRequest() {
        User sender = user(1L, Role.SUPER_ADMIN, true);

        assertThatThrownBy(() -> messageService.sendMessage(principal(sender),
                new SendMessageRequest("Salut", List.of(2L, 3L), null)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void sendMessagePersistsTheMessageWithTheRealSenderAndContent() {
        User sender = user(1L, Role.SUPER_ADMIN, true);
        User recipient = user(2L, Role.STAGIAIRE, true);
        when(userRepository.findById(2L)).thenReturn(Optional.of(recipient));
        stubSendSucceeds(sender, recipient);

        messageService.sendMessage(principal(sender), new SendMessageRequest("Salut toi", List.of(2L), null));

        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(messageRepository).save(captor.capture());
        assertThat(captor.getValue().getSender()).isSameAs(sender);
        assertThat(captor.getValue().getContent()).isEqualTo("Salut toi");
        assertThat(captor.getValue().isGroup()).isFalse();
    }

    @Test
    void sendMessagePersistsTheRecipientRow() {
        User sender = user(1L, Role.SUPER_ADMIN, true);
        User recipient = user(2L, Role.STAGIAIRE, true);
        when(userRepository.findById(2L)).thenReturn(Optional.of(recipient));
        Message saved = stubSendSucceeds(sender, recipient);

        messageService.sendMessage(principal(sender), new SendMessageRequest("Salut", List.of(2L), null));

        ArgumentCaptor<MessageRecipient> captor = ArgumentCaptor.forClass(MessageRecipient.class);
        verify(messageRecipientRepository).save(captor.capture());
        assertThat(captor.getValue().getMessage()).isSameAs(saved);
        assertThat(captor.getValue().getRecipient()).isSameAs(recipient);
    }

    @Test
    void sendMessageNotifiesTheRecipient() {
        User sender = user(1L, Role.SUPER_ADMIN, true);
        User recipient = user(2L, Role.STAGIAIRE, true);
        when(userRepository.findById(2L)).thenReturn(Optional.of(recipient));
        Message saved = Message.builder().id(10L).sender(sender).content("Salut").createdAt(OffsetDateTime.now()).build();
        when(messageRepository.save(any())).thenReturn(saved);
        when(messageRecipientRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageMapper.toResponse(saved)).thenReturn(MessageResponse.builder().id(10L).build());
        when(userMapper.toResponse(any(User.class))).thenReturn(UserResponse.builder().build());

        messageService.sendMessage(principal(sender), new SendMessageRequest("Salut", List.of(2L), null));

        verify(notificationService).notify(eq(2L), eq(NotificationType.NEW_MESSAGE),
                eq("Nouveau message de Jane Doe"), eq(EntityType.MESSAGE), eq(1L));
    }

    @Test
    void sendMessageReturnsResponseWithRecipientAndGroupFalse() {
        User sender = user(1L, Role.SUPER_ADMIN, true);
        User recipient = user(2L, Role.STAGIAIRE, true);
        when(userRepository.findById(2L)).thenReturn(Optional.of(recipient));
        Message saved = Message.builder().id(10L).sender(sender).content("Salut").createdAt(OffsetDateTime.now()).build();
        when(messageRepository.save(any())).thenReturn(saved);
        MessageRecipient savedRow = MessageRecipient.builder().id(1L).message(saved).recipient(recipient).build();
        when(messageRecipientRepository.save(any())).thenReturn(savedRow);
        when(messageMapper.toResponse(saved)).thenReturn(
                MessageResponse.builder().id(10L).group(false).createdAt(saved.getCreatedAt()).build());
        when(userMapper.toResponse(recipient)).thenReturn(UserResponse.builder().id(2L).build());

        MessageResponse result = messageService.sendMessage(principal(sender),
                new SendMessageRequest("Salut", List.of(2L), null));

        assertThat(result.getId()).isEqualTo(10L);
        assertThat(result.isGroup()).isFalse();
        assertThat(result.getReadAt()).isNull();
        assertThat(result.getRecipients()).extracting(UserResponse::getId).containsExactly(2L);
    }

    private static SendMessageRequest.Filter filter(MessageFilterType type, Long formationId, List<Long> userIds) {
        return new SendMessageRequest.Filter(type, formationId, userIds);
    }

    @Test
    void sendMessageWithBothRecipientIdsAndFilterThrowsBadRequest() {
        User sender = user(1L, Role.SUPER_ADMIN, true);

        assertThatThrownBy(() -> messageService.sendMessage(principal(sender),
                new SendMessageRequest("Salut", List.of(2L), filter(MessageFilterType.MANUAL, null, List.of(2L)))))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(messageRepository, formationService, inscriptionRepository);
    }

    @Test
    void sendGroupMessageWithFormationFilterSendsOneMessageToEveryEnrolledStagiaire() {
        User superAdmin = user(1L, Role.SUPER_ADMIN, true);
        Formation formation = Formation.builder().id(5L).build();
        User s1 = user(10L, Role.STAGIAIRE, true);
        User s2 = user(11L, Role.STAGIAIRE, true);
        User s3 = user(12L, Role.STAGIAIRE, true);
        when(formationService.findVisibleFormationOrThrow(eq(5L), any())).thenReturn(formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(s1, s2, s3));
        Message saved = Message.builder().id(20L).sender(superAdmin).content("Rappel").isGroup(true)
                .createdAt(OffsetDateTime.now()).build();
        when(messageRepository.save(any())).thenReturn(saved);
        when(messageRecipientRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageMapper.toResponse(saved)).thenReturn(MessageResponse.builder().id(20L).group(true).build());
        when(userMapper.toResponse(s1)).thenReturn(UserResponse.builder().id(10L).build());
        when(userMapper.toResponse(s2)).thenReturn(UserResponse.builder().id(11L).build());
        when(userMapper.toResponse(s3)).thenReturn(UserResponse.builder().id(12L).build());

        MessageResponse result = messageService.sendMessage(principal(superAdmin),
                new SendMessageRequest("Rappel", null, filter(MessageFilterType.FORMATION, 5L, null)));

        verify(messageRepository, times(1)).save(any());
        verify(messageRecipientRepository, times(3)).save(any());
        verify(notificationService, times(3)).notify(any(), eq(NotificationType.NEW_MESSAGE), any(), any(), any());
        verify(notificationService).notify(eq(10L), any(), any(), any(), any());
        verify(notificationService).notify(eq(11L), any(), any(), any(), any());
        verify(notificationService).notify(eq(12L), any(), any(), any(), any());
        assertThat(result.getRecipients()).extracting(UserResponse::getId).containsExactly(10L, 11L, 12L);
    }

    @Test
    void sendGroupMessageSetsIsGroupTrue() {
        User superAdmin = user(1L, Role.SUPER_ADMIN, true);
        Formation formation = Formation.builder().id(5L).build();
        when(formationService.findVisibleFormationOrThrow(eq(5L), any())).thenReturn(formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(user(10L, Role.STAGIAIRE, true)));
        when(messageRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageRecipientRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageMapper.toResponse(any())).thenReturn(MessageResponse.builder().build());
        when(userMapper.toResponse(any(User.class))).thenReturn(UserResponse.builder().build());

        messageService.sendMessage(principal(superAdmin),
                new SendMessageRequest("Rappel", null, filter(MessageFilterType.FORMATION, 5L, null)));

        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(messageRepository).save(captor.capture());
        assertThat(captor.getValue().isGroup()).isTrue();
    }

    @Test
    void sendGroupMessageWithFormationFilterByAdminOnOwnFormationSucceeds() {
        User formateur = user(2L, Role.ADMIN, true);
        Formation formation = Formation.builder().id(5L).formateur(formateur).build();
        when(formationService.findVisibleFormationOrThrow(eq(5L), any())).thenReturn(formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(user(10L, Role.STAGIAIRE, true)));
        when(messageRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageRecipientRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageMapper.toResponse(any())).thenReturn(MessageResponse.builder().build());
        when(userMapper.toResponse(any(User.class))).thenReturn(UserResponse.builder().build());

        assertThat(messageService.sendMessage(principal(formateur),
                new SendMessageRequest("Rappel", null, filter(MessageFilterType.FORMATION, 5L, null))))
                .isNotNull();
    }

    @Test
    void sendGroupMessageWithFormationFilterPropagatesFormationServicesVisibilityDecision() {
        when(formationService.findVisibleFormationOrThrow(eq(5L), any()))
                .thenThrow(new ResourceNotFoundException("Formation introuvable"));

        assertThatThrownBy(() -> messageService.sendMessage(principal(user(2L, Role.ADMIN, true)),
                new SendMessageRequest("Rappel", null, filter(MessageFilterType.FORMATION, 5L, null))))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(messageRepository);
    }

    @Test
    void sendGroupMessageWithFormationFilterByStagiaireThrowsForbiddenWithoutLookingUpTheFormation() {
        assertThatThrownBy(() -> messageService.sendMessage(principal(user(7L, Role.STAGIAIRE, true)),
                new SendMessageRequest("Rappel", null, filter(MessageFilterType.FORMATION, 5L, null))))
                .isInstanceOf(UnauthorizedException.class);

        verifyNoInteractions(formationService);
    }

    @Test
    void sendGroupMessageWithFormationFilterSkipsSuspendedStagiaires() {
        User formateur = user(2L, Role.ADMIN, true);
        Formation formation = Formation.builder().id(5L).formateur(formateur).build();
        User activeStagiaire = user(10L, Role.STAGIAIRE, true);
        User deactivatedStagiaire = user(11L, Role.STAGIAIRE, false);
        when(activationService.hasEverActivated(deactivatedStagiaire)).thenReturn(true);
        when(formationService.findVisibleFormationOrThrow(eq(5L), any())).thenReturn(formation);
        when(inscriptionRepository.findStagiairesByFormation(formation))
                .thenReturn(List.of(activeStagiaire, deactivatedStagiaire));
        when(messageRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageRecipientRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageMapper.toResponse(any())).thenReturn(MessageResponse.builder().build());
        when(userMapper.toResponse(activeStagiaire)).thenReturn(UserResponse.builder().id(10L).build());

        MessageResponse result = messageService.sendMessage(principal(formateur),
                new SendMessageRequest("Rappel", null, filter(MessageFilterType.FORMATION, 5L, null)));

        assertThat(result.getRecipients()).extracting(UserResponse::getId).containsExactly(10L);
        verify(notificationService, times(1)).notify(any(), any(), any(), any(), any());
        verify(notificationService, never()).notify(eq(11L), any(), any(), any(), any());
    }

    @Test
    void sendGroupMessageWithFormationFilterMissingFormationIdThrowsBadRequest() {
        assertThatThrownBy(() -> messageService.sendMessage(principal(user(1L, Role.SUPER_ADMIN, true)),
                new SendMessageRequest("Rappel", null, filter(MessageFilterType.FORMATION, null, null))))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(formationService);
    }

    @Test
    void sendGroupMessageWithMissingDocsFilterBySuperAdminSucceeds() {
        User stagiaireWithoutDocs = user(10L, Role.STAGIAIRE, true);
        when(inscriptionRepository.findStagiairesWithNoDocuments()).thenReturn(List.of(stagiaireWithoutDocs));
        when(messageRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageRecipientRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageMapper.toResponse(any())).thenReturn(MessageResponse.builder().build());
        when(userMapper.toResponse(any(User.class))).thenReturn(UserResponse.builder().build());

        messageService.sendMessage(principal(user(1L, Role.SUPER_ADMIN, true)),
                new SendMessageRequest("Pensez à vos documents", null, filter(MessageFilterType.MISSING_DOCS, null, null)));

        verify(notificationService).notify(eq(10L), any(), any(), any(), any());
    }

    @Test
    void sendGroupMessageWithMissingDocsFilterByAdminThrowsForbidden() {
        assertThatThrownBy(() -> messageService.sendMessage(principal(user(2L, Role.ADMIN, true)),
                new SendMessageRequest("Pensez à vos documents", null, filter(MessageFilterType.MISSING_DOCS, null, null))))
                .isInstanceOf(UnauthorizedException.class);

        verifyNoInteractions(inscriptionRepository, messageRepository);
    }

    @Test
    void sendGroupMessageWithManualFilterBySuperAdminSendsToGivenUserIds() {
        User u1 = user(10L, Role.STAGIAIRE, true);
        User u2 = user(11L, Role.ADMIN, true);
        when(userRepository.findAllById(List.of(10L, 11L))).thenReturn(List.of(u1, u2));
        when(messageRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageRecipientRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageMapper.toResponse(any())).thenReturn(MessageResponse.builder().build());
        when(userMapper.toResponse(any(User.class))).thenReturn(UserResponse.builder().build());

        messageService.sendMessage(principal(user(1L, Role.SUPER_ADMIN, true)),
                new SendMessageRequest("Salut à vous deux", null, filter(MessageFilterType.MANUAL, null, List.of(10L, 11L))));

        verify(messageRecipientRepository, times(2)).save(any());
        verify(notificationService).notify(eq(10L), any(), any(), any(), any());
        verify(notificationService).notify(eq(11L), any(), any(), any(), any());
    }

    @Test
    void sendGroupMessageWithManualFilterByAdminThrowsForbidden() {
        assertThatThrownBy(() -> messageService.sendMessage(principal(user(2L, Role.ADMIN, true)),
                new SendMessageRequest("Salut", null, filter(MessageFilterType.MANUAL, null, List.of(10L)))))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void sendGroupMessageWithManualFilterEmptyUserIdsThrowsBadRequest() {
        assertThatThrownBy(() -> messageService.sendMessage(principal(user(1L, Role.SUPER_ADMIN, true)),
                new SendMessageRequest("Salut", null, filter(MessageFilterType.MANUAL, null, List.of()))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void sendGroupMessageWithManualFilterUnknownUserIdThrowsResourceNotFound() {
        when(userRepository.findAllById(List.of(10L, 404L))).thenReturn(List.of(user(10L, Role.STAGIAIRE, true)));

        assertThatThrownBy(() -> messageService.sendMessage(principal(user(1L, Role.SUPER_ADMIN, true)),
                new SendMessageRequest("Salut", null, filter(MessageFilterType.MANUAL, null, List.of(10L, 404L)))))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(messageRepository);
    }

    @Test
    void sendGroupMessageWithManualFilterDuplicateUserIdsStillSucceeds() {
        User u1 = user(10L, Role.STAGIAIRE, true);
        when(userRepository.findAllById(List.of(10L))).thenReturn(List.of(u1));
        when(messageRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageRecipientRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageMapper.toResponse(any())).thenReturn(MessageResponse.builder().build());
        when(userMapper.toResponse(any(User.class))).thenReturn(UserResponse.builder().build());

        messageService.sendMessage(principal(user(1L, Role.SUPER_ADMIN, true)),
                new SendMessageRequest("Salut", null, filter(MessageFilterType.MANUAL, null, List.of(10L, 10L))));

        verify(messageRecipientRepository, times(1)).save(any());
    }

    private void stubGroupSave(User sender, User... recipients) {
        Message saved = Message.builder().id(20L).sender(sender).content("Rappel").isGroup(true)
                .createdAt(OffsetDateTime.now()).build();
        when(messageRepository.save(any())).thenReturn(saved);
        when(messageRecipientRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageMapper.toResponse(saved)).thenReturn(MessageResponse.builder().id(20L).group(true).build());
        for (User recipient : recipients) {
            when(userMapper.toResponse(recipient)).thenReturn(UserResponse.builder().id(recipient.getId()).build());
        }
    }

    @Test
    void sendGroupMessageWithExcludedUserIdsSkipsThemForSuperAdmin() {
        User superAdmin = user(1L, Role.SUPER_ADMIN, true);
        Formation formation = Formation.builder().id(5L).build();
        User s1 = user(10L, Role.STAGIAIRE, true);
        User s2 = user(11L, Role.STAGIAIRE, true);
        User s3 = user(12L, Role.STAGIAIRE, true);
        when(formationService.findVisibleFormationOrThrow(eq(5L), any())).thenReturn(formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(s1, s2, s3));
        stubGroupSave(superAdmin, s1, s3);

        MessageResponse result = messageService.sendMessage(principal(superAdmin), new SendMessageRequest("Rappel", null,
                new SendMessageRequest.Filter(MessageFilterType.FORMATION, 5L, null, List.of(11L))));

        verify(messageRecipientRepository, times(2)).save(any());
        verify(notificationService, never()).notify(eq(11L), any(), any(), any(), any());
        assertThat(result.getRecipients()).extracting(UserResponse::getId).containsExactly(10L, 12L);
    }

    @Test
    void sendGroupMessageWithExcludedUserIdsWorksForAdminOnOwnFormation() {
        User formateur = user(2L, Role.ADMIN, true);
        Formation formation = Formation.builder().id(5L).build();
        User s1 = user(10L, Role.STAGIAIRE, true);
        User s2 = user(11L, Role.STAGIAIRE, true);
        when(formationService.findVisibleFormationOrThrow(eq(5L), any())).thenReturn(formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(s1, s2));
        stubGroupSave(formateur, s1);

        MessageResponse result = messageService.sendMessage(principal(formateur), new SendMessageRequest("Rappel", null,
                new SendMessageRequest.Filter(MessageFilterType.FORMATION, 5L, null, List.of(11L))));

        assertThat(result.getRecipients()).extracting(UserResponse::getId).containsExactly(10L);
    }

    @Test
    void sendGroupMessageWithEveryRecipientExcludedThrowsBadRequest() {
        Formation formation = Formation.builder().id(5L).build();
        User s1 = user(10L, Role.STAGIAIRE, true);
        when(formationService.findVisibleFormationOrThrow(eq(5L), any())).thenReturn(formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(s1));

        assertThatThrownBy(() -> messageService.sendMessage(principal(user(1L, Role.SUPER_ADMIN, true)),
                new SendMessageRequest("Rappel", null,
                        new SendMessageRequest.Filter(MessageFilterType.FORMATION, 5L, null, List.of(10L)))))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(messageRepository);
    }

    @Test
    void sendGroupMessageExcludingAnIdOutsideTheGroupChangesNothing() {
        User superAdmin = user(1L, Role.SUPER_ADMIN, true);
        Formation formation = Formation.builder().id(5L).build();
        User s1 = user(10L, Role.STAGIAIRE, true);
        when(formationService.findVisibleFormationOrThrow(eq(5L), any())).thenReturn(formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(s1));
        stubGroupSave(superAdmin, s1);

        MessageResponse result = messageService.sendMessage(principal(superAdmin), new SendMessageRequest("Rappel", null,
                new SendMessageRequest.Filter(MessageFilterType.FORMATION, 5L, null, List.of(999L))));

        assertThat(result.getRecipients()).extracting(UserResponse::getId).containsExactly(10L);
    }

    @ParameterizedTest(name = "{0} sends to a never-activated stagiaire")
    @CsvSource({"SUPER_ADMIN", "ADMIN"})
    void sendGroupMessageReachesStagiairesWhoNeverActivatedTheirAccount(Role senderRole) {
        User sender = user(1L, senderRole, true);
        Formation formation = Formation.builder().id(5L).build();
        User active = user(10L, Role.STAGIAIRE, true);
        User neverActivated = user(11L, Role.STAGIAIRE, false);
        when(activationService.hasEverActivated(neverActivated)).thenReturn(false);
        when(formationService.findVisibleFormationOrThrow(eq(5L), any())).thenReturn(formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(active, neverActivated));
        stubGroupSave(sender, active, neverActivated);

        MessageResponse result = messageService.sendMessage(principal(sender),
                new SendMessageRequest("Rappel", null, filter(MessageFilterType.FORMATION, 5L, null)));

        assertThat(result.getRecipients()).extracting(UserResponse::getId).containsExactly(10L, 11L);
        verify(notificationService).notify(eq(11L), any(), any(), any(), any());
    }

    @Test
    void sendGroupMessageBySuperAdminSkipsSuspendedStagiaires() {
        User superAdmin = user(1L, Role.SUPER_ADMIN, true);
        User active = user(10L, Role.STAGIAIRE, true);
        User suspended = user(11L, Role.STAGIAIRE, false);
        when(activationService.hasEverActivated(suspended)).thenReturn(true);
        when(inscriptionRepository.findStagiairesWithNoDocuments()).thenReturn(List.of(active, suspended));
        stubGroupSave(superAdmin, active);

        MessageResponse result = messageService.sendMessage(principal(superAdmin),
                new SendMessageRequest("Rappel", null, filter(MessageFilterType.MISSING_DOCS, null, null)));

        assertThat(result.getRecipients()).extracting(UserResponse::getId).containsExactly(10L);
        verify(notificationService, never()).notify(eq(11L), any(), any(), any(), any());
    }

    @Test
    void previewGroupRecipientsListsNeverActivatedButNotSuspendedStagiaires() {
        User superAdmin = user(1L, Role.SUPER_ADMIN, true);
        User neverActivated = user(10L, Role.STAGIAIRE, false);
        User suspended = user(11L, Role.STAGIAIRE, false);
        when(activationService.hasEverActivated(neverActivated)).thenReturn(false);
        when(activationService.hasEverActivated(suspended)).thenReturn(true);
        when(inscriptionRepository.findStagiairesWithNoDocuments()).thenReturn(List.of(neverActivated, suspended));
        when(userMapper.toResponse(neverActivated)).thenReturn(UserResponse.builder().id(10L).build());

        List<UserResponse> result = messageService.previewGroupRecipients(principal(superAdmin),
                filter(MessageFilterType.MISSING_DOCS, null, null));

        assertThat(result).extracting(UserResponse::getId).containsExactly(10L);
    }

    @Test
    void sendGroupMessageWithNoResolvedRecipientsThrowsBadRequest() {
        Formation formation = Formation.builder().id(5L).build();
        when(formationService.findVisibleFormationOrThrow(eq(5L), any())).thenReturn(formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of());

        assertThatThrownBy(() -> messageService.sendMessage(principal(user(1L, Role.SUPER_ADMIN, true)),
                new SendMessageRequest("Rappel", null, filter(MessageFilterType.FORMATION, 5L, null))))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(messageRepository);
    }

    @Test
    void previewGroupRecipientsWithMissingDocsFilterReturnsStagiairesWithoutDocs() {
        User stagiaire = user(10L, Role.STAGIAIRE, true);
        when(inscriptionRepository.findStagiairesWithNoDocuments()).thenReturn(List.of(stagiaire));
        when(userMapper.toResponse(stagiaire)).thenReturn(UserResponse.builder().id(10L).build());

        List<UserResponse> result = messageService.previewGroupRecipients(
                principal(user(1L, Role.SUPER_ADMIN, true)), filter(MessageFilterType.MISSING_DOCS, null, null));

        assertThat(result).extracting(UserResponse::getId).containsExactly(10L);
    }

    @Test
    void previewGroupRecipientsWithFormationFilterReturnsEnrolledStagiaires() {
        User formateur = user(2L, Role.ADMIN, true);
        Formation formation = Formation.builder().id(5L).formateur(formateur).build();
        User stagiaire = user(10L, Role.STAGIAIRE, true);
        when(formationService.findVisibleFormationOrThrow(eq(5L), any())).thenReturn(formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(stagiaire));
        when(userMapper.toResponse(stagiaire)).thenReturn(UserResponse.builder().id(10L).build());

        List<UserResponse> result = messageService.previewGroupRecipients(
                principal(formateur), filter(MessageFilterType.FORMATION, 5L, null));

        assertThat(result).hasSize(1);
    }

    @Test
    void previewGroupRecipientsByAdminWithMissingDocsFilterThrowsForbidden() {
        assertThatThrownBy(() -> messageService.previewGroupRecipients(
                principal(user(2L, Role.ADMIN, true)), filter(MessageFilterType.MISSING_DOCS, null, null)))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void previewGroupRecipientsNeverPersistsAnything() {
        Formation formation = Formation.builder().id(5L).build();
        when(formationService.findVisibleFormationOrThrow(eq(5L), any())).thenReturn(formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(user(10L, Role.STAGIAIRE, true)));
        when(userMapper.toResponse(any(User.class))).thenReturn(UserResponse.builder().build());

        messageService.previewGroupRecipients(principal(user(1L, Role.SUPER_ADMIN, true)),
                filter(MessageFilterType.FORMATION, 5L, null));

        verifyNoInteractions(messageRepository, messageRecipientRepository, notificationService);
    }

    @Test
    void markAsReadSetsReadAtOnTheCallersRecipientRow() {
        User currentUser = user(2L, Role.STAGIAIRE, true);
        Message message = Message.builder().id(10L).build();
        MessageRecipient recipientRow = MessageRecipient.builder().id(100L).message(message).recipient(currentUser).build();
        when(messageRepository.findById(10L)).thenReturn(Optional.of(message));
        when(messageRecipientRepository.findByMessageAndRecipient(message, currentUser))
                .thenReturn(Optional.of(recipientRow));

        messageService.markAsRead(principal(currentUser), 10L);

        assertThat(recipientRow.getReadAt()).isNotNull();
    }

    @Test
    void markAsReadIsIdempotentAndDoesNotAdvanceAnAlreadyReadTimestamp() {
        User currentUser = user(2L, Role.STAGIAIRE, true);
        Message message = Message.builder().id(10L).build();
        OffsetDateTime originalReadAt = OffsetDateTime.now().minusHours(1);
        MessageRecipient recipientRow = MessageRecipient.builder().id(100L).message(message)
                .recipient(currentUser).readAt(originalReadAt).build();
        when(messageRepository.findById(10L)).thenReturn(Optional.of(message));
        when(messageRecipientRepository.findByMessageAndRecipient(message, currentUser))
                .thenReturn(Optional.of(recipientRow));

        messageService.markAsRead(principal(currentUser), 10L);

        assertThat(recipientRow.getReadAt()).isEqualTo(originalReadAt);
    }

    @Test
    void markAsReadWithUnknownMessageThrowsResourceNotFound() {
        User currentUser = user(2L, Role.STAGIAIRE, true);
        when(messageRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> messageService.markAsRead(principal(currentUser), 404L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void markAsReadWhenCallerIsNotARecipientThrowsResourceNotFound() {
        User currentUser = user(2L, Role.STAGIAIRE, true);
        Message message = Message.builder().id(10L).build();
        when(messageRepository.findById(10L)).thenReturn(Optional.of(message));
        when(messageRecipientRepository.findByMessageAndRecipient(message, currentUser)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> messageService.markAsRead(principal(currentUser), 10L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getConversationsWithNoPartnersReturnsEmptyListWithoutFurtherQueries() {
        User currentUser = user(1L, Role.SUPER_ADMIN, true);
        when(messageRepository.findConversationPartnerIds(1L)).thenReturn(List.of());

        assertThat(messageService.getConversations(principal(currentUser))).isEmpty();
        verify(messageRepository, never()).findLastMessageIdPerPartner(any(), any());
    }

    @Test
    void getConversationsPicksTheActualLatestMessagePerPartnerAndSortsDescending() {
        User currentUser = user(1L, Role.SUPER_ADMIN, true);
        User older = user(2L, Role.STAGIAIRE, true);
        User newer = user(3L, Role.STAGIAIRE, true);
        when(messageRepository.findConversationPartnerIds(1L)).thenReturn(List.of(2L, 3L));

        MessageRepository.PartnerLastMessageId lastFor2 = partnerLastMessageId(2L, 100L);
        MessageRepository.PartnerLastMessageId lastFor3 = partnerLastMessageId(3L, 101L);
        when(messageRepository.findLastMessageIdPerPartner(1L, List.of(2L, 3L))).thenReturn(List.of(lastFor2, lastFor3));

        Message msgFor2 = Message.builder().id(100L).sender(currentUser).createdAt(OffsetDateTime.now().minusDays(1)).build();
        Message msgFor3 = Message.builder().id(101L).sender(currentUser).createdAt(OffsetDateTime.now()).build();
        when(messageRepository.findAllByIdWithSender(List.of(100L, 101L))).thenReturn(List.of(msgFor2, msgFor3));

        MessageRecipient rowFor2 = MessageRecipient.builder().message(msgFor2).recipient(older).build();
        MessageRecipient rowFor3 = MessageRecipient.builder().message(msgFor3).recipient(newer).build();
        when(messageRecipientRepository.findAllByMessageInAndRecipientIdIn(List.of(msgFor2, msgFor3), List.of(1L, 2L, 3L)))
                .thenReturn(List.of(rowFor2, rowFor3));

        when(messageRecipientRepository.countUnreadGroupedBySender(currentUser)).thenReturn(
                List.of(unreadCount(3L, 2L)));

        when(userRepository.findAllById(List.of(2L, 3L))).thenReturn(List.of(older, newer));
        when(messageMapper.toResponse(msgFor2)).thenReturn(MessageResponse.builder().createdAt(msgFor2.getCreatedAt()).build());
        when(messageMapper.toResponse(msgFor3)).thenReturn(MessageResponse.builder().createdAt(msgFor3.getCreatedAt()).build());
        when(userMapper.toResponse(older)).thenReturn(UserResponse.builder().id(2L).build());
        when(userMapper.toResponse(newer)).thenReturn(UserResponse.builder().id(3L).build());

        List<ConversationResponse> result = messageService.getConversations(principal(currentUser));

        assertThat(result).extracting(ConversationResponse::getConversationId).containsExactly(3L, 2L);
        assertThat(result.get(0).getUnreadCount()).isEqualTo(2);
        assertThat(result.get(1).getUnreadCount()).isEqualTo(0);
    }

    // NOTES-06 du front : chaque conversation porte les formations de l'interlocuteur que l'appelant peut voir.

    private static Formation formation(long id, String intitule, User formateur) {
        return Formation.builder().id(id).intitule(intitule).formateur(formateur)
                .status(FormationStatus.ACTIVE)
                .dateDebut(LocalDate.of(2027, 2, 2)).dateFin(LocalDate.of(2027, 2, 4)).build();
    }

    private static Inscription inscription(User stagiaire, Formation formation) {
        return Inscription.builder().stagiaire(stagiaire).formation(formation).build();
    }

    // Une conversation par interlocuteur, toutes du même instant : seul le champ `formations` est vérifié.
    private void stubConversationsWith(User currentUser, User... partners) {
        List<Long> partnerIds = java.util.Arrays.stream(partners).map(User::getId).toList();
        when(messageRepository.findConversationPartnerIds(currentUser.getId())).thenReturn(partnerIds);
        List<MessageRepository.PartnerLastMessageId> lastIds = partnerIds.stream()
                .map(id -> partnerLastMessageId(id, 100L + id)).toList();
        when(messageRepository.findLastMessageIdPerPartner(currentUser.getId(), partnerIds)).thenReturn(lastIds);
        OffsetDateTime now = OffsetDateTime.now();
        List<Message> messages = partnerIds.stream()
                .map(id -> Message.builder().id(100L + id).sender(currentUser).createdAt(now).build()).toList();
        when(messageRepository.findAllByIdWithSender(any())).thenReturn(messages);
        when(messageRecipientRepository.findAllByMessageInAndRecipientIdIn(any(), any())).thenReturn(List.of());
        when(messageRecipientRepository.countUnreadGroupedBySender(currentUser)).thenReturn(List.of());
        when(userRepository.findAllById(partnerIds)).thenReturn(List.of(partners));
        when(messageMapper.toResponse(any(Message.class)))
                .thenAnswer(call -> MessageResponse.builder().createdAt(now).build());
        when(userMapper.toResponse(any(User.class))).thenReturn(UserResponse.builder().build());
    }

    private static List<String> formationTitlesFor(List<ConversationResponse> conversations, long partnerId) {
        return conversations.stream().filter(c -> c.getConversationId() == partnerId).findFirst().orElseThrow()
                .getFormations().stream().map(ConversationFormationResponse::getIntitule).toList();
    }

    @Test
    void getConversationsGivesTheChargeeEveryFormationOfEachPartnerSortedByTitle() {
        User chargee = user(1L, Role.SUPER_ADMIN, true);
        User stagiaire = user(2L, Role.STAGIAIRE, true);
        User formateur = user(3L, Role.ADMIN, true);
        User otherChargee = user(4L, Role.SUPER_ADMIN, true);
        stubConversationsWith(chargee, stagiaire, formateur, otherChargee);
        Formation secours = formation(10L, "Secours", formateur);
        Formation accueil = formation(11L, "Accueil", user(9L, Role.ADMIN, true));
        when(inscriptionRepository.findAllWithFormationByStagiaireIdIn(List.of(2L)))
                .thenReturn(List.of(inscription(stagiaire, secours), inscription(stagiaire, accueil)));
        when(formationRepository.findAllByFormateur_IdIn(List.of(3L))).thenReturn(List.of(secours));

        List<ConversationResponse> result = messageService.getConversations(principal(chargee));

        assertThat(formationTitlesFor(result, 2L)).containsExactly("Accueil", "Secours");
        assertThat(formationTitlesFor(result, 3L)).containsExactly("Secours");
        assertThat(formationTitlesFor(result, 4L)).isEmpty();
    }

    @Test
    void getConversationsGivesAFormateurOnlyTheFormationsTheyTeach() {
        User formateur = user(1L, Role.ADMIN, true);
        User stagiaire = user(2L, Role.STAGIAIRE, true);
        stubConversationsWith(formateur, stagiaire);
        Formation mine = formation(10L, "Secours", formateur);
        Formation someoneElses = formation(11L, "Accueil", user(9L, Role.ADMIN, true));
        when(inscriptionRepository.findAllWithFormationByStagiaireIdIn(List.of(2L)))
                .thenReturn(List.of(inscription(stagiaire, mine), inscription(stagiaire, someoneElses)));

        List<ConversationResponse> result = messageService.getConversations(principal(formateur));

        assertThat(formationTitlesFor(result, 2L)).containsExactly("Secours");
    }

    @Test
    void getConversationsGivesAStagiaireOnlyTheFormationsTheyShare() {
        User stagiaire = user(1L, Role.STAGIAIRE, true);
        User formateur = user(3L, Role.ADMIN, true);
        stubConversationsWith(stagiaire, formateur);
        Formation shared = formation(10L, "Secours", formateur);
        Formation notMine = formation(11L, "Accueil", formateur);
        when(formationRepository.findAllByFormateur_IdIn(List.of(3L))).thenReturn(List.of(shared, notMine));
        when(inscriptionRepository.findFormationsByStagiaire(stagiaire)).thenReturn(List.of(shared));

        List<ConversationResponse> result = messageService.getConversations(principal(stagiaire));

        assertThat(formationTitlesFor(result, 3L)).containsExactly("Secours");
    }

    @Test
    void getConversationsDescribesEachFormationWithItsStatusAndDates() {
        User chargee = user(1L, Role.SUPER_ADMIN, true);
        User stagiaire = user(2L, Role.STAGIAIRE, true);
        stubConversationsWith(chargee, stagiaire);
        Formation archived = formation(10L, "Secours", user(9L, Role.ADMIN, true));
        archived.setStatus(FormationStatus.ARCHIVED);
        when(inscriptionRepository.findAllWithFormationByStagiaireIdIn(List.of(2L)))
                .thenReturn(List.of(inscription(stagiaire, archived)));

        ConversationFormationResponse described = messageService.getConversations(principal(chargee))
                .get(0).getFormations().get(0);

        assertThat(described.getId()).isEqualTo(10L);
        assertThat(described.getStatus()).isEqualTo(FormationStatus.ARCHIVED);
        assertThat(described.getDateDebut()).isEqualTo(LocalDate.of(2027, 2, 2));
        assertThat(described.getDateFin()).isEqualTo(LocalDate.of(2027, 2, 4));
    }

    @Test
    void getConversationsFlagsOnlyTheConversationsTheCallerArchived() {
        User currentUser = user(1L, Role.STAGIAIRE, true);
        User archivedPartner = user(2L, Role.SUPER_ADMIN, true);
        User activePartner = user(3L, Role.ADMIN, true);
        when(messageRepository.findConversationPartnerIds(1L)).thenReturn(List.of(2L, 3L));
        when(messageRepository.findLastMessageIdPerPartner(1L, List.of(2L, 3L))).thenReturn(
                List.of(partnerLastMessageId(2L, 100L), partnerLastMessageId(3L, 101L)));
        Message msgFor2 = Message.builder().id(100L).sender(archivedPartner).createdAt(OffsetDateTime.now().minusDays(1)).build();
        Message msgFor3 = Message.builder().id(101L).sender(activePartner).createdAt(OffsetDateTime.now()).build();
        when(messageRepository.findAllByIdWithSender(List.of(100L, 101L))).thenReturn(List.of(msgFor2, msgFor3));
        when(messageRecipientRepository.findAllByMessageInAndRecipientIdIn(any(), any())).thenReturn(List.of());
        when(messageRecipientRepository.countUnreadGroupedBySender(currentUser)).thenReturn(List.of());
        when(userRepository.findAllById(List.of(2L, 3L))).thenReturn(List.of(archivedPartner, activePartner));
        when(messageMapper.toResponse(msgFor2)).thenReturn(MessageResponse.builder().createdAt(msgFor2.getCreatedAt()).build());
        when(messageMapper.toResponse(msgFor3)).thenReturn(MessageResponse.builder().createdAt(msgFor3.getCreatedAt()).build());
        when(conversationArchiveRepository.findArchivedPartnerIds(1L)).thenReturn(Set.of(2L));

        List<ConversationResponse> result = messageService.getConversations(principal(currentUser));

        assertThat(result).extracting(ConversationResponse::getConversationId, ConversationResponse::isArchived)
                .containsExactly(tuple(3L, false), tuple(2L, true));
    }

    @Test
    void archiveConversationStoresTheFlagForTheCallerOnly() {
        User me = user(1L, Role.STAGIAIRE, true);
        when(userRepository.existsById(7L)).thenReturn(true);

        messageService.archiveConversation(principal(me), 7L);

        verify(conversationArchiveRepository).archive(1L, 7L);
    }

    @Test
    void archiveConversationWithUnknownPartnerIsNotFound() {
        User me = user(1L, Role.STAGIAIRE, true);
        when(userRepository.existsById(404L)).thenReturn(false);

        assertThatThrownBy(() -> messageService.archiveConversation(principal(me), 404L))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(conversationArchiveRepository);
    }

    @Test
    void unarchiveConversationRemovesTheCallersFlag() {
        User me = user(1L, Role.ADMIN, true);
        when(userRepository.existsById(7L)).thenReturn(true);

        messageService.unarchiveConversation(principal(me), 7L);

        verify(conversationArchiveRepository).unarchive(1L, 7L);
    }

    @Test
    void unarchiveConversationWithUnknownPartnerIsNotFound() {
        User me = user(1L, Role.ADMIN, true);
        when(userRepository.existsById(404L)).thenReturn(false);

        assertThatThrownBy(() -> messageService.unarchiveConversation(principal(me), 404L))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(conversationArchiveRepository);
    }

    @Test
    void sendMessageLeavesArchivedConversationsArchived() {
        User sender = user(1L, Role.SUPER_ADMIN, true);
        User recipient = user(2L, Role.STAGIAIRE, true);
        when(userRepository.findById(2L)).thenReturn(Optional.of(recipient));
        stubSendSucceeds(sender, recipient);

        messageService.sendMessage(principal(sender), new SendMessageRequest("Salut", List.of(2L), null));

        verifyNoInteractions(conversationArchiveRepository);
    }

    @Test
    void getConversationMessagesWithNoSharedHistoryReturnsEmptyListWithoutLookingUpTheUser() {
        User currentUser = user(1L, Role.SUPER_ADMIN, true);
        when(messageRepository.findConversationBetween(1L, 404L)).thenReturn(List.of());

        assertThat(messageService.getConversationMessages(principal(currentUser), 404L)).isEmpty();
        verify(userRepository, never()).findById(any());
    }

    @Test
    void getConversationMessagesResolvesReadAtPerMessageInOneBatchCall() {
        User currentUser = user(1L, Role.SUPER_ADMIN, true);
        User partner = user(2L, Role.STAGIAIRE, true);

        Message fromCurrentUser = Message.builder().id(10L).sender(currentUser).build();
        Message fromPartner = Message.builder().id(11L).sender(partner).build();
        when(messageRepository.findConversationBetween(1L, 2L)).thenReturn(List.of(fromCurrentUser, fromPartner));

        OffsetDateTime readAt = OffsetDateTime.now();
        MessageRecipient recipientRowForFirst = MessageRecipient.builder().message(fromCurrentUser).recipient(partner).readAt(null).build();
        MessageRecipient recipientRowForSecond = MessageRecipient.builder().message(fromPartner).recipient(currentUser).readAt(readAt).build();
        when(messageRecipientRepository.findAllByMessageInAndRecipientIdIn(
                List.of(fromCurrentUser, fromPartner), List.of(1L, 2L)))
                .thenReturn(List.of(recipientRowForFirst, recipientRowForSecond));

        when(messageMapper.toResponse(fromCurrentUser)).thenReturn(MessageResponse.builder().id(10L).build());
        when(messageMapper.toResponse(fromPartner)).thenReturn(MessageResponse.builder().id(11L).build());
        when(userMapper.toResponse(partner)).thenReturn(UserResponse.builder().id(2L).build());
        when(userMapper.toResponse(currentUser)).thenReturn(UserResponse.builder().id(1L).build());

        List<MessageResponse> result = messageService.getConversationMessages(principal(currentUser), 2L);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getReadAt()).isNull();
        assertThat(result.get(1).getReadAt()).isEqualTo(readAt);

        verify(messageRecipientRepository, never()).findByMessageAndRecipient(any(), any());
    }

    @Test
    void getConversationMessagesToleratesMoreThanOneRecipientRowForTheSameMessage() {
        User currentUser = user(1L, Role.SUPER_ADMIN, true);
        Message groupMessage = Message.builder().id(10L).sender(currentUser).isGroup(true).build();
        when(messageRepository.findConversationBetween(1L, 2L)).thenReturn(List.of(groupMessage));

        MessageRecipient rowA = MessageRecipient.builder().message(groupMessage).recipient(user(2L, Role.STAGIAIRE, true)).build();
        MessageRecipient rowB = MessageRecipient.builder().message(groupMessage).recipient(user(3L, Role.STAGIAIRE, true)).build();
        when(messageRecipientRepository.findAllByMessageInAndRecipientIdIn(List.of(groupMessage), List.of(1L, 2L)))
                .thenReturn(List.of(rowA, rowB));
        when(messageMapper.toResponse(groupMessage)).thenReturn(MessageResponse.builder().id(10L).build());
        when(userMapper.toResponse(any(User.class))).thenReturn(UserResponse.builder().build());

        List<MessageResponse> result = messageService.getConversationMessages(principal(currentUser), 2L);

        assertThat(result).hasSize(1);
    }

    private static MessageRepository.PartnerLastMessageId partnerLastMessageId(long partnerId, long messageId) {
        return new MessageRepository.PartnerLastMessageId() {
            @Override
            public Long getPartnerId() {
                return partnerId;
            }

            @Override
            public Long getMessageId() {
                return messageId;
            }
        };
    }

    private static MessageRecipientRepository.UnreadCountBySender unreadCount(long senderId, long count) {
        return new MessageRecipientRepository.UnreadCountBySender() {
            @Override
            public Long getSenderId() {
                return senderId;
            }

            @Override
            public Long getUnreadCount() {
                return count;
            }
        };
    }

    private Message stubSendSucceeds(User sender, User recipient) {
        Message saved = Message.builder().id(1L).sender(sender).content("Salut").createdAt(OffsetDateTime.now()).build();
        when(messageRepository.save(any())).thenReturn(saved);
        when(messageRecipientRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageMapper.toResponse(saved)).thenReturn(MessageResponse.builder().id(1L).createdAt(saved.getCreatedAt()).build());
        when(userMapper.toResponse(any(User.class))).thenReturn(UserResponse.builder().build());
        return saved;
    }

    @Test
    void getRecipientsReturnsOnlyUsersTheCallerMayMessageExcludingSelf() {
        User me = user(1, Role.STAGIAIRE, true);
        User superAdmin = user(2, Role.SUPER_ADMIN, true);
        User activeAdmin = user(3, Role.ADMIN, true);
        User inactiveAdmin = user(4, Role.ADMIN, false);
        User otherStagiaire = user(5, Role.STAGIAIRE, true);
        when(userRepository.findAll()).thenReturn(List.of(me, superAdmin, activeAdmin, inactiveAdmin, otherStagiaire));
        when(userMapper.toResponse(any(User.class))).thenAnswer(inv -> {
            UserResponse r = new UserResponse();
            r.setId(((User) inv.getArgument(0)).getId());
            return r;
        });

        List<UserResponse> result = messageService.getRecipients(principal(me));

        assertThat(result).extracting(UserResponse::getId).containsExactly(2L, 3L);
    }

    @Test
    void markConversationAsReadStampsEveryUnreadRowFromThatPartner() {
        User me = user(1, Role.STAGIAIRE, true);
        MessageRecipient unread1 = MessageRecipient.builder().build();
        MessageRecipient unread2 = MessageRecipient.builder().build();
        when(userRepository.existsById(7L)).thenReturn(true);
        when(messageRecipientRepository.findUnreadFromSender(me, 7L)).thenReturn(List.of(unread1, unread2));

        messageService.markConversationAsRead(principal(me), 7L);

        assertThat(unread1.getReadAt()).isNotNull();
        assertThat(unread2.getReadAt()).isNotNull();
    }

    @Test
    void markConversationAsReadWithUnknownPartnerIsNotFound() {
        User me = user(1, Role.STAGIAIRE, true);
        when(userRepository.existsById(404L)).thenReturn(false);

        assertThatThrownBy(() -> messageService.markConversationAsRead(principal(me), 404L))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(messageRecipientRepository, never()).findUnreadFromSender(any(), any());
    }
}
