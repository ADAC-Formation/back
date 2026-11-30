package com.adac.portail.service;

import com.adac.portail.dto.response.DocumentResponse;
import com.adac.portail.entity.Document;
import com.adac.portail.entity.Formation;
import com.adac.portail.entity.Inscription;
import com.adac.portail.entity.User;
import com.adac.portail.entity.enums.FormationStatus;
import com.adac.portail.exception.ConflictException;
import com.adac.portail.entity.enums.DocumentCategory;
import com.adac.portail.entity.enums.EntityType;
import com.adac.portail.entity.enums.NotificationType;
import com.adac.portail.entity.enums.Role;
import com.adac.portail.exception.BadRequestException;
import com.adac.portail.exception.ResourceNotFoundException;
import com.adac.portail.exception.UnauthorizedException;
import com.adac.portail.mapper.DocumentMapper;
import com.adac.portail.repository.DocumentRepository;
import com.adac.portail.repository.FormationRepository;
import com.adac.portail.repository.InscriptionRepository;
import com.adac.portail.repository.UserRepository;
import com.adac.portail.security.AdacUserDetails;
import com.adac.portail.utils.FileValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocumentServiceImplTest {

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private FormationRepository formationRepository;

    @Mock
    private InscriptionRepository inscriptionRepository;

    @Mock
    private DocumentMapper documentMapper;

    @Mock
    private StorageService storageService;

    @Mock
    private FileValidator fileValidator;

    @Mock
    private NotificationService notificationService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ActivationService activationService;

    @InjectMocks
    private DocumentServiceImpl documentService;

    private static User user(long id, Role role) {
        return User.builder().id(id).nom("Doe").prenom("Jane").role(role).isActive(true).build();
    }

    private static AdacUserDetails principal(User user) {
        return new AdacUserDetails(user);
    }

    private static MockMultipartFile pdfFile() {
        return new MockMultipartFile("file", "programme.pdf", "application/pdf", "contenu".getBytes());
    }

    private void stubCanonicalMimeType() {
        when(fileValidator.canonicalMimeType(anyString())).thenReturn("application/pdf");
    }

    @Test
    void uploadWithBothFormationIdAndInscriptionIdReturnsBadRequest() {
        AdacUserDetails caller = principal(user(1L, Role.SUPER_ADMIN));

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), 1L, 2L, null, null, caller))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(storageService, documentRepository);
    }

    @Test
    void uploadWithNeitherFormationIdNorInscriptionIdReturnsBadRequest() {
        AdacUserDetails caller = principal(user(1L, Role.SUPER_ADMIN));

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), null, null, null, null, caller))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(storageService, documentRepository);
    }

    @Test
    void uploadOnUnknownFormationReturnsNotFound() {
        AdacUserDetails caller = principal(user(1L, Role.SUPER_ADMIN));
        when(formationRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), 404L, null, null, null, caller))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void uploadByAdminOnAnotherFormateursFormationReturnsForbidden() {
        User otherFormateur = user(2L, Role.ADMIN);
        Formation formation = Formation.builder().id(1L).formateur(otherFormateur).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        AdacUserDetails caller = principal(user(3L, Role.ADMIN));

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), 1L, null, null, null, caller))
                .isInstanceOf(UnauthorizedException.class);

        verifyNoInteractions(storageService);
    }

    @Test
    void uploadByAdminOnOwnFormationSucceeds() {
        User formateur = user(2L, Role.ADMIN);
        Formation formation = Formation.builder().id(1L).formateur(formateur).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        stubCanonicalMimeType();
        when(storageService.upload(any(MultipartFile.class), anyString(), anyString())).thenReturn("https://supabase/formations/1/x.pdf");
        when(documentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(9L).build());
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of());

        DocumentResponse response = documentService.uploadDocument(pdfFile(), 1L, null, null, null, principal(formateur));

        assertThat(response.getId()).isEqualTo(9L);
    }

    @Test
    void uploadWithFormationIdByStagiaireReturnsForbidden() {
        Formation formation = Formation.builder().id(1L).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        AdacUserDetails caller = principal(user(3L, Role.STAGIAIRE));

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), 1L, null, null, null, caller))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void uploadWithInscriptionIdByAdminReturnsForbidden() {
        Inscription inscription = Inscription.builder().id(5L).stagiaire(user(7L, Role.STAGIAIRE)).build();
        when(inscriptionRepository.findById(5L)).thenReturn(Optional.of(inscription));
        AdacUserDetails caller = principal(user(2L, Role.ADMIN));

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), null, 5L, null, null, caller))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void uploadOnSomeoneElsesInscriptionByStagiaireReturnsForbidden() {
        Inscription inscription = Inscription.builder().id(5L).stagiaire(user(7L, Role.STAGIAIRE)).build();
        when(inscriptionRepository.findById(5L)).thenReturn(Optional.of(inscription));
        AdacUserDetails caller = principal(user(8L, Role.STAGIAIRE));

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), null, 5L, null, null, caller))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void uploadOnOwnInscriptionByStagiaireSucceeds() {
        User stagiaire = user(7L, Role.STAGIAIRE);
        Formation formation = Formation.builder().id(1L).build();
        Inscription inscription = Inscription.builder().id(5L).stagiaire(stagiaire).formation(formation).build();
        when(inscriptionRepository.findById(5L)).thenReturn(Optional.of(inscription));
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        stubCanonicalMimeType();
        when(storageService.upload(any(MultipartFile.class), anyString(), anyString())).thenReturn("https://supabase/inscriptions/5/x.pdf");
        when(documentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(11L).build());

        DocumentResponse response = documentService.uploadDocument(pdfFile(), null, 5L, null, null, principal(stagiaire));

        assertThat(response.getId()).isEqualTo(11L);
    }

    @Test
    void uploadOnOwnFormationBySuperAdminCallsStorageSavesUrlAndNotifiesEnrolledStagiaires() {
        User superAdmin = user(1L, Role.SUPER_ADMIN);
        Formation formation = Formation.builder().id(1L).build();
        User stagiaire1 = user(10L, Role.STAGIAIRE);
        User stagiaire2 = user(11L, Role.STAGIAIRE);
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        stubCanonicalMimeType();
        when(storageService.upload(any(MultipartFile.class), anyString(), anyString())).thenReturn("https://supabase/formations/1/programme.pdf");
        when(documentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(1L).build());
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(stagiaire1, stagiaire2));

        documentService.uploadDocument(pdfFile(), 1L, null, null, null, principal(superAdmin));

        verify(fileValidator).validate(any());
        verify(storageService).upload(any(MultipartFile.class), anyString(), eq("application/pdf"));

        ArgumentCaptor<Document> captor = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository).save(captor.capture());
        assertThat(captor.getValue().getFileUrl()).isEqualTo("https://supabase/formations/1/programme.pdf");
        assertThat(captor.getValue().getFileName()).isEqualTo("programme.pdf");
        assertThat(captor.getValue().getMimeType()).isEqualTo("application/pdf");
        assertThat(captor.getValue().getStoragePath())
                .matches(Pattern.compile("^formations/1/[0-9a-f-]{36}-programme\\.pdf$"));

        verify(notificationService).notify(eq(10L), eq(NotificationType.DOCUMENT_UPLOADED), anyString(),
                eq(EntityType.FORMATION), eq(1L));
        verify(notificationService).notify(eq(11L), eq(NotificationType.DOCUMENT_UPLOADED), anyString(),
                eq(EntityType.FORMATION), eq(1L));
        verify(notificationService, times(2)).notify(any(), any(), any(), any(), any());
    }

    @Test
    void uploadOnInscriptionNotifiesOnlyThatStagiaire() {
        User stagiaire = user(7L, Role.STAGIAIRE);
        User otherUploader = user(99L, Role.SUPER_ADMIN);
        Formation formation = Formation.builder().id(1L).build();
        Inscription inscription = Inscription.builder().id(5L).stagiaire(stagiaire).formation(formation).build();
        when(inscriptionRepository.findById(5L)).thenReturn(Optional.of(inscription));
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        stubCanonicalMimeType();
        when(storageService.upload(any(MultipartFile.class), anyString(), anyString())).thenReturn("https://supabase/inscriptions/5/x.pdf");
        when(documentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(2L).build());

        documentService.uploadDocument(pdfFile(), null, 5L, null, null, principal(otherUploader));

        verify(notificationService).notify(eq(7L), eq(NotificationType.DOCUMENT_UPLOADED), anyString(),
                eq(EntityType.FORMATION), eq(1L));
        verify(notificationService, times(1)).notify(any(), any(), any(), any(), any());
    }

    @Test
    void uploadOnOwnInscriptionByStagiaireDoesNotSelfNotify() {
        User stagiaire = user(7L, Role.STAGIAIRE);
        Formation formation = Formation.builder().id(1L).build();
        Inscription inscription = Inscription.builder().id(5L).stagiaire(stagiaire).formation(formation).build();
        when(inscriptionRepository.findById(5L)).thenReturn(Optional.of(inscription));
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        stubCanonicalMimeType();
        when(storageService.upload(any(MultipartFile.class), anyString(), anyString())).thenReturn("https://supabase/inscriptions/5/x.pdf");
        when(documentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(2L).build());

        documentService.uploadDocument(pdfFile(), null, 5L, null, null, principal(stagiaire));

        verifyNoInteractions(notificationService);
    }

    @Test
    void uploadDeletesStorageObjectWhenPersistenceFails() {
        Formation formation = Formation.builder().id(1L).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        stubCanonicalMimeType();
        when(storageService.upload(any(MultipartFile.class), anyString(), anyString())).thenReturn("https://supabase/formations/1/x.pdf");
        when(documentRepository.save(any())).thenThrow(new RuntimeException("DB down"));

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), 1L, null, null, null, principal(user(1L, Role.SUPER_ADMIN))))
                .isInstanceOf(RuntimeException.class);

        ArgumentCaptor<String> pathCaptor = ArgumentCaptor.forClass(String.class);
        verify(storageService).delete(pathCaptor.capture());
        assertThat(pathCaptor.getValue()).matches(Pattern.compile("^formations/1/[0-9a-f-]{36}-programme\\.pdf$"));
    }

    // Supabase refuse une clé d'objet qui contient un accent (« InvalidKey ») : la clé n'utilise que des
    // caractères sûrs, le nom affiché garde celui d'origine.
    @Test
    void uploadOnInscriptionStoresUnderASafeKeyAndKeepsTheOriginalName() {
        User stagiaire = user(7L, Role.STAGIAIRE);
        Formation formation = Formation.builder().id(1L).build();
        Inscription inscription = Inscription.builder().id(5L).stagiaire(stagiaire).formation(formation).build();
        when(inscriptionRepository.findById(5L)).thenReturn(Optional.of(inscription));
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        stubCanonicalMimeType();
        when(storageService.upload(any(MultipartFile.class), anyString(), anyString())).thenReturn("https://supabase/inscriptions/5/x.docx");
        when(documentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(11L).build());

        documentService.uploadDocument(accentedFile(), null, 5L, null, null, principal(stagiaire));

        ArgumentCaptor<String> pathCaptor = ArgumentCaptor.forClass(String.class);
        verify(storageService).upload(any(MultipartFile.class), pathCaptor.capture(), anyString());
        assertThat(pathCaptor.getValue())
                .matches(Pattern.compile("^inscriptions/5/[0-9a-f-]{36}-CV_a_jour_-_perfil_profesional\\.docx$"));
        ArgumentCaptor<Document> captor = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository).save(captor.capture());
        assertThat(captor.getValue().getFileName()).isEqualTo(ACCENTED_NAME);
        assertThat(captor.getValue().getStoragePath()).isEqualTo(pathCaptor.getValue());
    }

    @Test
    void uploadOnFormationStoresUnderASafeKeyAndKeepsTheOriginalName() {
        Formation formation = Formation.builder().id(1L).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        stubCanonicalMimeType();
        when(storageService.upload(any(MultipartFile.class), anyString(), anyString())).thenReturn("https://supabase/formations/1/x.docx");
        when(documentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(12L).build());
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of());

        documentService.uploadDocument(accentedFile(), 1L, null, null, null, principal(user(1L, Role.SUPER_ADMIN)));

        ArgumentCaptor<String> pathCaptor = ArgumentCaptor.forClass(String.class);
        verify(storageService).upload(any(MultipartFile.class), pathCaptor.capture(), anyString());
        assertThat(pathCaptor.getValue())
                .matches(Pattern.compile("^formations/1/[0-9a-f-]{36}-CV_a_jour_-_perfil_profesional\\.docx$"));
        ArgumentCaptor<Document> captor = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository).save(captor.capture());
        assertThat(captor.getValue().getFileName()).isEqualTo(ACCENTED_NAME);
    }

    private static final String ACCENTED_NAME = "CV à jour - perfil profesional.docx";

    private static MockMultipartFile accentedFile() {
        return new MockMultipartFile("file", ACCENTED_NAME,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "contenu".getBytes());
    }

    @Test
    void uploadSucceedsEvenWhenNotificationFails() {
        Formation formation = Formation.builder().id(1L).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        stubCanonicalMimeType();
        when(storageService.upload(any(MultipartFile.class), anyString(), anyString())).thenReturn("https://supabase/formations/1/x.pdf");
        when(documentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(1L).build());
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(user(10L, Role.STAGIAIRE)));
        doThrow(new ResourceNotFoundException("Utilisateur introuvable"))
                .when(notificationService).notify(any(), any(), any(), any(), any());

        DocumentResponse response = documentService.uploadDocument(pdfFile(), 1L, null, null, null, principal(user(1L, Role.SUPER_ADMIN)));

        assertThat(response.getId()).isEqualTo(1L);
        verify(storageService, never()).delete(anyString());
    }

    @Test
    void getDocumentsWithBothParamsReturnsBadRequest() {
        AdacUserDetails caller = principal(user(1L, Role.SUPER_ADMIN));

        assertThatThrownBy(() -> documentService.getDocuments(1L, 2L, null, null, caller)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void getDocumentsWithNeitherParamReturnsBadRequest() {
        AdacUserDetails caller = principal(user(1L, Role.SUPER_ADMIN));

        assertThatThrownBy(() -> documentService.getDocuments(null, null, null, null, caller)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void getDocumentsByFormationIdForStagiaireNotEnrolledReturnsForbidden() {
        Formation formation = Formation.builder().id(1L).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        User stagiaire = user(7L, Role.STAGIAIRE);
        when(inscriptionRepository.existsByStagiaireAndFormation(stagiaire, formation)).thenReturn(false);

        assertThatThrownBy(() -> documentService.getDocuments(1L, null, null, null, principal(stagiaire)))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void getDocumentsByFormationIdForEnrolledStagiaireReturnsList() {
        Formation formation = Formation.builder().id(1L).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        User stagiaire = user(7L, Role.STAGIAIRE);
        when(inscriptionRepository.existsByStagiaireAndFormation(stagiaire, formation)).thenReturn(true);
        when(documentRepository.findAllByFormation(formation)).thenReturn(List.of(new Document()));
        when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(1L).build());

        List<DocumentResponse> result = documentService.getDocuments(1L, null, null, null, principal(stagiaire));

        assertThat(result).hasSize(1);
    }

    @Test
    void getDocumentsByFormationIdForAdminNotOwnReturnsNotFound() {
        Formation formation = Formation.builder().id(1L).formateur(user(2L, Role.ADMIN)).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        AdacUserDetails caller = principal(user(3L, Role.ADMIN));

        assertThatThrownBy(() -> documentService.getDocuments(1L, null, null, null, caller)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getDocumentsByInscriptionIdForOwningStagiaireReturnsList() {
        User stagiaire = user(7L, Role.STAGIAIRE);
        Inscription inscription = Inscription.builder().id(5L).stagiaire(stagiaire).build();
        when(inscriptionRepository.findById(5L)).thenReturn(Optional.of(inscription));
        when(documentRepository.findAllByInscription(inscription)).thenReturn(List.of(new Document()));
        when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(1L).build());

        List<DocumentResponse> result = documentService.getDocuments(null, 5L, null, null, principal(stagiaire));

        assertThat(result).hasSize(1);
    }

    @Test
    void getDocumentsByInscriptionIdForAnotherStagiaireReturnsForbidden() {
        Inscription inscription = Inscription.builder().id(5L).stagiaire(user(7L, Role.STAGIAIRE)).build();
        when(inscriptionRepository.findById(5L)).thenReturn(Optional.of(inscription));
        AdacUserDetails caller = principal(user(8L, Role.STAGIAIRE));

        assertThatThrownBy(() -> documentService.getDocuments(null, 5L, null, null, caller)).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void getDocumentsByInscriptionIdForOwningFormateurReturnsList() {
        User formateur = user(2L, Role.ADMIN);
        Formation formation = Formation.builder().id(1L).formateur(formateur).build();
        Inscription inscription = Inscription.builder().id(5L).stagiaire(user(7L, Role.STAGIAIRE)).formation(formation).build();
        when(inscriptionRepository.findById(5L)).thenReturn(Optional.of(inscription));
        when(documentRepository.findAllByInscription(inscription)).thenReturn(List.of(new Document()));
        when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(1L).build());

        List<DocumentResponse> result = documentService.getDocuments(null, 5L, null, null, principal(formateur));

        assertThat(result).hasSize(1);
    }

    @Test
    void getDocumentsByInscriptionIdForNonOwningFormateurReturnsNotFound() {
        Formation formation = Formation.builder().id(1L).formateur(user(2L, Role.ADMIN)).build();
        Inscription inscription = Inscription.builder().id(5L).stagiaire(user(7L, Role.STAGIAIRE)).formation(formation).build();
        when(inscriptionRepository.findById(5L)).thenReturn(Optional.of(inscription));
        AdacUserDetails caller = principal(user(3L, Role.ADMIN));

        assertThatThrownBy(() -> documentService.getDocuments(null, 5L, null, null, caller)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void downloadUnknownDocumentReturnsNotFound() {
        when(documentRepository.findById(404L)).thenReturn(Optional.empty());
        AdacUserDetails caller = principal(user(1L, Role.SUPER_ADMIN));

        assertThatThrownBy(() -> documentService.downloadDocument(404L, caller)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void downloadFormationDocumentByNotEnrolledStagiaireReturnsForbidden() {
        Formation formation = Formation.builder().id(1L).build();
        Document document = Document.builder().id(9L).formation(formation).storagePath("formations/1/x.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(document));
        User stagiaire = user(7L, Role.STAGIAIRE);
        when(inscriptionRepository.existsByStagiaireAndFormation(stagiaire, formation)).thenReturn(false);

        assertThatThrownBy(() -> documentService.downloadDocument(9L, principal(stagiaire)))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void downloadFormationDocumentByEnrolledStagiaireReturnsBytes() {
        Formation formation = Formation.builder().id(1L).build();
        Document document = Document.builder().id(9L).formation(formation).storagePath("formations/1/x.pdf")
                .fileName("x.pdf").mimeType("application/pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(document));
        User stagiaire = user(7L, Role.STAGIAIRE);
        when(inscriptionRepository.existsByStagiaireAndFormation(stagiaire, formation)).thenReturn(true);
        when(storageService.download("formations/1/x.pdf")).thenReturn("bytes".getBytes());

        DownloadedDocument result = documentService.downloadDocument(9L, principal(stagiaire));

        assertThat(result.content()).isEqualTo("bytes".getBytes());
        assertThat(result.fileName()).isEqualTo("x.pdf");
        assertThat(result.mimeType()).isEqualTo("application/pdf");
    }

    @Test
    void downloadInscriptionDocumentByOwningStagiaireReturnsBytes() {
        User stagiaire = user(7L, Role.STAGIAIRE);
        Inscription inscription = Inscription.builder().id(5L).stagiaire(stagiaire).build();
        Document document = Document.builder().id(9L).inscription(inscription).storagePath("inscriptions/5/x.pdf")
                .fileName("x.pdf").mimeType("application/pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(document));
        when(storageService.download("inscriptions/5/x.pdf")).thenReturn("bytes".getBytes());

        DownloadedDocument result = documentService.downloadDocument(9L, principal(stagiaire));

        assertThat(result.content()).isEqualTo("bytes".getBytes());
    }

    @Test
    void downloadInscriptionDocumentByAnotherStagiaireReturnsForbidden() {
        Inscription inscription = Inscription.builder().id(5L).stagiaire(user(7L, Role.STAGIAIRE)).build();
        Document document = Document.builder().id(9L).inscription(inscription).storagePath("inscriptions/5/x.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(document));

        assertThatThrownBy(() -> documentService.downloadDocument(9L, principal(user(8L, Role.STAGIAIRE))))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void deleteUnknownDocumentReturnsNotFound() {
        when(documentRepository.findById(404L)).thenReturn(Optional.empty());
        AdacUserDetails caller = principal(user(1L, Role.SUPER_ADMIN));

        assertThatThrownBy(() -> documentService.deleteDocument(404L, caller)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deleteSomeoneElsesUploadByStagiaireReturnsForbidden() {
        Document document = Document.builder().id(9L).uploadedBy(user(2L, Role.ADMIN)).build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(document));
        AdacUserDetails caller = principal(user(7L, Role.STAGIAIRE));

        assertThatThrownBy(() -> documentService.deleteDocument(9L, caller)).isInstanceOf(UnauthorizedException.class);
        verify(documentRepository, never()).delete(any());
        verifyNoInteractions(storageService);
    }

    @Test
    void deleteOwnUploadByStagiaireSucceeds() {
        User stagiaire = user(7L, Role.STAGIAIRE);
        Document document = Document.builder().id(9L).uploadedBy(stagiaire).storagePath("inscriptions/5/x.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(document));

        documentService.deleteDocument(9L, principal(stagiaire));

        verify(documentRepository).delete(document);
        verify(storageService).delete("inscriptions/5/x.pdf");
    }

    @Test
    void deleteSomeoneElsesUploadByAdminReturnsForbidden() {
        Document document = Document.builder().id(9L).uploadedBy(user(2L, Role.ADMIN)).build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(document));
        AdacUserDetails caller = principal(user(3L, Role.ADMIN));

        assertThatThrownBy(() -> documentService.deleteDocument(9L, caller)).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void deleteOwnUploadByAdminSucceeds() {
        User admin = user(2L, Role.ADMIN);
        Document document = Document.builder().id(9L).uploadedBy(admin).storagePath("formations/1/x.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(document));

        documentService.deleteDocument(9L, principal(admin));

        verify(documentRepository).delete(document);
        verify(storageService).delete("formations/1/x.pdf");
    }

    @Test
    void deleteAnyDocumentBySuperAdminSucceeds() {
        Document document = Document.builder().id(9L).uploadedBy(user(2L, Role.ADMIN)).storagePath("formations/1/x.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(document));

        documentService.deleteDocument(9L, principal(user(1L, Role.SUPER_ADMIN)));

        verify(documentRepository).delete(document);
        verify(storageService).delete("formations/1/x.pdf");
    }

    @Test
    void deleteSucceedsEvenWhenStorageDeleteFails() {
        Document document = Document.builder().id(9L).uploadedBy(user(1L, Role.SUPER_ADMIN)).storagePath("formations/1/x.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(document));
        doThrow(new RuntimeException("Supabase down")).when(storageService).delete("formations/1/x.pdf");

        documentService.deleteDocument(9L, principal(user(1L, Role.SUPER_ADMIN)));

        verify(documentRepository).delete(document);
    }

    private static Formation archivedFormation(User formateur) {
        return Formation.builder().id(1L).status(FormationStatus.ARCHIVED).formateur(formateur).build();
    }

    @Test
    void uploadOnArchivedFormationReturnsConflict() {
        User superAdmin = user(1L, Role.SUPER_ADMIN);
        when(formationRepository.findById(1L)).thenReturn(Optional.of(archivedFormation(superAdmin)));

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), 1L, null, null, null, principal(superAdmin)))
                .isInstanceOf(ConflictException.class);

        verifyNoInteractions(storageService);
    }

    @Test
    void uploadOnInscriptionOfArchivedFormationReturnsConflict() {
        User stagiaire = user(7L, Role.STAGIAIRE);
        Formation archived = archivedFormation(user(2L, Role.ADMIN));
        Inscription inscription = Inscription.builder().id(5L).stagiaire(stagiaire)
                .formation(Formation.builder().id(1L).build()).build();
        when(inscriptionRepository.findById(5L)).thenReturn(Optional.of(inscription));
        when(formationRepository.findById(1L)).thenReturn(Optional.of(archived));

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), null, 5L, null, null, principal(stagiaire)))
                .isInstanceOf(ConflictException.class);

        verifyNoInteractions(storageService);
    }

    @Test
    void deleteDocumentOfArchivedFormationReturnsConflict() {
        User superAdmin = user(1L, Role.SUPER_ADMIN);
        Document document = Document.builder().id(9L).uploadedBy(superAdmin)
                .formation(archivedFormation(superAdmin)).storagePath("formations/1/x.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(document));

        assertThatThrownBy(() -> documentService.deleteDocument(9L, principal(superAdmin)))
                .isInstanceOf(ConflictException.class);

        verify(documentRepository, never()).delete(any());
        verifyNoInteractions(storageService);
    }

    @Test
    void deleteDocumentOnInscriptionOfArchivedFormationReturnsConflict() {
        User stagiaire = user(7L, Role.STAGIAIRE);
        Inscription inscription = Inscription.builder().id(5L).stagiaire(stagiaire)
                .formation(archivedFormation(user(2L, Role.ADMIN))).build();
        Document document = Document.builder().id(9L).uploadedBy(stagiaire).inscription(inscription)
                .storagePath("inscriptions/5/x.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(document));

        assertThatThrownBy(() -> documentService.deleteDocument(9L, principal(stagiaire)))
                .isInstanceOf(ConflictException.class);

        verify(documentRepository, never()).delete(any());
    }

    // ── NOTES-07 : « Parcours et qualifications » d'un formateur (cible userId, design D-2 à D-4) ──

    private static User formateur(long id) {
        return User.builder().id(id).nom("Martin").prenom("Jeanne").role(Role.ADMIN).isActive(true).build();
    }

    private void stubSuccessfulAccountUpload() {
        stubCanonicalMimeType();
        when(storageService.upload(any(MultipartFile.class), anyString(), anyString())).thenReturn("https://supabase/users/12/x.pdf");
        when(documentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(9L).userId(12L).build());
    }

    @Test
    void uploadWithUserIdAndFormationIdReturnsBadRequest() {
        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), 1L, null, 12L, null, principal(user(1L, Role.SUPER_ADMIN))))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(storageService, documentRepository);
    }

    @Test
    void uploadOnOwnAccountByFormateurStoresItAndNotifiesActiveChargees() {
        User jeanne = formateur(12L);
        User activeChargee = user(1L, Role.SUPER_ADMIN);
        User suspendedChargee = User.builder().id(3L).role(Role.SUPER_ADMIN).isActive(false).build();
        when(userRepository.findById(12L)).thenReturn(Optional.of(jeanne));
        when(userRepository.findAllByRole(Role.SUPER_ADMIN)).thenReturn(List.of(activeChargee, suspendedChargee));
        stubSuccessfulAccountUpload();

        DocumentResponse response = documentService.uploadDocument(pdfFile(), null, null, 12L, null, principal(jeanne));

        assertThat(response.getUserId()).isEqualTo(12L);
        ArgumentCaptor<String> path = ArgumentCaptor.forClass(String.class);
        verify(storageService).upload(any(MultipartFile.class), path.capture(), anyString());
        assertThat(path.getValue()).startsWith("users/12/").endsWith("-programme.pdf");
        ArgumentCaptor<Document> saved = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository).save(saved.capture());
        assertThat(saved.getValue().getOwner()).isSameAs(jeanne);
        assertThat(saved.getValue().getFormation()).isNull();
        assertThat(saved.getValue().getInscription()).isNull();
        verify(notificationService).notify(1L, NotificationType.QUALIFICATION_UPLOADED,
                "Jeanne Martin a ajouté un fichier à son parcours et ses qualifications", EntityType.USER, 12L);
        verify(notificationService, never()).notify(eq(3L), any(), any(), any(), any());
    }

    @Test
    void uploadOnFormateurAccountByChargeeDoesNotNotify() {
        when(userRepository.findById(12L)).thenReturn(Optional.of(formateur(12L)));
        stubSuccessfulAccountUpload();

        documentService.uploadDocument(pdfFile(), null, null, 12L, null, principal(user(1L, Role.SUPER_ADMIN)));

        verify(storageService).upload(any(MultipartFile.class), anyString(), anyString());
        verifyNoInteractions(notificationService);
    }

    @Test
    void uploadOnAnotherFormateursAccountByFormateurReturnsForbidden() {
        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), null, null, 13L, null, principal(formateur(12L))))
                .isInstanceOf(UnauthorizedException.class);

        verifyNoInteractions(storageService, documentRepository);
    }

    @Test
    void uploadOnAccountByStagiaireReturnsForbidden() {
        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), null, null, 12L, null, principal(user(5L, Role.STAGIAIRE))))
                .isInstanceOf(UnauthorizedException.class);

        verifyNoInteractions(storageService, documentRepository);
    }

    @Test
    void uploadOnUnknownAccountReturnsNotFound() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), null, null, 99L, null, principal(user(1L, Role.SUPER_ADMIN))))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(storageService);
    }

    @Test
    void uploadOnStagiaireAccountReturnsBadRequest() {
        when(userRepository.findById(5L)).thenReturn(Optional.of(user(5L, Role.STAGIAIRE)));

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), null, null, 5L, null, principal(user(1L, Role.SUPER_ADMIN))))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(storageService);
    }

    @Test
    void uploadOnSuspendedFormateurReturnsConflict() {
        User suspended = User.builder().id(12L).role(Role.ADMIN).isActive(false).build();
        when(userRepository.findById(12L)).thenReturn(Optional.of(suspended));
        when(activationService.hasEverActivated(suspended)).thenReturn(true);

        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), null, null, 12L, null, principal(user(1L, Role.SUPER_ADMIN))))
                .isInstanceOf(ConflictException.class);

        verifyNoInteractions(storageService, documentRepository);
    }

    @Test
    void uploadOnNeverActivatedFormateurSucceeds() {
        User pending = User.builder().id(12L).role(Role.ADMIN).isActive(false).build();
        when(userRepository.findById(12L)).thenReturn(Optional.of(pending));
        when(activationService.hasEverActivated(pending)).thenReturn(false);
        stubSuccessfulAccountUpload();

        documentService.uploadDocument(pdfFile(), null, null, 12L, null, principal(user(1L, Role.SUPER_ADMIN)));

        verify(documentRepository).save(any());
    }

    @Test
    void getDocumentsWithUserIdAndInscriptionIdReturnsBadRequest() {
        assertThatThrownBy(() -> documentService.getDocuments(null, 4L, 12L, null, principal(user(1L, Role.SUPER_ADMIN))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void getDocumentsByUserIdForChargeeReturnsList() {
        User jeanne = formateur(12L);
        Document cv = Document.builder().id(9L).owner(jeanne).build();
        when(userRepository.findById(12L)).thenReturn(Optional.of(jeanne));
        when(documentRepository.findAllByOwnerAndCategory(jeanne, DocumentCategory.QUALIFICATION)).thenReturn(List.of(cv));
        when(documentMapper.toResponse(cv)).thenReturn(DocumentResponse.builder().id(9L).build());

        assertThat(documentService.getDocuments(null, null, 12L, null, principal(user(1L, Role.SUPER_ADMIN)))).hasSize(1);
    }

    @Test
    void getDocumentsByUserIdForThatFormateurReturnsList() {
        User jeanne = formateur(12L);
        when(userRepository.findById(12L)).thenReturn(Optional.of(jeanne));
        when(documentRepository.findAllByOwnerAndCategory(jeanne, DocumentCategory.QUALIFICATION)).thenReturn(List.of());

        assertThat(documentService.getDocuments(null, null, 12L, null, principal(jeanne))).isEmpty();
    }

    @Test
    void getDocumentsByUserIdForAnotherFormateurReturnsForbidden() {
        assertThatThrownBy(() -> documentService.getDocuments(null, null, 13L, null, principal(formateur(12L))))
                .isInstanceOf(UnauthorizedException.class);

        verify(documentRepository, never()).findAllByOwnerAndCategory(any(), any());
    }

    @Test
    void getDocumentsByUserIdForStagiaireReturnsForbidden() {
        assertThatThrownBy(() -> documentService.getDocuments(null, null, 12L, null, principal(user(5L, Role.STAGIAIRE))))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void getDocumentsByUserIdOfStagiaireAccountReturnsBadRequest() {
        when(userRepository.findById(5L)).thenReturn(Optional.of(user(5L, Role.STAGIAIRE)));

        assertThatThrownBy(() -> documentService.getDocuments(null, null, 5L, null, principal(user(1L, Role.SUPER_ADMIN))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void downloadAccountDocumentByThatFormateurReturnsBytes() {
        User jeanne = formateur(12L);
        Document cv = Document.builder().id(9L).owner(jeanne).fileName("cv.pdf").mimeType("application/pdf")
                .storagePath("users/12/cv.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(cv));
        when(storageService.download("users/12/cv.pdf")).thenReturn("pdf".getBytes());

        assertThat(documentService.downloadDocument(9L, principal(jeanne)).fileName()).isEqualTo("cv.pdf");
    }

    @Test
    void downloadAccountDocumentByAnotherFormateurReturnsForbidden() {
        Document cv = Document.builder().id(9L).owner(formateur(12L)).storagePath("users/12/cv.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(cv));

        assertThatThrownBy(() -> documentService.downloadDocument(9L, principal(formateur(13L))))
                .isInstanceOf(UnauthorizedException.class);

        verifyNoInteractions(storageService);
    }

    @Test
    void downloadAccountDocumentByStagiaireReturnsForbidden() {
        Document cv = Document.builder().id(9L).owner(formateur(12L)).storagePath("users/12/cv.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(cv));

        assertThatThrownBy(() -> documentService.downloadDocument(9L, principal(user(5L, Role.STAGIAIRE))))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void formateurDeletesAFileOfHisAccountUploadedByTheChargee() {
        User jeanne = formateur(12L);
        Document cv = Document.builder().id(9L).owner(jeanne).uploadedBy(user(1L, Role.SUPER_ADMIN))
                .storagePath("users/12/cv.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(cv));

        documentService.deleteDocument(9L, principal(jeanne));

        verify(documentRepository).delete(cv);
        verify(storageService).delete("users/12/cv.pdf");
    }

    @Test
    void anotherFormateurCannotDeleteAnAccountFile() {
        User jeanne = formateur(12L);
        Document cv = Document.builder().id(9L).owner(jeanne).uploadedBy(jeanne).storagePath("users/12/cv.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(cv));

        assertThatThrownBy(() -> documentService.deleteDocument(9L, principal(formateur(13L))))
                .isInstanceOf(UnauthorizedException.class);

        verify(documentRepository, never()).delete(any());
    }

    @Test
    void chargeeDeletesAFileOfASuspendedFormateur() {
        User suspended = User.builder().id(12L).role(Role.ADMIN).isActive(false).build();
        Document cv = Document.builder().id(9L).owner(suspended).uploadedBy(suspended).storagePath("users/12/cv.pdf").build();
        when(documentRepository.findById(9L)).thenReturn(Optional.of(cv));

        documentService.deleteDocument(9L, principal(user(1L, Role.SUPER_ADMIN)));

        verify(documentRepository).delete(cv);
    }

    // ── NOTES-08 : catégorie des fichiers d'un compte (qualifications, supports à envoyer ; front K4) ──

    @Test
    void accountUploadWithoutCategoryIsAQualification() {
        User jeanne = formateur(12L);
        when(userRepository.findById(12L)).thenReturn(Optional.of(jeanne));
        stubSuccessfulAccountUpload();

        documentService.uploadDocument(pdfFile(), null, null, 12L, null, principal(user(1L, Role.SUPER_ADMIN)));

        ArgumentCaptor<Document> saved = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository).save(saved.capture());
        assertThat(saved.getValue().getCategory()).isEqualTo(DocumentCategory.QUALIFICATION);
    }

    @Test
    void libraryUploadOnOwnAccountIsStoredWithoutNotification() {
        User jeanne = formateur(12L);
        when(userRepository.findById(12L)).thenReturn(Optional.of(jeanne));
        stubSuccessfulAccountUpload();

        documentService.uploadDocument(pdfFile(), null, null, 12L, DocumentCategory.LIBRARY, principal(jeanne));

        ArgumentCaptor<Document> saved = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository).save(saved.capture());
        assertThat(saved.getValue().getCategory()).isEqualTo(DocumentCategory.LIBRARY);
        assertThat(saved.getValue().getOwner()).isSameAs(jeanne);
        verifyNoInteractions(notificationService);
    }

    @Test
    void uploadWithCategoryOnAFormationReturnsBadRequest() {
        assertThatThrownBy(() -> documentService.uploadDocument(pdfFile(), 1L, null, null, DocumentCategory.LIBRARY,
                principal(user(1L, Role.SUPER_ADMIN))))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(storageService, documentRepository);
    }

    @Test
    void getDocumentsByUserIdAndLibraryCategoryListsOnlySupports() {
        User jeanne = formateur(12L);
        Document support = Document.builder().id(10L).owner(jeanne).category(DocumentCategory.LIBRARY).build();
        when(userRepository.findById(12L)).thenReturn(Optional.of(jeanne));
        when(documentRepository.findAllByOwnerAndCategory(jeanne, DocumentCategory.LIBRARY)).thenReturn(List.of(support));
        when(documentMapper.toResponse(support)).thenReturn(DocumentResponse.builder().id(10L).build());

        assertThat(documentService.getDocuments(null, null, 12L, DocumentCategory.LIBRARY, principal(jeanne)))
                .extracting(DocumentResponse::getId)
                .containsExactly(10L);
    }

    @Test
    void getDocumentsWithCategoryOnAFormationReturnsBadRequest() {
        assertThatThrownBy(() -> documentService.getDocuments(1L, null, null, DocumentCategory.LIBRARY,
                principal(user(1L, Role.SUPER_ADMIN))))
                .isInstanceOf(BadRequestException.class);
    }

    // ── NOTES-08 : envoi d'un support dans une formation, en copie indépendante (front K5 à K7, design D-2) ──

    private static Document support(User owner) {
        return Document.builder().id(40L).owner(owner).uploadedBy(owner).category(DocumentCategory.LIBRARY)
                .fileName("support.pdf").fileSize(2048L).mimeType("application/pdf")
                .storagePath("users/12/abc-support.pdf").build();
    }

    private void stubSuccessfulCopy(Document source, Formation formation) {
        when(documentRepository.findById(source.getId())).thenReturn(Optional.of(source));
        when(formationRepository.findById(formation.getId())).thenReturn(Optional.of(formation));
        when(storageService.download(source.getStoragePath())).thenReturn("pdf".getBytes());
        when(storageService.upload(any(byte[].class), anyString(), anyString())).thenReturn("https://supabase/formations/7/x.pdf");
        when(documentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(documentMapper.toResponse(any())).thenReturn(DocumentResponse.builder().id(41L).formationId(7L).build());
    }

    @Test
    void formateurCopiesHisSupportIntoHisFormationAndStagiairesAreNotified() {
        User jeanne = formateur(12L);
        Formation formation = Formation.builder().id(7L).formateur(jeanne).status(FormationStatus.ACTIVE).build();
        User stagiaire = user(30L, Role.STAGIAIRE);
        stubSuccessfulCopy(support(jeanne), formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of(stagiaire));

        DocumentResponse response = documentService.copyToFormation(40L, 7L, principal(jeanne));

        assertThat(response.getId()).isEqualTo(41L);
        ArgumentCaptor<String> path = ArgumentCaptor.forClass(String.class);
        verify(storageService).upload(eq("pdf".getBytes()), path.capture(), eq("application/pdf"));
        assertThat(path.getValue()).startsWith("formations/7/").endsWith("-support.pdf");
        ArgumentCaptor<Document> saved = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository).save(saved.capture());
        Document copy = saved.getValue();
        assertThat(copy.getId()).isNull();
        assertThat(copy.getFormation()).isSameAs(formation);
        assertThat(copy.getOwner()).isNull();
        assertThat(copy.getCategory()).isNull();
        assertThat(copy.getUploadedBy()).isSameAs(jeanne);
        assertThat(copy.getFileName()).isEqualTo("support.pdf");
        assertThat(copy.getFileSize()).isEqualTo(2048L);
        assertThat(copy.getStoragePath()).isEqualTo(path.getValue());
        verify(notificationService).notify(30L, NotificationType.DOCUMENT_UPLOADED,
                "Nouveau document déposé : support.pdf", EntityType.FORMATION, 7L);
    }

    @Test
    void chargeeCopiesAFormateursSupportIntoAnyFormation() {
        User chargee = user(1L, Role.SUPER_ADMIN);
        Formation formation = Formation.builder().id(7L).formateur(formateur(13L)).status(FormationStatus.ACTIVE).build();
        stubSuccessfulCopy(support(formateur(12L)), formation);
        when(inscriptionRepository.findStagiairesByFormation(formation)).thenReturn(List.of());

        documentService.copyToFormation(40L, 7L, principal(chargee));

        ArgumentCaptor<Document> saved = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository).save(saved.capture());
        assertThat(saved.getValue().getUploadedBy()).isSameAs(chargee);
    }

    @Test
    void copyOfAQualificationReturnsBadRequest() {
        User jeanne = formateur(12L);
        Document cv = support(jeanne);
        cv.setCategory(DocumentCategory.QUALIFICATION);
        when(documentRepository.findById(40L)).thenReturn(Optional.of(cv));

        assertThatThrownBy(() -> documentService.copyToFormation(40L, 7L, principal(jeanne)))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(storageService);
    }

    @Test
    void copyOfAFormationDocumentReturnsBadRequest() {
        User jeanne = formateur(12L);
        Document programme = Document.builder().id(40L).uploadedBy(jeanne)
                .formation(Formation.builder().id(3L).formateur(jeanne).build()).storagePath("formations/3/x.pdf").build();
        when(documentRepository.findById(40L)).thenReturn(Optional.of(programme));

        assertThatThrownBy(() -> documentService.copyToFormation(40L, 7L, principal(jeanne)))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(storageService);
    }

    @Test
    void copyOfAnotherFormateursSupportReturnsForbidden() {
        when(documentRepository.findById(40L)).thenReturn(Optional.of(support(formateur(12L))));

        assertThatThrownBy(() -> documentService.copyToFormation(40L, 7L, principal(formateur(13L))))
                .isInstanceOf(UnauthorizedException.class);

        verifyNoInteractions(storageService);
    }

    @Test
    void copyOfAnotherFormateursQualificationReturnsForbiddenNotBadRequest() {
        Document cv = support(formateur(12L));
        cv.setCategory(DocumentCategory.QUALIFICATION);
        when(documentRepository.findById(40L)).thenReturn(Optional.of(cv));

        assertThatThrownBy(() -> documentService.copyToFormation(40L, 7L, principal(formateur(13L))))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void copyIntoAnotherFormateursFormationReturnsForbidden() {
        User jeanne = formateur(12L);
        when(documentRepository.findById(40L)).thenReturn(Optional.of(support(jeanne)));
        when(formationRepository.findById(7L)).thenReturn(Optional.of(
                Formation.builder().id(7L).formateur(formateur(13L)).status(FormationStatus.ACTIVE).build()));

        assertThatThrownBy(() -> documentService.copyToFormation(40L, 7L, principal(jeanne)))
                .isInstanceOf(UnauthorizedException.class);

        verifyNoInteractions(storageService);
        verify(documentRepository, never()).save(any());
    }

    @Test
    void copyIntoAnArchivedFormationReturnsConflict() {
        User jeanne = formateur(12L);
        when(documentRepository.findById(40L)).thenReturn(Optional.of(support(jeanne)));
        when(formationRepository.findById(7L)).thenReturn(Optional.of(archivedFormation(jeanne)));

        assertThatThrownBy(() -> documentService.copyToFormation(40L, 7L, principal(jeanne)))
                .isInstanceOf(ConflictException.class);

        verifyNoInteractions(storageService);
    }

    @Test
    void copyOfAnUnknownDocumentReturnsNotFound() {
        when(documentRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> documentService.copyToFormation(404L, 7L, principal(formateur(12L))))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void copyIntoAnUnknownFormationReturnsNotFound() {
        User jeanne = formateur(12L);
        when(documentRepository.findById(40L)).thenReturn(Optional.of(support(jeanne)));
        when(formationRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> documentService.copyToFormation(40L, 404L, principal(jeanne)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void copyDeletesTheStoredFileWhenTheDocumentCannotBeSaved() {
        User jeanne = formateur(12L);
        Formation formation = Formation.builder().id(7L).formateur(jeanne).status(FormationStatus.ACTIVE).build();
        stubSuccessfulCopy(support(jeanne), formation);
        when(documentRepository.save(any())).thenThrow(new IllegalStateException("db down"));

        assertThatThrownBy(() -> documentService.copyToFormation(40L, 7L, principal(jeanne)))
                .isInstanceOf(IllegalStateException.class);

        ArgumentCaptor<String> path = ArgumentCaptor.forClass(String.class);
        verify(storageService).upload(any(byte[].class), path.capture(), anyString());
        verify(storageService).delete(path.getValue());
    }

    @Test
    void deletingTheSupportLeavesItsCopyUntouched() {
        User jeanne = formateur(12L);
        Document source = support(jeanne);
        when(documentRepository.findById(40L)).thenReturn(Optional.of(source));

        documentService.deleteDocument(40L, principal(jeanne));

        verify(documentRepository).delete(source);
        verify(storageService).delete("users/12/abc-support.pdf");
        verify(storageService, never()).delete(org.mockito.ArgumentMatchers.startsWith("formations/"));
    }
}
