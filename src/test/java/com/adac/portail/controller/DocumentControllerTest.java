package com.adac.portail.controller;

import com.adac.portail.dto.response.DocumentResponse;
import com.adac.portail.entity.enums.DocumentCategory;
import com.adac.portail.entity.enums.Role;
import com.adac.portail.exception.BadRequestException;
import com.adac.portail.exception.ConflictException;
import com.adac.portail.exception.ResourceNotFoundException;
import com.adac.portail.exception.UnauthorizedException;
import com.adac.portail.security.CustomUserDetailsService;
import com.adac.portail.security.JwtTokenService;
import com.adac.portail.security.WithMockAdacUser;
import com.adac.portail.service.DocumentService;
import com.adac.portail.service.DownloadedDocument;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(DocumentController.class)
@AutoConfigureMockMvc(addFilters = false)
class DocumentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DocumentService documentService;

    @MockitoBean
    private JwtTokenService jwtTokenService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @Test
    @WithMockAdacUser(role = Role.SUPER_ADMIN)
    void uploadValidFileWithFormationIdReturnsCreated() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "programme.pdf", "application/pdf", "contenu".getBytes());
        when(documentService.uploadDocument(any(), eq(1L), isNull(), isNull(), isNull(), any()))
                .thenReturn(DocumentResponse.builder().id(1L).fileName("programme.pdf").build());

        mockMvc.perform(multipart("/api/documents").file(file).param("formationId", "1"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.fileName").value("programme.pdf"));
    }

    @Test
    @WithMockAdacUser(role = Role.SUPER_ADMIN)
    void uploadWithBothTargetsReturnsBadRequest() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "programme.pdf", "application/pdf", "contenu".getBytes());
        doThrow(new BadRequestException("Un document ne peut pas être lié aux deux"))
                .when(documentService).uploadDocument(any(), eq(1L), eq(2L), isNull(), isNull(), any());

        mockMvc.perform(multipart("/api/documents").file(file)
                        .param("formationId", "1").param("inscriptionId", "2"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockAdacUser(role = Role.SUPER_ADMIN)
    void uploadWithNeitherTargetReturnsBadRequest() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "programme.pdf", "application/pdf", "contenu".getBytes());
        doThrow(new BadRequestException("Un document doit être lié à une formation ou une inscription"))
                .when(documentService).uploadDocument(any(), isNull(), isNull(), isNull(), isNull(), any());

        mockMvc.perform(multipart("/api/documents").file(file))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockAdacUser(role = Role.SUPER_ADMIN)
    void uploadWithDisallowedFileTypeReturnsBadRequest() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "malware.exe", "application/octet-stream", "x".getBytes());
        doThrow(new BadRequestException("Format non autorisé"))
                .when(documentService).uploadDocument(any(), eq(1L), isNull(), isNull(), isNull(), any());

        mockMvc.perform(multipart("/api/documents").file(file).param("formationId", "1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Format non autorisé"));
    }

    @Test
    @WithMockAdacUser(role = Role.ADMIN)
    void uploadOnAnotherFormateursFormationReturnsForbidden() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "programme.pdf", "application/pdf", "contenu".getBytes());
        doThrow(new UnauthorizedException("Vous ne pouvez déposer un document que sur vos propres formations"))
                .when(documentService).uploadDocument(any(), eq(1L), isNull(), isNull(), isNull(), any());

        mockMvc.perform(multipart("/api/documents").file(file).param("formationId", "1"))
                .andExpect(status().isForbidden());
    }

    // NOTES-07 : fichiers « Parcours et qualifications » d'un formateur, cible userId.
    @Test
    @WithMockAdacUser(role = Role.ADMIN)
    void uploadWithUserIdPassesItToTheService() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "cv.pdf", "application/pdf", "contenu".getBytes());
        when(documentService.uploadDocument(any(), isNull(), isNull(), eq(12L), isNull(), any()))
                .thenReturn(DocumentResponse.builder().id(3L).userId(12L).build());

        mockMvc.perform(multipart("/api/documents").file(file).param("userId", "12"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(12));
    }

    @Test
    @WithMockAdacUser(role = Role.SUPER_ADMIN)
    void getDocumentsByUserIdReturnsListFromService() throws Exception {
        when(documentService.getDocuments(isNull(), isNull(), eq(12L), isNull(), any()))
                .thenReturn(List.of(DocumentResponse.builder().id(3L).userId(12L).build()));

        mockMvc.perform(get("/api/documents").param("userId", "12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(12));
    }

    @Test
    @WithMockAdacUser(role = Role.STAGIAIRE)
    void getDocumentsByFormationIdReturnsListFromService() throws Exception {
        when(documentService.getDocuments(eq(1L), isNull(), isNull(), isNull(), any()))
                .thenReturn(List.of(DocumentResponse.builder().id(1L).build()));

        mockMvc.perform(get("/api/documents").param("formationId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    @WithMockAdacUser(role = Role.STAGIAIRE)
    void getDocumentsWithoutAnyParamReturnsBadRequest() throws Exception {
        doThrow(new BadRequestException("Fournir formationId ou inscriptionId"))
                .when(documentService).getDocuments(isNull(), isNull(), isNull(), isNull(), any());

        mockMvc.perform(get("/api/documents")).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockAdacUser(role = Role.STAGIAIRE)
    void getDocumentsForFormationNotEnrolledReturnsForbidden() throws Exception {
        doThrow(new UnauthorizedException("Vous n'êtes pas inscrit à cette formation"))
                .when(documentService).getDocuments(eq(404L), isNull(), isNull(), isNull(), any());

        mockMvc.perform(get("/api/documents").param("formationId", "404")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockAdacUser(role = Role.SUPER_ADMIN)
    void downloadReturnsBinaryStreamWithContentTypeAndFilename() throws Exception {
        when(documentService.downloadDocument(eq(9L), any()))
                .thenReturn(new DownloadedDocument("contenu-pdf".getBytes(), "programme.pdf", "application/pdf"));

        mockMvc.perform(get("/api/documents/9/download"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/pdf"))

                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"=?UTF-8?Q?programme.pdf?=\"; filename*=UTF-8''programme.pdf"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes("contenu-pdf".getBytes()));
    }

    @Test
    @WithMockAdacUser(role = Role.STAGIAIRE)
    void downloadUnknownDocumentReturnsNotFound() throws Exception {
        doThrow(new ResourceNotFoundException("Document introuvable"))
                .when(documentService).downloadDocument(eq(404L), any());

        mockMvc.perform(get("/api/documents/404/download")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockAdacUser(role = Role.STAGIAIRE)
    void downloadUnauthorizedDocumentReturnsForbidden() throws Exception {
        doThrow(new UnauthorizedException("Droits insuffisants"))
                .when(documentService).downloadDocument(eq(9L), any());

        mockMvc.perform(get("/api/documents/9/download")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockAdacUser(role = Role.SUPER_ADMIN)
    void deleteDocumentReturnsNoContent() throws Exception {
        mockMvc.perform(delete("/api/documents/9")).andExpect(status().isNoContent());
    }

    @Test
    @WithMockAdacUser(role = Role.STAGIAIRE)
    void deleteOwnUploadByStagiaireReturnsNoContent() throws Exception {
        mockMvc.perform(delete("/api/documents/9")).andExpect(status().isNoContent());
    }

    @Test
    @WithMockAdacUser(role = Role.STAGIAIRE)
    void deleteSomeoneElsesUploadByStagiaireReturnsForbidden() throws Exception {
        doThrow(new UnauthorizedException("Droits insuffisants")).when(documentService).deleteDocument(eq(9L), any());

        mockMvc.perform(delete("/api/documents/9")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockAdacUser(role = Role.SUPER_ADMIN)
    void deleteUnknownDocumentReturnsNotFound() throws Exception {
        doThrow(new ResourceNotFoundException("Document introuvable")).when(documentService).deleteDocument(eq(404L), any());

        mockMvc.perform(delete("/api/documents/404")).andExpect(status().isNotFound());
    }

    // NOTES-08 : catégorie des fichiers d'un compte (QUALIFICATION, LIBRARY).
    @Test
    @WithMockAdacUser(role = Role.ADMIN)
    void uploadWithCategoryPassesItToTheService() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "support.pdf", "application/pdf", "contenu".getBytes());
        when(documentService.uploadDocument(any(), isNull(), isNull(), eq(12L), eq(DocumentCategory.LIBRARY), any()))
                .thenReturn(DocumentResponse.builder().id(3L).userId(12L).category(DocumentCategory.LIBRARY).build());

        mockMvc.perform(multipart("/api/documents").file(file).param("userId", "12").param("category", "LIBRARY"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.category").value("LIBRARY"));
    }

    @Test
    @WithMockAdacUser(role = Role.ADMIN)
    void getDocumentsWithCategoryPassesItToTheService() throws Exception {
        when(documentService.getDocuments(isNull(), isNull(), eq(12L), eq(DocumentCategory.LIBRARY), any()))
                .thenReturn(List.of(DocumentResponse.builder().id(3L).category(DocumentCategory.LIBRARY).build()));

        mockMvc.perform(get("/api/documents").param("userId", "12").param("category", "LIBRARY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].category").value("LIBRARY"));
    }

    @Test
    @WithMockAdacUser(role = Role.ADMIN)
    void getDocumentsWithUnknownCategoryReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/documents").param("userId", "12").param("category", "AUTRE"))
                .andExpect(status().isBadRequest());
    }

    // NOTES-08 : envoi d'un support dans une formation, en copie.
    @Test
    @WithMockAdacUser(role = Role.ADMIN)
    void copyToFormationReturnsCreatedCopy() throws Exception {
        when(documentService.copyToFormation(eq(40L), eq(7L), any()))
                .thenReturn(DocumentResponse.builder().id(41L).formationId(7L).build());

        mockMvc.perform(post("/api/documents/40/copies").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formationId\": 7}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(41))
                .andExpect(jsonPath("$.formationId").value(7));
    }

    @Test
    @WithMockAdacUser(role = Role.ADMIN)
    void copyWithoutFormationIdReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/documents/40/copies").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockAdacUser(role = Role.ADMIN)
    void copyRefusedByTheServiceKeepsItsStatus() throws Exception {
        doThrow(new ConflictException("La formation est archivée"))
                .when(documentService).copyToFormation(eq(40L), eq(7L), any());

        mockMvc.perform(post("/api/documents/40/copies").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formationId\": 7}"))
                .andExpect(status().isConflict());
    }
}
