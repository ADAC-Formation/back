package com.adac.portail.controller;

import com.adac.portail.dto.request.CopyDocumentRequest;
import com.adac.portail.dto.response.DocumentResponse;
import com.adac.portail.entity.enums.DocumentCategory;
import com.adac.portail.dto.response.ErrorResponse;
import com.adac.portail.security.AdacUserDetails;
import com.adac.portail.service.DocumentService;
import com.adac.portail.service.DownloadedDocument;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
@Tag(name = "Documents")
public class DocumentController {

    private final DocumentService documentService;

    @Operation(summary = "Upload a document", description = "multipart/form-data. Exactly one of formationId/inscriptionId/userId. SUPER_ADMIN any; ADMIN formationId (own formations) or userId (own account); STAGIAIRE inscriptionId (own) only. userId = a formateur account; with it, optional category QUALIFICATION (default, Parcours et qualifications) or LIBRARY (supports à envoyer).")
    @ApiResponse(responseCode = "201", description = "Created",
            content = @Content(schema = @Schema(implementation = DocumentResponse.class)))
    @ApiResponse(responseCode = "400", description = "Not exactly one target, category without userId or unknown, account is not a formateur, disallowed format, or file too large",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "Insufficient role for this target",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "No such formation, inscription or account",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "Formation is archived, or formateur account is suspended",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentResponse> uploadDocument(
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) Long formationId,
            @RequestParam(required = false) Long inscriptionId,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) DocumentCategory category,
            @AuthenticationPrincipal AdacUserDetails principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(documentService.uploadDocument(file, formationId, inscriptionId, userId, category, principal));
    }

    @Operation(summary = "List documents", description = "Exactly one of ?formationId, ?inscriptionId or ?userId; with ?userId, optional ?category (QUALIFICATION by default, or LIBRARY). Visibility scoped by caller role — see docs/tech.md § 6.")
    @ApiResponse(responseCode = "200", description = "OK",
            content = @Content(array = @ArraySchema(schema = @Schema(implementation = DocumentResponse.class))))
    @ApiResponse(responseCode = "400", description = "Not exactly one query param given, category without userId or unknown, or account is not a formateur",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "Insufficient role for this target",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @GetMapping
    public ResponseEntity<List<DocumentResponse>> getDocuments(
            @RequestParam(required = false) Long formationId,
            @RequestParam(required = false) Long inscriptionId,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) DocumentCategory category,
            @AuthenticationPrincipal AdacUserDetails principal) {
        return ResponseEntity.ok(documentService.getDocuments(formationId, inscriptionId, userId, category, principal));
    }

    @Operation(summary = "Send a library document to a formation", description = "Copies a LIBRARY document of a formateur account into a formation: new formation document, same file, uploaded by the caller (NOTES-08). Caller must be able to read the source account (SUPER_ADMIN, or the formateur himself) and to upload to the formation (SUPER_ADMIN any; ADMIN own formations). Notifies the formation's stagiaires like an upload.")
    @ApiResponse(responseCode = "201", description = "Created — the copy",
            content = @Content(schema = @Schema(implementation = DocumentResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing formationId, or source is not a LIBRARY document",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "Cannot read the source account or upload to this formation",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "No such document or formation",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "Formation is archived",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/{id}/copies")
    public ResponseEntity<DocumentResponse> copyToFormation(
            @PathVariable Long id,
            @Valid @RequestBody CopyDocumentRequest request,
            @AuthenticationPrincipal AdacUserDetails principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(documentService.copyToFormation(id, request.getFormationId(), principal));
    }

    @Operation(summary = "Download a document", description = "Streams the file bytes, proxied from Supabase Storage.")
    @ApiResponse(responseCode = "200", description = "OK — binary stream")
    @ApiResponse(responseCode = "403", description = "Insufficient role for this document",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "No such document",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> downloadDocument(
            @PathVariable @Parameter(description = "Document id") Long id,
            @AuthenticationPrincipal AdacUserDetails principal) {
        DownloadedDocument document = documentService.downloadDocument(id, principal);

        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(document.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(document.mimeType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(document.content());
    }

    @Operation(summary = "Delete a document", description = "SUPER_ADMIN any document; ADMIN and STAGIAIRE only their own uploads, plus every file of the ADMIN own account.")
    @ApiResponse(responseCode = "204", description = "No Content")
    @ApiResponse(responseCode = "403", description = "Insufficient role",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "No such document",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "Formation is archived",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteDocument(@PathVariable Long id, @AuthenticationPrincipal AdacUserDetails principal) {
        documentService.deleteDocument(id, principal);
        return ResponseEntity.noContent().build();
    }
}
