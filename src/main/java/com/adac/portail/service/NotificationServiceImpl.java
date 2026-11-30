package com.adac.portail.service;

import com.adac.portail.dto.response.NotificationResponse;
import com.adac.portail.dto.response.UnreadNotificationsResponse;
import com.adac.portail.entity.Notification;
import com.adac.portail.entity.User;
import com.adac.portail.entity.enums.EntityType;
import com.adac.portail.entity.enums.NotificationType;
import com.adac.portail.exception.ResourceNotFoundException;
import com.adac.portail.mapper.NotificationMapper;
import com.adac.portail.repository.NotificationRepository;
import com.adac.portail.repository.UserRepository;
import com.adac.portail.security.AdacUserDetails;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationServiceImpl.class);

    private static final int CONTENT_MAX_LENGTH = 255;
    private static final String NOT_FOUND_MESSAGE = "Notification introuvable";
    private static final String NOTIFICATIONS_PATH = "/notifications";

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final NotificationMapper notificationMapper;
    private final NotificationEmailDispatcher emailDispatcher;
    private final ActivationService activationService;

    @Override
    @Transactional
    public void notify(Long recipientId, NotificationType type, String content, EntityType entityType, Long entityId) {
        User recipient = userRepository.findById(recipientId)
                .orElseThrow(() -> new ResourceNotFoundException("Utilisateur introuvable"));
        // Lu avant l'enregistrement, sinon la nouvelle notification se trouverait elle-même.
        boolean sameNotificationStillUnread = notificationRepository
                .existsByRecipientAndTypeAndEntityTypeAndEntityIdAndIsReadFalseAndDeletedFromBellFalse(
                        recipient, type, entityType, entityId);
        String storedContent = truncate(content);
        notificationRepository.save(Notification.builder()
                .recipient(recipient)
                .type(type)
                .content(storedContent)
                .entityType(entityType)
                .entityId(entityId)
                .build());
        if (type.sendsEmail() && !sameNotificationStillUnread && !isSuspended(recipient)) {
            emailAfterCommit(recipient, storedContent, pathFor(entityType, entityId));
        }
    }

    // Chaque notification part aussi par e-mail, sauf si une notification non lue du même type pour la même chose
    // en a déjà annoncé une (décisions M2 et M4 du front) ou si son type reste dans la cloche (V9, NOTES-07). Après le commit : jamais d'e-mail pour une notification
    // annulée par un rollback.
    private void emailAfterCommit(User recipient, String content, String path) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            emailDispatcher.send(recipient, content, path);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                emailDispatcher.send(recipient, content, path);
            }
        });
    }

    // Suspendu = inactif après une activation (même règle que les inscriptions et le message groupé). Un compte
    // suspendu ne reçoit plus d'e-mail ; un compte jamais activé, si (décision de Manon du 2026-11-30).
    private boolean isSuspended(User user) {
        return !user.isActive() && activationService.hasEverActivated(user);
    }

    // Mêmes cibles que la cloche du front (notificationTargets.js) : MESSAGE = l'autre participant.
    private static String pathFor(EntityType entityType, Long entityId) {
        if (entityType == null || entityId == null) {
            return NOTIFICATIONS_PATH;
        }
        return switch (entityType) {
            case MESSAGE -> "/messages/" + entityId;
            case FORMATION -> "/formations/" + entityId;
            case USER -> "/admin/formateurs/" + entityId;
        };
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationResponse> getNotifications(AdacUserDetails principal, Boolean read) {
        User caller = principal.getUser();
        List<Notification> notifications = read == null
                ? notificationRepository.findTop200ByRecipientOrderByCreatedAtDesc(caller)
                : notificationRepository.findTop200ByRecipientAndIsReadOrderByCreatedAtDesc(caller, read);
        return notifications.stream().map(notificationMapper::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public UnreadNotificationsResponse getUnread(AdacUserDetails principal) {
        User caller = principal.getUser();
        List<NotificationResponse> notifications = notificationRepository
                .findTop50ByRecipientAndIsReadFalseAndDeletedFromBellFalseOrderByCreatedAtDesc(caller).stream()
                .map(notificationMapper::toResponse)
                .toList();

        long count = notificationRepository.countByRecipientAndIsReadFalseAndDeletedFromBellFalse(caller);
        return UnreadNotificationsResponse.builder()
                .count((int) count)
                .notifications(notifications)
                .build();
    }

    @Override
    @Transactional
    public NotificationResponse markAsRead(AdacUserDetails principal, Long notificationId) {
        Notification notification = findOwnedOrThrow(principal, notificationId);

        notification.setRead(true);
        return notificationMapper.toResponse(notification);
    }

    @Override
    @Transactional
    public void markAllAsRead(AdacUserDetails principal) {
        notificationRepository.markAllAsReadForRecipient(principal.getUser());
    }

    @Override
    @Transactional
    public void deleteFromBell(AdacUserDetails principal, Long notificationId) {
        Notification notification = findOwnedOrThrow(principal, notificationId);
        notification.setDeletedFromBell(true);
    }

    private Notification findOwnedOrThrow(AdacUserDetails principal, Long notificationId) {
        return notificationRepository.findByIdAndRecipient(notificationId, principal.getUser())
                .orElseThrow(() -> {
                    log.warn("Notification {} not found or not owned by user {}",
                            notificationId, principal.getUser().getId());
                    return new ResourceNotFoundException(NOT_FOUND_MESSAGE);
                });
    }

    private String truncate(String content) {
        return content.length() > CONTENT_MAX_LENGTH ? content.substring(0, CONTENT_MAX_LENGTH) : content;
    }
}
