package com.adac.portail.service;

import com.adac.portail.dto.request.MessageFilterType;
import com.adac.portail.dto.request.SendMessageRequest;
import com.adac.portail.dto.response.ConversationFormationResponse;
import com.adac.portail.dto.response.ConversationResponse;
import com.adac.portail.dto.response.MessageResponse;
import com.adac.portail.dto.response.UserResponse;
import com.adac.portail.entity.Formation;
import com.adac.portail.entity.Message;
import com.adac.portail.entity.MessageRecipient;
import com.adac.portail.entity.User;
import com.adac.portail.entity.enums.EntityType;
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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class MessageServiceImpl implements MessageService {

    private static final Logger log = LoggerFactory.getLogger(MessageServiceImpl.class);

    private static final String UNAUTHORIZED_MESSAGE = "Vous ne pouvez pas écrire à ce destinataire";
    private static final String NOT_FOUND_MESSAGE = "Message introuvable";
    private static final String SUPER_ADMIN_ONLY = "Ce filtre est réservé au Super Admin";
    private static final String GROUP_SEND_RESTRICTED = "L'envoi groupé est réservé au Super Admin et aux formateurs";
    private static final String NO_RECIPIENTS_RESOLVED = "Aucun destinataire trouvé pour ce filtre";
    private static final String USER_NOT_FOUND = "Utilisateur introuvable";

    private final MessageRepository messageRepository;
    private final MessageRecipientRepository messageRecipientRepository;
    private final UserRepository userRepository;
    private final MessageMapper messageMapper;
    private final UserMapper userMapper;
    private final NotificationService notificationService;
    private final FormationService formationService;
    private final InscriptionRepository inscriptionRepository;
    private final FormationRepository formationRepository;
    private final PlatformTransactionManager transactionManager;
    private final ActivationService activationService;
    private final ConversationArchiveRepository conversationArchiveRepository;

    @Override
    @Transactional(readOnly = true)
    public List<ConversationResponse> getConversations(AdacUserDetails principal) {
        User currentUser = principal.getUser();
        List<Long> partnerIds = messageRepository.findConversationPartnerIds(currentUser.getId());
        if (partnerIds.isEmpty()) {
            return List.of();
        }

        Map<Long, Long> lastMessageIdByPartnerId = messageRepository
                .findLastMessageIdPerPartner(currentUser.getId(), partnerIds).stream()
                .collect(Collectors.toMap(
                        MessageRepository.PartnerLastMessageId::getPartnerId,
                        MessageRepository.PartnerLastMessageId::getMessageId));
        List<Message> lastMessages = messageRepository.findAllByIdWithSender(
                List.copyOf(lastMessageIdByPartnerId.values()));
        Map<Long, Message> lastMessageById = lastMessages.stream()
                .collect(Collectors.toMap(Message::getId, Function.identity()));

        List<Long> relevantRecipientIds = concat(currentUser.getId(), partnerIds);
        Map<Long, MessageRecipient> recipientRowByMessageId = resolveRecipientRows(lastMessages, relevantRecipientIds);

        Map<Long, Long> unreadCountBySenderId = messageRecipientRepository.countUnreadGroupedBySender(currentUser)
                .stream()
                .collect(Collectors.toMap(
                        MessageRecipientRepository.UnreadCountBySender::getSenderId,
                        MessageRecipientRepository.UnreadCountBySender::getUnreadCount));

        Map<Long, User> partnerById = userRepository.findAllById(partnerIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, List<ConversationFormationResponse>> formationsByPartnerId =
                visibleFormationsByPartner(currentUser, partnerById.values());
        Set<Long> archivedPartnerIds = conversationArchiveRepository.findArchivedPartnerIds(currentUser.getId());

        return lastMessageIdByPartnerId.entrySet().stream()
                .map(entry -> {
                    Long partnerId = entry.getKey();
                    Message lastMessage = lastMessageById.get(entry.getValue());
                    return ConversationResponse.builder()
                            .conversationId(partnerId)
                            .participant(userMapper.toResponse(partnerById.get(partnerId)))
                            .lastMessage(toMessageResponse(lastMessage, recipientRowByMessageId.get(lastMessage.getId())))
                            .unreadCount(unreadCountBySenderId.getOrDefault(partnerId, 0L).intValue())
                            .formations(formationsByPartnerId.getOrDefault(partnerId, List.of()))
                            .archived(archivedPartnerIds.contains(partnerId))
                            .build();
                })
                .sorted(Comparator.comparing((ConversationResponse c) -> c.getLastMessage().getCreatedAt()).reversed())
                .toList();
    }

    // Formations de chaque interlocuteur (NOTES-06 du front) : celles où un stagiaire est inscrit, celles qu'un
    // formateur anime ; aucune pour une chargée de formation. Deux requêtes pour toute la liste, puis seules
    // restent les formations que l'appelant peut voir, triées par intitulé.
    private Map<Long, List<ConversationFormationResponse>> visibleFormationsByPartner(User caller, Collection<User> partners) {
        List<Long> stagiaireIds = idsWithRole(partners, Role.STAGIAIRE);
        List<Long> formateurIds = idsWithRole(partners, Role.ADMIN);
        Map<Long, List<Formation>> formationsByPartnerId = new HashMap<>();
        if (!stagiaireIds.isEmpty()) {
            inscriptionRepository.findAllWithFormationByStagiaireIdIn(stagiaireIds).forEach(inscription ->
                    formationsByPartnerId.computeIfAbsent(inscription.getStagiaire().getId(), id -> new ArrayList<>())
                            .add(inscription.getFormation()));
        }
        if (!formateurIds.isEmpty()) {
            formationRepository.findAllByFormateur_IdIn(formateurIds).forEach(formation ->
                    formationsByPartnerId.computeIfAbsent(formation.getFormateur().getId(), id -> new ArrayList<>())
                            .add(formation));
        }
        if (formationsByPartnerId.isEmpty()) {
            return Map.of();
        }

        Predicate<Formation> visible = formationVisibleTo(caller);
        return formationsByPartnerId.entrySet().stream().collect(Collectors.toMap(
                Map.Entry::getKey,
                entry -> entry.getValue().stream()
                        .filter(visible)
                        .sorted(Comparator.comparing(Formation::getIntitule, String.CASE_INSENSITIVE_ORDER))
                        .map(MessageServiceImpl::toConversationFormation)
                        .toList()));
    }

    private static List<Long> idsWithRole(Collection<User> users, Role role) {
        return users.stream().filter(user -> user.getRole() == role).map(User::getId).toList();
    }

    // Chargée de formation : toutes ; formateur : celles qu'il anime ; stagiaire : celles où il est inscrit.
    private Predicate<Formation> formationVisibleTo(User caller) {
        return switch (caller.getRole()) {
            case SUPER_ADMIN -> formation -> true;
            case ADMIN -> formation -> formation.getFormateur() != null
                    && caller.getId().equals(formation.getFormateur().getId());
            case STAGIAIRE -> {
                Set<Long> enrolledIds = inscriptionRepository.findFormationsByStagiaire(caller).stream()
                        .map(Formation::getId).collect(Collectors.toSet());
                yield formation -> enrolledIds.contains(formation.getId());
            }
        };
    }

    private static ConversationFormationResponse toConversationFormation(Formation formation) {
        return ConversationFormationResponse.builder()
                .id(formation.getId())
                .intitule(formation.getIntitule())
                .status(formation.getStatus())
                .dateDebut(formation.getDateDebut())
                .dateFin(formation.getDateFin())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MessageResponse> getConversationMessages(AdacUserDetails principal, Long conversationId) {
        Long currentUserId = principal.getUser().getId();
        List<Message> thread = messageRepository.findConversationBetween(currentUserId, conversationId);
        if (thread.isEmpty()) {

            return List.of();
        }

        Map<Long, MessageRecipient> recipientRowByMessageId = resolveRecipientRows(
                thread, List.of(currentUserId, conversationId));

        return thread.stream()
                .map(message -> toMessageResponse(message, recipientRowByMessageId.get(message.getId())))
                .toList();
    }

    @Override
    @Transactional
    public MessageResponse sendMessage(AdacUserDetails principal, SendMessageRequest request) {
        User sender = principal.getUser();
        boolean hasRecipientIds = request.getRecipientIds() != null;
        boolean hasFilter = request.getFilter() != null;
        if (hasRecipientIds == hasFilter) {
            throw new BadRequestException(
                    "Fournir exactement un des deux : recipientIds (individuel) ou filter (groupé)");
        }

        return hasFilter
                ? sendGroupMessage(principal, request.getContent(), request.getFilter())
                : sendIndividualMessage(sender, request.getContent(), request.getRecipientIds());
    }

    private MessageResponse sendIndividualMessage(User sender, String content, List<Long> recipientIds) {

        if (recipientIds.size() != 1) {
            throw new BadRequestException(
                    "recipientIds doit contenir exactement un destinataire pour un envoi individuel");
        }

        User recipient = userRepository.findById(recipientIds.get(0))
                .filter(target -> canMessage(sender.getRole(), target))
                .orElseThrow(() -> new UnauthorizedException(UNAUTHORIZED_MESSAGE));

        Message message = messageRepository.save(Message.builder()
                .sender(sender)
                .content(content)
                .isGroup(false)
                .build());
        MessageRecipient recipientRow = messageRecipientRepository.save(MessageRecipient.builder()
                .message(message)
                .recipient(recipient)
                .build());
        notifyAfterCommit(recipient.getId(), NotificationType.NEW_MESSAGE,
                "Nouveau message de " + sender.getPrenom() + " " + sender.getNom(),
                EntityType.MESSAGE, sender.getId());

        return toMessageResponse(message, recipientRow);
    }

    private MessageResponse sendGroupMessage(AdacUserDetails principal, String content, SendMessageRequest.Filter filter) {
        User sender = principal.getUser();
        List<User> recipients = resolveGroupRecipients(principal, filter);
        if (recipients.isEmpty()) {
            throw new BadRequestException(NO_RECIPIENTS_RESOLVED);
        }

        Message message = messageRepository.save(Message.builder()
                .sender(sender)
                .content(content)
                .isGroup(true)
                .build());

        List<UserResponse> recipientResponses = new ArrayList<>();
        for (User recipient : recipients) {
            messageRecipientRepository.save(MessageRecipient.builder()
                    .message(message)
                    .recipient(recipient)
                    .build());
            notifyAfterCommit(recipient.getId(), NotificationType.NEW_MESSAGE,
                    "Nouveau message de " + sender.getPrenom() + " " + sender.getNom(),
                    EntityType.MESSAGE, sender.getId());
            recipientResponses.add(userMapper.toResponse(recipient));
        }

        MessageResponse response = messageMapper.toResponse(message);
        response.setRecipients(recipientResponses);
        return response;
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserResponse> previewGroupRecipients(AdacUserDetails principal, SendMessageRequest.Filter filter) {
        return resolveGroupRecipients(principal, filter).stream().map(userMapper::toResponse).toList();
    }

    private List<User> resolveGroupRecipients(AdacUserDetails principal, SendMessageRequest.Filter filter) {
        User caller = principal.getUser();
        List<User> resolved = switch (filter.getType()) {
            case FORMATION -> resolveFormationRecipients(principal, filter.getFormationId());
            case MISSING_DOCS -> {
                requireSuperAdmin(caller);
                yield inscriptionRepository.findStagiairesWithNoDocuments();
            }
            case MANUAL -> {
                requireSuperAdmin(caller);
                yield resolveManualRecipients(filter.getUserIds());
            }
        };
        Set<Long> excluded = filter.getExcludedUserIds() == null ? Set.of() : new HashSet<>(filter.getExcludedUserIds());
        return resolved.stream()
                .filter(target -> !excluded.contains(target.getId()))
                .filter(target -> canReceiveGroupMessage(caller.getRole(), target))
                .toList();
    }

    private List<User> resolveFormationRecipients(AdacUserDetails principal, Long formationId) {
        if (formationId == null) {
            throw new BadRequestException("formationId est requis pour le filtre FORMATION");
        }
        if (principal.getUser().getRole() == Role.STAGIAIRE) {
            throw new UnauthorizedException(GROUP_SEND_RESTRICTED);
        }
        Formation formation = formationService.findVisibleFormationOrThrow(formationId, principal);
        return inscriptionRepository.findStagiairesByFormation(formation);
    }

    private List<User> resolveManualRecipients(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            throw new BadRequestException("userIds est requis et non vide pour le filtre MANUAL");
        }

        List<Long> distinctIds = userIds.stream().distinct().toList();
        List<User> found = userRepository.findAllById(distinctIds);
        if (found.size() != distinctIds.size()) {
            throw new ResourceNotFoundException("Un ou plusieurs destinataires sont introuvables");
        }
        return found;
    }

    private void requireSuperAdmin(User caller) {
        if (caller.getRole() != Role.SUPER_ADMIN) {
            throw new UnauthorizedException(SUPER_ADMIN_ONLY);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserResponse> getRecipients(AdacUserDetails principal) {
        User caller = principal.getUser();
        // ponytail: loads all users and filters in memory; fine for an ADAC-sized user base, move to a query if it grows
        return userRepository.findAll().stream()
                .filter(target -> !target.getId().equals(caller.getId()))
                .filter(target -> canMessage(caller.getRole(), target))
                .map(userMapper::toResponse)
                .toList();
    }

    @Override
    @Transactional
    public void markConversationAsRead(AdacUserDetails principal, Long conversationId) {
        assertUserExists(conversationId);
        OffsetDateTime now = OffsetDateTime.now();
        messageRecipientRepository.findUnreadFromSender(principal.getUser(), conversationId)
                .forEach(row -> row.setReadAt(now));
    }

    // Archivage propre à l'appelant (NOTES-20 du front) : l'interlocuteur n'en sait rien, et un nouveau message
    // ne désarchive pas la conversation. Idempotent dans les deux sens.
    @Override
    @Transactional
    public void archiveConversation(AdacUserDetails principal, Long conversationId) {
        assertUserExists(conversationId);
        conversationArchiveRepository.archive(principal.getUser().getId(), conversationId);
    }

    @Override
    @Transactional
    public void unarchiveConversation(AdacUserDetails principal, Long conversationId) {
        assertUserExists(conversationId);
        conversationArchiveRepository.unarchive(principal.getUser().getId(), conversationId);
    }

    private void assertUserExists(Long userId) {
        if (!userRepository.existsById(userId)) {
            throw new ResourceNotFoundException(USER_NOT_FOUND);
        }
    }

    @Override
    @Transactional
    public void markAsRead(AdacUserDetails principal, Long messageId) {
        Message message = messageRepository.findById(messageId)
                .orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND_MESSAGE));
        MessageRecipient recipientRow = messageRecipientRepository
                .findByMessageAndRecipient(message, principal.getUser())

                .orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND_MESSAGE));

        if (recipientRow.getReadAt() == null) {
            recipientRow.setReadAt(OffsetDateTime.now());
        }
    }

    // A group message reaches active accounts and accounts that never activated (the message waits in their thread
    // and bell until their first login), but not suspended ones. Everything else follows canMessage, except that a
    // never-activated target is no longer refused to an ADMIN sender just for being inactive.
    private boolean canReceiveGroupMessage(Role senderRole, User target) {
        if (target.isActive()) {
            return canMessage(senderRole, target);
        }
        if (activationService.hasEverActivated(target)) {
            return false;
        }
        return senderRole == Role.SUPER_ADMIN || (senderRole == Role.ADMIN && target.getRole() != Role.SUPER_ADMIN);
    }

    private boolean canMessage(Role senderRole, User target) {
        return switch (senderRole) {
            case SUPER_ADMIN -> true;
            case ADMIN -> target.getRole() == Role.SUPER_ADMIN
                    || ((target.getRole() == Role.ADMIN || target.getRole() == Role.STAGIAIRE) && target.isActive());
            case STAGIAIRE -> target.getRole() == Role.SUPER_ADMIN
                    || (target.getRole() == Role.ADMIN && target.isActive());
        };
    }

    private void notifyAfterCommit(Long recipientId, NotificationType type, String content,
            EntityType entityType, Long entityId) {
        Runnable send = () -> {
            try {
                notificationService.notify(recipientId, type, content, entityType, entityId);
            } catch (RuntimeException e) {

                log.warn("Failed to create notification for message send", e);
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                // The message transaction is already committed here: a plain @Transactional notify() would
                // join it and its INSERT would never be flushed, so the notification gets its own transaction.
                TransactionTemplate template = new TransactionTemplate(transactionManager);
                template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                template.executeWithoutResult(status -> send.run());
            }
        });
    }

    private Map<Long, MessageRecipient> resolveRecipientRows(List<Message> messages, List<Long> candidateRecipientIds) {
        return messageRecipientRepository.findAllByMessageInAndRecipientIdIn(messages, candidateRecipientIds)
                .stream()
                .collect(Collectors.toMap(mr -> mr.getMessage().getId(), Function.identity(), (first, second) -> first));
    }

    private MessageResponse toMessageResponse(Message message, MessageRecipient recipientRow) {
        MessageResponse response = messageMapper.toResponse(message);
        if (recipientRow != null) {
            response.setRecipients(List.of(userMapper.toResponse(recipientRow.getRecipient())));
            response.setReadAt(recipientRow.getReadAt());
        }
        return response;
    }

    private static List<Long> concat(Long id, List<Long> ids) {
        return Stream.concat(Stream.of(id), ids.stream()).toList();
    }
}
