package com.adac.portail.repository;

import com.adac.portail.entity.Category;
import com.adac.portail.entity.Document;
import com.adac.portail.entity.Formation;
import com.adac.portail.entity.Inscription;
import com.adac.portail.entity.User;
import com.adac.portail.entity.enums.DocumentCategory;
import com.adac.portail.entity.enums.FormationStatus;
import com.adac.portail.entity.enums.Modalite;
import com.adac.portail.entity.enums.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("dev")
class DocumentRepositoryTest {

    // NOTES-07 du front : un document peut appartenir au compte d'un formateur (« Parcours et qualifications »).
    @Test
    void documentOwnedByAccountIsListedByOwner() {
        User formateur = userRepository.save(User.builder()
                .email("document-repo-owner@adac.fr")
                .passwordHash("hashed")
                .nom("Martin")
                .prenom("Jeanne")
                .role(Role.ADMIN)
                .build());

        documentRepository.saveAndFlush(Document.builder()
                .fileName("cv.pdf")
                .fileUrl("https://supabase.example/cv.pdf")
                .storagePath("users/1/cv.pdf")
                .fileSize(1024L)
                .mimeType("application/pdf")
                .uploadedBy(formateur)
                .owner(formateur)
                .category(DocumentCategory.QUALIFICATION)
                .build());

        assertThat(documentRepository.findAllByOwner(formateur))
                .singleElement()
                .satisfies(document -> {
                    assertThat(document.getOwner().getId()).isEqualTo(formateur.getId());
                    assertThat(document.getFormation()).isNull();
                    assertThat(document.getInscription()).isNull();
                });
    }

    // NOTES-08 du front : les fichiers d'un compte sont rangés par catégorie (qualifications, supports à envoyer).
    @Test
    void accountDocumentsAreListedByOwnerAndCategory() {
        User formateur = saveFormateur("document-repo-category@adac.fr");
        documentRepository.saveAndFlush(accountDocument(formateur, "cv.pdf", DocumentCategory.QUALIFICATION));
        documentRepository.saveAndFlush(accountDocument(formateur, "support.pdf", DocumentCategory.LIBRARY));

        assertThat(documentRepository.findAllByOwnerAndCategory(formateur, DocumentCategory.LIBRARY))
                .extracting(Document::getFileName)
                .containsExactly("support.pdf");
    }

