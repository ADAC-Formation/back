package com.adac.portail.service;

import com.adac.portail.dto.request.InscriptionRequest;
import com.adac.portail.dto.response.InscriptionResponse;
import com.adac.portail.entity.Document;
import com.adac.portail.entity.Formation;
import com.adac.portail.entity.Inscription;
import com.adac.portail.entity.User;
import com.adac.portail.entity.enums.FormationStatus;
import com.adac.portail.entity.enums.Role;
import com.adac.portail.exception.ConflictException;
import com.adac.portail.exception.DuplicateInscriptionException;
import com.adac.portail.exception.FormationArchivedException;
import com.adac.portail.exception.ResourceNotFoundException;
import com.adac.portail.mapper.InscriptionMapper;
import com.adac.portail.repository.DocumentRepository;
import com.adac.portail.repository.FormationRepository;
import com.adac.portail.repository.InscriptionRepository;
import com.adac.portail.repository.UserRepository;
import com.adac.portail.security.AdacUserDetails;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InscriptionServiceImplTest {

    @Mock
    private InscriptionRepository inscriptionRepository;

    @Mock
    private FormationRepository formationRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private InscriptionMapper inscriptionMapper;

    @Mock
    private FormationService formationService;

    @Mock
    private ActivationService activationService;

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private StorageService storageService;

    @Mock
    private EnrolmentNotifier enrolmentNotifier;

    @InjectMocks
    private InscriptionServiceImpl inscriptionService;

    private static User user(long id, Role role) {
        return user(id, role, true);
    }

    private static User user(long id, Role role, boolean active) {
        return User.builder().id(id).role(role).isActive(active)
                .nom("Nom").prenom("Prenom").email(role.name() + id + "@adac.fr").build();
    }

    @Test
    void getInscriptionsDelegatesVisibilityToFormationService() {
        AdacUserDetails principal = new AdacUserDetails(user(9L, Role.SUPER_ADMIN));
        Formation formation = Formation.builder().id(1L).build();
        when(formationService.findVisibleFormationOrThrow(1L, principal)).thenReturn(formation);
        Inscription inscription = Inscription.builder().id(1L).formation(formation).build();
        when(inscriptionRepository.findAllByFormation(formation)).thenReturn(List.of(inscription));
        when(inscriptionMapper.toResponse(inscription, 1)).thenReturn(InscriptionResponse.builder().id(1L).build());

        List<InscriptionResponse> result = inscriptionService.getInscriptions(1L, principal);

        assertThat(result).hasSize(1);
        verify(formationRepository, never()).findById(any());
    }

    @Test
    void getInscriptionsPropagatesFormationServiceRejection() {
        AdacUserDetails principal = new AdacUserDetails(user(3L, Role.ADMIN));
        when(formationService.findVisibleFormationOrThrow(1L, principal))
                .thenThrow(new ResourceNotFoundException("Formation introuvable"));

        assertThatThrownBy(() -> inscriptionService.getInscriptions(1L, principal))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(inscriptionRepository, never()).findAllByFormation(any());
    }

    @Test
    void getInscriptionsSetsInscriptionsCountToListSize() {
        AdacUserDetails principal = new AdacUserDetails(user(9L, Role.SUPER_ADMIN));
        Formation formation = Formation.builder().id(1L).build();
        when(formationService.findVisibleFormationOrThrow(1L, principal)).thenReturn(formation);
        Inscription i1 = Inscription.builder().id(1L).formation(formation).build();
        Inscription i2 = Inscription.builder().id(2L).formation(formation).build();
        when(inscriptionRepository.findAllByFormation(formation)).thenReturn(List.of(i1, i2));
        when(inscriptionMapper.toResponse(any(), eq(2))).thenReturn(InscriptionResponse.builder().build());

        inscriptionService.getInscriptions(1L, principal);

        verify(inscriptionMapper).toResponse(i1, 2);
        verify(inscriptionMapper).toResponse(i2, 2);
        verify(inscriptionRepository, never()).countByFormation(any());
    }

    @Test
    void createInscriptionEnrollsStagiaireAndReturnsMappedResponse() {
        Formation formation = Formation.builder().id(1L).status(FormationStatus.ACTIVE).build();
        User stagiaire = user(5L, Role.STAGIAIRE);
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        when(userRepository.findById(5L)).thenReturn(Optional.of(stagiaire));
        when(inscriptionRepository.existsByStagiaireAndFormation(stagiaire, formation)).thenReturn(false);
        Inscription saved = Inscription.builder().id(1L).stagiaire(stagiaire).formation(formation).build();
        when(inscriptionRepository.save(any())).thenReturn(saved);
        when(inscriptionRepository.countByFormation(formation)).thenReturn(1L);
        InscriptionResponse expected = InscriptionResponse.builder().id(1L).build();
        when(inscriptionMapper.toResponse(saved, 1)).thenReturn(expected);

        InscriptionRequest request = new InscriptionRequest();
        request.setStagiaireId(5L);

        InscriptionResponse result = inscriptionService.createInscription(1L, request);

        assertThat(result).isSameAs(expected);
        ArgumentCaptor<Inscription> captor = ArgumentCaptor.forClass(Inscription.class);
        verify(inscriptionRepository).save(captor.capture());
        assertThat(captor.getValue().getStagiaire()).isEqualTo(stagiaire);
        assertThat(captor.getValue().getFormation()).isEqualTo(formation);
        // M5 (decisions-emails.md) : le stagiaire est prévenu (cloche et e-mail).
        verify(enrolmentNotifier).notifyEnrolled(stagiaire, formation);
    }

    @Test
    void createInscriptionAlreadyEnrolledThrows() {
        Formation formation = Formation.builder().id(1L).status(FormationStatus.ACTIVE).build();
        User stagiaire = user(5L, Role.STAGIAIRE);
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        when(userRepository.findById(5L)).thenReturn(Optional.of(stagiaire));
        when(inscriptionRepository.existsByStagiaireAndFormation(stagiaire, formation)).thenReturn(true);

        InscriptionRequest request = new InscriptionRequest();
        request.setStagiaireId(5L);

        assertThatThrownBy(() -> inscriptionService.createInscription(1L, request))
                .isInstanceOf(DuplicateInscriptionException.class);

        verify(inscriptionRepository, never()).save(any());
    }

    @Test
    void createInscriptionOnArchivedFormationThrows() {
        Formation formation = Formation.builder().id(1L).status(FormationStatus.ARCHIVED).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));

        InscriptionRequest request = new InscriptionRequest();
        request.setStagiaireId(5L);

        assertThatThrownBy(() -> inscriptionService.createInscription(1L, request))
                .isInstanceOf(FormationArchivedException.class);

        verify(inscriptionRepository, never()).save(any());
        verify(userRepository, never()).findById(any());
    }

    @Test
    void createInscriptionWithUnknownFormationThrowsResourceNotFound() {
        when(formationRepository.findById(404L)).thenReturn(Optional.empty());

        InscriptionRequest request = new InscriptionRequest();
        request.setStagiaireId(5L);

        assertThatThrownBy(() -> inscriptionService.createInscription(404L, request))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void createInscriptionWithUnknownStagiaireIdThrowsResourceNotFound() {
        Formation formation = Formation.builder().id(1L).status(FormationStatus.ACTIVE).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        when(userRepository.findById(404L)).thenReturn(Optional.empty());

        InscriptionRequest request = new InscriptionRequest();
        request.setStagiaireId(404L);

        assertThatThrownBy(() -> inscriptionService.createInscription(1L, request))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void createInscriptionWithNonStagiaireIdThrowsResourceNotFound() {
        Formation formation = Formation.builder().id(1L).status(FormationStatus.ACTIVE).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        when(userRepository.findById(2L)).thenReturn(Optional.of(user(2L, Role.ADMIN)));

        InscriptionRequest request = new InscriptionRequest();
        request.setStagiaireId(2L);

        assertThatThrownBy(() -> inscriptionService.createInscription(1L, request))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(inscriptionRepository, never()).save(any());
    }

    @Test
    void createInscriptionWithSuspendedStagiaireThrowsResourceNotFound() {
        Formation formation = Formation.builder().id(1L).status(FormationStatus.ACTIVE).build();
        User suspended = user(5L, Role.STAGIAIRE, false);
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        when(userRepository.findById(5L)).thenReturn(Optional.of(suspended));
        when(activationService.hasEverActivated(suspended)).thenReturn(true);

        InscriptionRequest request = new InscriptionRequest();
        request.setStagiaireId(5L);

        assertThatThrownBy(() -> inscriptionService.createInscription(1L, request))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(inscriptionRepository, never()).save(any());
    }

    @Test
    void createInscriptionEnrollsAStagiaireWhoHasNotActivatedYet() {
        Formation formation = Formation.builder().id(1L).status(FormationStatus.ACTIVE).build();
        User pending = user(5L, Role.STAGIAIRE, false);
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        when(userRepository.findById(5L)).thenReturn(Optional.of(pending));
        when(activationService.hasEverActivated(pending)).thenReturn(false);
        when(inscriptionRepository.existsByStagiaireAndFormation(pending, formation)).thenReturn(false);
        Inscription saved = Inscription.builder().id(1L).stagiaire(pending).formation(formation).build();
        when(inscriptionRepository.save(any())).thenReturn(saved);
        when(inscriptionRepository.countByFormation(formation)).thenReturn(1L);
        InscriptionResponse expected = InscriptionResponse.builder().id(1L).build();
        when(inscriptionMapper.toResponse(saved, 1)).thenReturn(expected);

        InscriptionRequest request = new InscriptionRequest();
        request.setStagiaireId(5L);

        assertThat(inscriptionService.createInscription(1L, request)).isSameAs(expected);
    }

    private static Document document(long id, String storagePath) {
        return Document.builder().id(id).storagePath(storagePath).build();
    }

    @Test
    void deleteInscriptionDeletesTheDocumentsThenTheInscriptionThenTheFiles() {
        Formation formation = Formation.builder().id(1L).status(FormationStatus.ACTIVE).build();
        Inscription inscription = Inscription.builder().id(7L).formation(formation).build();
        List<Document> documents = List.of(document(1L, "inscriptions/7/a.pdf"), document(2L, "inscriptions/7/b.pdf"));
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        when(inscriptionRepository.findByStagiaire_IdAndFormation_Id(5L, 1L)).thenReturn(Optional.of(inscription));
        when(documentRepository.findAllByInscription(inscription)).thenReturn(documents);

        inscriptionService.deleteInscription(1L, 5L);

        InOrder order = inOrder(documentRepository, inscriptionRepository, storageService);
        order.verify(documentRepository).deleteAll(documents);
        order.verify(inscriptionRepository).delete(inscription);
        order.verify(storageService).delete("inscriptions/7/a.pdf");
        order.verify(storageService).delete("inscriptions/7/b.pdf");
    }

    @Test
    void deleteInscriptionSucceedsEvenIfAStoredFileCannotBeDeleted() {
        Formation formation = Formation.builder().id(1L).status(FormationStatus.ACTIVE).build();
        Inscription inscription = Inscription.builder().id(7L).formation(formation).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        when(inscriptionRepository.findByStagiaire_IdAndFormation_Id(5L, 1L)).thenReturn(Optional.of(inscription));
        when(documentRepository.findAllByInscription(inscription))
                .thenReturn(List.of(document(1L, "inscriptions/7/a.pdf"), document(2L, "inscriptions/7/b.pdf")));
        doThrow(new RuntimeException("storage down")).when(storageService).delete("inscriptions/7/a.pdf");

        inscriptionService.deleteInscription(1L, 5L);

        verify(inscriptionRepository).delete(inscription);
        verify(storageService).delete("inscriptions/7/b.pdf");
    }

    @Test
    void deleteInscriptionNeverAsksTheStorageToDeleteABlankPath() {
        Formation formation = Formation.builder().id(1L).status(FormationStatus.ACTIVE).build();
        Inscription inscription = Inscription.builder().id(7L).formation(formation).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        when(inscriptionRepository.findByStagiaire_IdAndFormation_Id(5L, 1L)).thenReturn(Optional.of(inscription));
        when(documentRepository.findAllByInscription(inscription))
                .thenReturn(List.of(document(1L, ""), document(2L, "inscriptions/7/b.pdf")));

        inscriptionService.deleteInscription(1L, 5L);

        verify(storageService, never()).delete("");
        verify(storageService).delete("inscriptions/7/b.pdf");
    }

    @Test
    void deleteInscriptionIsIdempotentEvenIfNotEnrolled() {
        Formation formation = Formation.builder().id(1L).status(FormationStatus.ACTIVE).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));
        when(inscriptionRepository.findByStagiaire_IdAndFormation_Id(404L, 1L)).thenReturn(Optional.empty());

        inscriptionService.deleteInscription(1L, 404L);

        verify(inscriptionRepository, never()).delete(any());
        verify(storageService, never()).delete(any());
    }

    @Test
    void deleteInscriptionOnArchivedFormationThrowsConflict() {
        Formation formation = Formation.builder().id(1L).status(FormationStatus.ARCHIVED).build();
        when(formationRepository.findById(1L)).thenReturn(Optional.of(formation));

        assertThatThrownBy(() -> inscriptionService.deleteInscription(1L, 5L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Formation archivée, désinscription impossible");

        verify(inscriptionRepository, never()).delete(any());
        verify(documentRepository, never()).deleteAll(any());
    }

    @Test
    void deleteInscriptionWithUnknownFormationThrowsResourceNotFound() {
        when(formationRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inscriptionService.deleteInscription(404L, 5L))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(inscriptionRepository, never()).delete(any());
    }
}
