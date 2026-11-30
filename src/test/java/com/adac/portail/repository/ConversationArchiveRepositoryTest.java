package com.adac.portail.repository;

import com.adac.portail.entity.User;
import com.adac.portail.entity.enums.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("dev")
class ConversationArchiveRepositoryTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ConversationArchiveRepository conversationArchiveRepository;

    private User save(String email) {
        return userRepository.save(User.builder()
                .email(email)
                .passwordHash("hashed")
                .nom("Doe")
                .prenom("Jane")
                .role(Role.STAGIAIRE)
                .build());
    }

    @Test
    void archiveTwiceKeepsASingleRow() {
        User me = save("ca-repo-twice-me@adac.fr");
        User partner = save("ca-repo-twice-partner@adac.fr");

        conversationArchiveRepository.archive(me.getId(), partner.getId());
        conversationArchiveRepository.archive(me.getId(), partner.getId());

        assertThat(conversationArchiveRepository.findArchivedPartnerIds(me.getId()))
                .containsExactly(partner.getId());
        assertThat(conversationArchiveRepository.count()).isEqualTo(1);
    }

    @Test
    void findArchivedPartnerIdsReturnsOnlyTheCallersOwnArchives() {
        User me = save("ca-repo-own-me@adac.fr");
        User other = save("ca-repo-own-other@adac.fr");
        User partner = save("ca-repo-own-partner@adac.fr");

        conversationArchiveRepository.archive(other.getId(), partner.getId());
        conversationArchiveRepository.archive(partner.getId(), me.getId());

        assertThat(conversationArchiveRepository.findArchivedPartnerIds(me.getId())).isEmpty();
        assertThat(conversationArchiveRepository.findArchivedPartnerIds(partner.getId()))
                .containsExactly(me.getId());
    }

    @Test
    void unarchiveRemovesOnlyThatConversationForThatUser() {
        User me = save("ca-repo-un-me@adac.fr");
        User a = save("ca-repo-un-a@adac.fr");
        User b = save("ca-repo-un-b@adac.fr");
        conversationArchiveRepository.archive(me.getId(), a.getId());
        conversationArchiveRepository.archive(me.getId(), b.getId());
        conversationArchiveRepository.archive(a.getId(), me.getId());

        conversationArchiveRepository.unarchive(me.getId(), a.getId());

        assertThat(conversationArchiveRepository.findArchivedPartnerIds(me.getId())).containsExactly(b.getId());
        assertThat(conversationArchiveRepository.findArchivedPartnerIds(a.getId())).containsExactly(me.getId());
    }

    @Test
    void unarchiveWithoutAnArchiveChangesNothing() {
        User me = save("ca-repo-none-me@adac.fr");
        User partner = save("ca-repo-none-partner@adac.fr");

        conversationArchiveRepository.unarchive(me.getId(), partner.getId());

        assertThat(conversationArchiveRepository.findArchivedPartnerIds(me.getId())).isEmpty();
    }
}
