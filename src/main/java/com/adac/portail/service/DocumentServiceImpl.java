package com.adac.portail.service;

import com.adac.portail.dto.response.DocumentResponse;
import com.adac.portail.entity.Document;
import com.adac.portail.entity.Formation;
import com.adac.portail.entity.Inscription;
import com.adac.portail.entity.User;
import com.adac.portail.entity.enums.DocumentCategory;
import com.adac.portail.entity.enums.EntityType;
import com.adac.portail.entity.enums.FormationStatus;
import com.adac.portail.entity.enums.NotificationType;
import com.adac.portail.entity.enums.Role;
import com.adac.portail.exception.BadRequestException;
import com.adac.portail.exception.ConflictException;
import com.adac.portail.exception.ResourceNotFoundException;
import com.adac.portail.exception.UnauthorizedException;
import com.adac.portail.mapper.DocumentMapper;
import com.adac.portail.repository.DocumentRepository;
import com.adac.portail.repository.FormationRepository;
import com.adac.portail.repository.InscriptionRepository;
import com.adac.portail.repository.UserRepository;
import com.adac.portail.security.AdacUserDetails;
import com.adac.portail.utils.FileValidator;
import com.adac.portail.utils.StorageKeys;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DocumentServiceImpl implements DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentServiceImpl.class);

    private static final String DOCUMENT_NOT_FOUND = "Document introuvable";
    private static final String FORMATION_NOT_FOUND = "Formation introuvable";
    private static final String INSCRIPTION_NOT_FOUND = "Inscription introuvable";
    private static final String USER_NOT_FOUND = "Utilisateur introuvable";
    private static final String EXACTLY_ONE_TARGET =
            "Un document doit être lié à exactement une formation, une inscription ou un compte formateur";
    private static final String NOT_A_FORMATEUR =
            "Seul un compte formateur a un parcours et des qualifications";
    private static final String NOT_OWN_ACCOUNT =
            "Vous ne pouvez accéder qu'à votre propre parcours et vos qualifications";
    private static final String CATEGORY_WITHOUT_ACCOUNT =
            "La catégorie ne s'applique qu'aux fichiers d'un compte formateur (userId)";
    private static final String NOT_A_SUPPORT = "Seul un support à envoyer peut être envoyé dans une formation";
    private static final String ACCOUNT_SUSPENDED =
            "Le compte est suspendu : aucun nouveau fichier ne peut être déposé";
    private static final String QUALIFICATION_NOTIFICATION =
            "%s %s a ajouté un fichier à son parcours et ses qualifications";
    private static final String NOT_OWN_FORMATION_UPLOAD =
            "Vous ne pouvez déposer un document que sur vos propres formations";
    private static final String FORMATION_ARCHIVED =
            "La formation est archivée : les documents ne peuvent plus être modifiés";
    private static final String NOT_OWN_FORMATION_VIEW =
            "Vous ne pouvez consulter que les documents de vos formations";

    private final DocumentRepository documentRepository;
    private final FormationRepository formationRepository;
    private final InscriptionRepository inscriptionRepository;
    private final DocumentMapper documentMapper;
    private final StorageService storageService;
    private final FileValidator fileValidator;
    private final NotificationService notificationService;
    private final UserRepository userRepository;
    private final ActivationService activationService;

    @Override
    public DocumentResponse uploadDocument(MultipartFile file, Long formationId, Long inscriptionId, Long userId,
                                            DocumentCategory category, AdacUserDetails principal) {
        assertExactlyOneTarget(formationId, inscriptionId, userId, EXACTLY_ONE_TARGET);
        DocumentCategory accountCategory = accountCategory(userId, category);
        fileValidator.validate(file);
        String mimeType = fileValidator.canonicalMimeType(file.getOriginalFilename());
        User caller = principal.getUser();

        Formation formation = null;
        Inscription inscription = null;
        User owner = null;
        String path;
        if (userId != null) {
            assertCanAccessAccount(userId, caller);
            owner = findFormateurAccount(userId);
            if (isSuspended(owner)) {
                throw new ConflictException(ACCOUNT_SUSPENDED);
            }
            path = "users/%d/%s-%s".formatted(userId, UUID.randomUUID(), StorageKeys.safeFileName(file.getOriginalFilename()));
        } else if (formationId != null) {
            formation = formationRepository.findById(formationId)
                    .orElseThrow(() -> new ResourceNotFoundException(FORMATION_NOT_FOUND));
            assertCanUploadToFormation(formation, caller);
            assertNotArchived(formation);
            path = "formations/%d/%s-%s".formatted(formationId, UUID.randomUUID(), StorageKeys.safeFileName(file.getOriginalFilename()));
        } else {
            inscription = inscriptionRepository.findById(inscriptionId)
                    .orElseThrow(() -> new ResourceNotFoundException(INSCRIPTION_NOT_FOUND));
            assertCanUploadToInscription(inscription, caller);
            assertNotArchived(formationRepository.findById(inscription.getFormation().getId())
                    .orElseThrow(() -> new ResourceNotFoundException(FORMATION_NOT_FOUND)));
            path = "inscriptions/%d/%s-%s".formatted(inscriptionId, UUID.randomUUID(), StorageKeys.safeFileName(file.getOriginalFilename()));
        }

        String fileUrl = storageService.upload(file, path, mimeType);

        Document saved = saveOrDeleteStoredFile(Document.builder()
                .fileName(file.getOriginalFilename())
                .fileSize(file.getSize())
                .mimeType(mimeType)
                .uploadedBy(caller)
                .formation(formation)
                .inscription(inscription)
                .owner(owner)
                .category(accountCategory)
                .fileUrl(fileUrl)
                .storagePath(path)
                .build());

        if (owner != null) {
            if (accountCategory == DocumentCategory.QUALIFICATION) {
                notifyChargeesOfQualification(saved, owner, caller);
            }
        } else {
            notifyTargets(saved, formation, inscription);
        }

        return documentMapper.toResponse(saved);
    }

    // Envoi d'un support dans une formation (NOTES-08 du front, K5 à K7) : un nouveau document de la formation, avec
    // le même fichier, déposé par l'appelant et soumis aux règles d'un dépôt sur la formation. Il est indépendant du
    // support (fichier copié dans le stockage), et un compte suspendu n'empêche pas l'envoi : la copie n'est pas un
    // fichier de compte.
    @Override
    @Transactional
    public DocumentResponse copyToFormation(Long documentId, Long formationId, AdacUserDetails principal) {
        Document source = documentRepository.findById(documentId)
                .orElseThrow(() -> new ResourceNotFoundException(DOCUMENT_NOT_FOUND));
        User caller = principal.getUser();
        // Droits avant la catégorie : un formateur ne doit rien apprendre des fichiers d'un autre compte.
        if (source.getOwner() != null) {
            assertCanAccessAccount(source.getOwner().getId(), caller);
        }
        if (source.getCategory() != DocumentCategory.LIBRARY) {
            throw new BadRequestException(NOT_A_SUPPORT);
        }
        Formation formation = formationRepository.findById(formationId)
                .orElseThrow(() -> new ResourceNotFoundException(FORMATION_NOT_FOUND));
        assertCanUploadToFormation(formation, caller);
        assertNotArchived(formation);

        byte[] content = storageService.download(source.getStoragePath());
        String path = "formations/%d/%s-%s".formatted(formationId, UUID.randomUUID(),
                StorageKeys.safeFileName(source.getFileName()));
        String fileUrl = storageService.upload(content, path, source.getMimeType());

        Document copy = saveOrDeleteStoredFile(Document.builder()
                .fileName(source.getFileName())
                .fileSize(source.getFileSize())
                .mimeType(source.getMimeType())
                .uploadedBy(caller)
                .formation(formation)
                .fileUrl(fileUrl)
                .storagePath(path)
                .build());
        notifyTargets(copy, formation, null);
        return documentMapper.toResponse(copy);
    }

    // Un fichier stocké sans ligne en base serait orphelin : on le retire si l'enregistrement échoue.
    private Document saveOrDeleteStoredFile(Document document) {
        try {
            return documentRepository.save(document);
        } catch (RuntimeException e) {
            log.warn("Document persistence failed after a successful Supabase upload — deleting {}", document.getStoragePath());
            storageService.delete(document.getStoragePath());
            throw e;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<DocumentResponse> getDocuments(Long formationId, Long inscriptionId, Long userId,
                                               DocumentCategory category, AdacUserDetails principal) {
        assertExactlyOneTarget(formationId, inscriptionId, userId,
                "Fournir exactement un des paramètres formationId, inscriptionId ou userId");
        DocumentCategory accountCategory = accountCategory(userId, category);
        User caller = principal.getUser();
        List<Document> documents;
        if (userId != null) {
            assertCanAccessAccount(userId, caller);
            documents = documentRepository.findAllByOwnerAndCategory(findFormateurAccount(userId), accountCategory);
        } else if (formationId != null) {
            Formation formation = formationRepository.findById(formationId)
                    .orElseThrow(() -> new ResourceNotFoundException(FORMATION_NOT_FOUND));
            assertCanViewFormationDocuments(formation, caller);
            documents = documentRepository.findAllByFormation(formation);
        } else {
            Inscription inscription = inscriptionRepository.findById(inscriptionId)
                    .orElseThrow(() -> new ResourceNotFoundException(INSCRIPTION_NOT_FOUND));
            assertCanViewInscriptionDocuments(inscription, caller);
            documents = documentRepository.findAllByInscription(inscription);
        }
        return documents.stream().map(documentMapper::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public DownloadedDocument downloadDocument(Long id, AdacUserDetails principal) {
        Document document = documentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(DOCUMENT_NOT_FOUND));
        User caller = principal.getUser();
        if (document.getOwner() != null) {
            assertCanAccessAccount(document.getOwner().getId(), caller);
        } else if (document.getFormation() != null) {
            assertCanViewFormationDocuments(document.getFormation(), caller);
        } else {
            assertCanViewInscriptionDocuments(document.getInscription(), caller);
        }
        byte[] content = storageService.download(document.getStoragePath());
        return new DownloadedDocument(content, document.getFileName(), document.getMimeType());
    }

    @Override
    @Transactional
    public void deleteDocument(Long id, AdacUserDetails principal) {
        Document document = documentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(DOCUMENT_NOT_FOUND));
        User caller = principal.getUser();
        if (document.getOwner() != null) {
            // Le formateur gère tout son dossier, y compris un fichier déposé par la chargée de formation (design D-2).
            assertCanAccessAccount(document.getOwner().getId(), caller);
        } else {
            if (caller.getRole() != Role.SUPER_ADMIN && !document.getUploadedBy().getId().equals(caller.getId())) {
                throw new UnauthorizedException("Vous ne pouvez supprimer que vos propres documents");
            }
            assertNotArchived(document.getFormation() != null
                    ? document.getFormation()
                    : document.getInscription() != null ? document.getInscription().getFormation() : null);
        }
        String path = document.getStoragePath();
        documentRepository.delete(document);
        try {
            storageService.delete(path);
        } catch (RuntimeException e) {

            log.error("Failed to delete storage object {} for deleted document {}", path, id, e);
        }
    }

    private static void assertExactlyOneTarget(Long formationId, Long inscriptionId, Long userId, String message) {
        int targets = (formationId != null ? 1 : 0) + (inscriptionId != null ? 1 : 0) + (userId != null ? 1 : 0);
        if (targets != 1) {
            throw new BadRequestException(message);
        }
    }

    // Catégorie d'un document de compte : QUALIFICATION par défaut (le front d'avant NOTES-08 n'en envoie pas) ;
    // refusée pour une formation ou une inscription. Null hors compte.
    private static DocumentCategory accountCategory(Long userId, DocumentCategory category) {
        if (userId == null) {
            if (category != null) {
                throw new BadRequestException(CATEGORY_WITHOUT_ACCOUNT);
            }
            return null;
        }
        return category != null ? category : DocumentCategory.QUALIFICATION;
    }

    // « Parcours et qualifications » (V4) : la chargée de formation sur tout compte, le formateur sur le sien seulement.
    private static void assertCanAccessAccount(Long accountId, User caller) {
        boolean allowed = caller.getRole() == Role.SUPER_ADMIN
                || caller.getRole() == Role.ADMIN && caller.getId().equals(accountId);
        if (!allowed) {
            throw new UnauthorizedException(NOT_OWN_ACCOUNT);
        }
    }

    private User findFormateurAccount(Long userId) {
        User account = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException(USER_NOT_FOUND));
        if (account.getRole() != Role.ADMIN) {
            throw new BadRequestException(NOT_A_FORMATEUR);
        }
        return account;
    }

    // Suspendu = inactif après une activation (même règle que les notifications) ; un compte jamais activé accepte
    // les dépôts, la chargée peut préparer le dossier (V7, design D-3).
    private boolean isSuspended(User account) {
        return !account.isActive() && activationService.hasEverActivated(account);
    }

    private void assertNotArchived(Formation formation) {
        if (formation != null && formation.getStatus() == FormationStatus.ARCHIVED) {
            throw new ConflictException(FORMATION_ARCHIVED);
        }
    }

    private void assertCanUploadToFormation(Formation formation, User caller) {
        if (caller.getRole() == Role.STAGIAIRE) {
            throw new UnauthorizedException("Un stagiaire ne peut déposer un document que sur une inscription");
        }
        if (caller.getRole() == Role.ADMIN && !isOwnFormation(formation, caller)) {
            throw new UnauthorizedException(NOT_OWN_FORMATION_UPLOAD);
        }
    }

    private void assertCanUploadToInscription(Inscription inscription, User caller) {
        if (caller.getRole() == Role.ADMIN) {
            throw new UnauthorizedException("Un formateur ne peut déposer un document que sur une formation");
        }
        if (caller.getRole() == Role.STAGIAIRE && !inscription.getStagiaire().getId().equals(caller.getId())) {
            throw new UnauthorizedException("Vous ne pouvez déposer un document que sur votre propre inscription");
        }
    }

    private void assertCanViewFormationDocuments(Formation formation, User caller) {
        switch (caller.getRole()) {
            case SUPER_ADMIN -> { }
            case ADMIN -> {
                if (!isOwnFormation(formation, caller)) {
                    throw new ResourceNotFoundException(FORMATION_NOT_FOUND);
                }
            }
            case STAGIAIRE -> {
                if (!inscriptionRepository.existsByStagiaireAndFormation(caller, formation)) {
                    throw new UnauthorizedException("Vous n'êtes pas inscrit à cette formation");
                }
            }
        }
    }

    private void assertCanViewInscriptionDocuments(Inscription inscription, User caller) {
        switch (caller.getRole()) {
            case SUPER_ADMIN -> { }
            case ADMIN -> {
                if (!isOwnFormation(inscription.getFormation(), caller)) {
                    throw new ResourceNotFoundException(INSCRIPTION_NOT_FOUND);
                }
            }
            case STAGIAIRE -> {
                if (!inscription.getStagiaire().getId().equals(caller.getId())) {
                    throw new UnauthorizedException("Vous ne pouvez consulter que vos propres documents");
                }
            }
        }
    }

    private boolean isOwnFormation(Formation formation, User caller) {
        return formation.getFormateur() != null && formation.getFormateur().getId().equals(caller.getId());
    }

    // Seul un dépôt du formateur lui-même prévient les chargées de formation actives, dans la cloche seulement (V9, V11).
    private void notifyChargeesOfQualification(Document document, User owner, User caller) {
        if (!owner.getId().equals(caller.getId())) {
            return;
        }
        String content = QUALIFICATION_NOTIFICATION.formatted(owner.getPrenom(), owner.getNom());
        try {
            for (User chargee : userRepository.findAllByRole(Role.SUPER_ADMIN)) {
                if (chargee.isActive()) {
                    notificationService.notify(chargee.getId(), NotificationType.QUALIFICATION_UPLOADED, content,
                            EntityType.USER, owner.getId());
                }
            }
        } catch (RuntimeException e) {
            log.warn("Notification failed for qualification document {}", document.getId(), e);
        }
    }

    private void notifyTargets(Document document, Formation formation, Inscription inscription) {
        String content = "Nouveau document déposé : " + document.getFileName();
        try {
            if (formation != null) {
                for (User stagiaire : inscriptionRepository.findStagiairesByFormation(formation)) {
                    notificationService.notify(stagiaire.getId(), NotificationType.DOCUMENT_UPLOADED, content,
                            EntityType.FORMATION, formation.getId());
                }
            } else if (!inscription.getStagiaire().getId().equals(document.getUploadedBy().getId())) {

                notificationService.notify(inscription.getStagiaire().getId(), NotificationType.DOCUMENT_UPLOADED,
                        content, EntityType.FORMATION, inscription.getFormation().getId());
            }
        } catch (RuntimeException e) {

            log.warn("Notification failed for uploaded document {}", document.getId(), e);
        }
    }
}
