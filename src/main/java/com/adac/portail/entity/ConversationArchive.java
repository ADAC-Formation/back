package com.adac.portail.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * Conversation archivée par un utilisateur (NOTES-20 du front). Une conversation n'a pas d'entité propre :
 * c'est la paire (utilisateur, interlocuteur). L'archivage est propre à chacun : {@code user} range la
 * conversation, {@code partner} la voit toujours. Un nouveau message ne la désarchive pas.
 */
@Entity
@Table(name = "conversation_archives", uniqueConstraints = {
        @UniqueConstraint(name = "uk_conversation_archives_user_partner", columnNames = {"user_id", "partner_id"})
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConversationArchive {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "partner_id", nullable = false)
    private User partner;

    @Column(name = "archived_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime archivedAt;
}