    @Test
    void accountDocumentWithoutCategoryViolatesCheckConstraint() {
        User formateur = saveFormateur("document-repo-no-category@adac.fr");

        assertThatThrownBy(() -> documentRepository.saveAndFlush(accountDocument(formateur, "cv.pdf", null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void formationDocumentWithCategoryViolatesCheckConstraint() {
        User uploader = saveFormateur("document-repo-formation-category@adac.fr");
        Formation formation = formationRepository.save(Formation.builder()
                .intitule("Formation avec catégorie")
                .dateDebut(LocalDate.of(2026, 7, 1))
                .dateFin(LocalDate.of(2026, 7, 2))
                .modalite(Modalite.VISIO)
                .status(FormationStatus.ACTIVE)
                .category(categoryRepository.findAll().get(0))
                .createdBy(uploader)
                .build());
        Document document = accountDocument(uploader, "support.pdf", DocumentCategory.LIBRARY);
        document.setOwner(null);
        document.setFormation(formation);

        assertThatThrownBy(() -> documentRepository.saveAndFlush(document))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private User saveFormateur(String email) {
        return userRepository.save(User.builder()
                .email(email)
                .passwordHash("hashed")
                .nom("Martin")
                .prenom("Jeanne")
                .role(Role.ADMIN)
                .build());
    }

    private static Document accountDocument(User owner, String fileName, DocumentCategory category) {
        return Document.builder()
                .fileName(fileName)
                .fileUrl("https://supabase.example/" + fileName)
                .storagePath("users/" + owner.getId() + "/" + fileName)
                .fileSize(1024L)
                .mimeType("application/pdf")
                .uploadedBy(owner)
                .owner(owner)
                .category(category)
                .build();
    }

    @Test
    void documentWithFormationAndOwnerViolatesCheckConstraint() {
        User uploader = userRepository.save(User.builder()
                .email("document-repo-owner-both@adac.fr")
                .passwordHash("hashed")
                .nom("Admin")
                .prenom("Super")
                .role(Role.SUPER_ADMIN)
                .build());
        Formation formation = formationRepository.save(Formation.builder()
                .intitule("Formation et compte")
                .dateDebut(LocalDate.of(2026, 6, 1))
                .dateFin(LocalDate.of(2026, 6, 2))
                .modalite(Modalite.VISIO)
                .status(FormationStatus.ACTIVE)
                .category(categoryRepository.findAll().get(0))
                .createdBy(uploader)
                .build());

        Document document = Document.builder()
                .fileName("both.pdf")
                .fileUrl("https://supabase.example/both.pdf")
                .storagePath("both.pdf")
                .fileSize(512L)
                .mimeType("application/pdf")
                .uploadedBy(uploader)
                .formation(formation)
                .owner(uploader)
                .build();

        assertThatThrownBy(() -> documentRepository.saveAndFlush(document))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FormationRepository formationRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private DocumentRepository documentRepository;

    @Autowired
    private InscriptionRepository inscriptionRepository;

    @Test
    void documentLinkedToFormationHasNoInscription() {
        User uploader = userRepository.save(User.builder()
                .email("document-repo-test@adac.fr")
                .passwordHash("hashed")
                .nom("Admin")
                .prenom("Super")
                .role(Role.SUPER_ADMIN)
                .build());

        Category category = categoryRepository.findAll().get(0);

        Formation formation = formationRepository.save(Formation.builder()
                .intitule("Formation avec document")
                .dateDebut(LocalDate.of(2026, 4, 1))
                .dateFin(LocalDate.of(2026, 4, 2))
                .modalite(Modalite.VISIO)
                .status(FormationStatus.ACTIVE)
                .category(category)
                .createdBy(uploader)
                .build());

        Document document = Document.builder()
                .fileName("programme.pdf")
                .fileUrl("https://supabase.example/programme.pdf")
                .storagePath("formations/1/programme.pdf")
                .fileSize(1024L)
                .mimeType("application/pdf")
                .uploadedBy(uploader)
                .formation(formation)
                .build();
        Document saved = documentRepository.save(document);

        Document found = documentRepository.findById(saved.getId()).orElseThrow();
        assertThat(found.getFormation().getId()).isEqualTo(formation.getId());
        assertThat(found.getInscription()).isNull();
    }

    @Test
    void documentWithNeitherFormationNorInscriptionViolatesCheckConstraint() {
        User uploader = userRepository.save(User.builder()
                .email("document-repo-test-neither@adac.fr")
                .passwordHash("hashed")
                .nom("Admin")
                .prenom("Super")
                .role(Role.SUPER_ADMIN)
                .build());

        Document document = Document.builder()
                .fileName("orphan.pdf")
                .fileUrl("https://supabase.example/orphan.pdf")
                .storagePath("orphan.pdf")
                .fileSize(512L)
                .mimeType("application/pdf")
                .uploadedBy(uploader)
                .build();

        assertThatThrownBy(() -> documentRepository.saveAndFlush(document))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void documentWithBothFormationAndInscriptionViolatesCheckConstraint() {
        User uploader = userRepository.save(User.builder()
                .email("document-repo-test-both@adac.fr")
                .passwordHash("hashed")
                .nom("Admin")
                .prenom("Super")
                .role(Role.SUPER_ADMIN)
                .build());

        Formation formation = formationRepository.save(Formation.builder()
                .intitule("Formation pour les deux FK")
                .dateDebut(LocalDate.of(2026, 5, 1))
                .dateFin(LocalDate.of(2026, 5, 2))
                .modalite(Modalite.VISIO)
                .status(FormationStatus.ACTIVE)
                .category(categoryRepository.findAll().get(0))
                .createdBy(uploader)
                .build());

        Inscription inscription = inscriptionRepository.save(Inscription.builder()
                .stagiaire(uploader)
                .formation(formation)
                .build());

        Document document = Document.builder()
                .fileName("both.pdf")
                .fileUrl("https://supabase.example/both.pdf")
                .storagePath("both.pdf")
                .fileSize(512L)
                .mimeType("application/pdf")
                .uploadedBy(uploader)
                .formation(formation)
                .inscription(inscription)
                .build();

        assertThatThrownBy(() -> documentRepository.saveAndFlush(document))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
