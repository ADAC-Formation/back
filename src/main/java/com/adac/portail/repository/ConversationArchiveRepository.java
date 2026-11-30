package com.adac.portail.repository;

import com.adac.portail.entity.ConversationArchive;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Set;

public interface ConversationArchiveRepository extends JpaRepository<ConversationArchive, Long> {

    // Idempotent, y compris pour deux appels simultanés : la contrainte unique écarte le doublon sans erreur.
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO conversation_archives (user_id, partner_id)
            VALUES (:userId, :partnerId)
            ON CONFLICT (user_id, partner_id) DO NOTHING
            """)
    void archive(@Param("userId") Long userId, @Param("partnerId") Long partnerId);

    @Modifying
    @Query("DELETE FROM ConversationArchive ca WHERE ca.user.id = :userId AND ca.partner.id = :partnerId")
    void unarchive(@Param("userId") Long userId, @Param("partnerId") Long partnerId);

    @Query("SELECT ca.partner.id FROM ConversationArchive ca WHERE ca.user.id = :userId")
    Set<Long> findArchivedPartnerIds(@Param("userId") Long userId);
}
