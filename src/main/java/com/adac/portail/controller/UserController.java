package com.adac.portail.controller;

import com.adac.portail.dto.request.ChangePasswordRequest;
import com.adac.portail.dto.request.CreateUserRequest;
import com.adac.portail.dto.request.UpdateProfileRequest;
import com.adac.portail.dto.request.UpdateUserRequest;
import com.adac.portail.dto.response.AccountImportResponse;
import com.adac.portail.dto.response.ErrorResponse;
import com.adac.portail.dto.response.UserInscriptionResponse;
import com.adac.portail.dto.response.UserResponse;
import com.adac.portail.security.AdacUserDetails;
import com.adac.portail.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@Tag(name = "Users")
public class UserController {

    private final UserService userService;

    @Operation(summary = "Create formateur", description = "SUPER_ADMIN only. Triggers the activation email.")
    @ApiResponse(responseCode = "201", description = "Created",
            content = @Content(schema = @Schema(implementation = UserResponse.class)))
    @ApiResponse(responseCode = "403", description = "Insufficient role",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "Email already in use",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/formateurs")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<UserResponse> createFormateur(@Valid @RequestBody CreateUserRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(userService.createFormateur(request));
    }

    @Operation(summary = "Create stagiaire", description = "SUPER_ADMIN only. Enrolls in formationIds (at least one is required, NOTES-25) , notifies each enrolment (FORMATION_ENROLLED) and triggers the activation email.")
    @ApiResponse(responseCode = "201", description = "Created",
            content = @Content(schema = @Schema(implementation = UserResponse.class)))
    @ApiResponse(responseCode = "400", description = "formationIds missing or empty, or one of them is archived; nothing is created",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "One of formationIds does not exist; nothing is created",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "Insufficient role",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "Email already in use",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/stagiaires")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<UserResponse> createStagiaire(@Valid @RequestBody CreateUserRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(userService.createStagiaire(request));
    }

    @Operation(summary = "Import accounts from Excel", description = "SUPER_ADMIN only. Columns: nom, prenom, email, "
            + "role (Formateur | Stagiaire); header row ignored, 200 rows max. Each valid row creates a pending account "
            + "and triggers its activation email; invalid rows are returned in errors (NOTES-09).")
    @ApiResponse(responseCode = "200", description = "Accounts created and row errors",
            content = @Content(schema = @Schema(implementation = AccountImportResponse.class)))
    @ApiResponse(responseCode = "400", description = "Not a readable .xlsx, too large, too many rows, or no account",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "Insufficient role",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/import")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<AccountImportResponse> importAccounts(@RequestParam("file") MultipartFile file) {
        return ResponseEntity.ok(userService.importAccounts(file));
    }

    @Operation(summary = "List formateurs", description = "SUPER_ADMIN sees all; ADMIN sees active only regardless of the active param.")
    @ApiResponse(responseCode = "200", description = "OK")
    @GetMapping("/formateurs")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<List<UserResponse>> getFormateurs(
            @RequestParam(required = false) Boolean active,
            @AuthenticationPrincipal AdacUserDetails principal) {
        return ResponseEntity.ok(userService.getFormateurs(active, principal));
    }

    @Operation(summary = "List stagiaires", description = "SUPER_ADMIN sees all (optionally filtered); ADMIN sees only active stagiaires of their own formations.")
    @ApiResponse(responseCode = "200", description = "OK")
    @GetMapping("/stagiaires")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<List<UserResponse>> getStagiaires(
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) Long formationId,
            @AuthenticationPrincipal AdacUserDetails principal) {
        return ResponseEntity.ok(userService.getStagiaires(active, formationId, principal));
    }

    @Operation(summary = "Get user profile", description = "SUPER_ADMIN and ADMIN only — a STAGIAIRE reads their own profile via GET /api/auth/me instead. An ADMIN caller sees their own profile unrestricted, but any other target is scoped exactly like the list endpoints: a stagiaire only if enrolled in one of their formations, a fellow formateur only if still active, and never a SUPER_ADMIN — 404 in every refused case, never 403.")
    @ApiResponse(responseCode = "200", description = "OK",
            content = @Content(schema = @Schema(implementation = UserResponse.class)))
    @ApiResponse(responseCode = "404", description = "No such user, or an ADMIN caller isn't allowed to see this target (see description)",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<UserResponse> getById(
            @PathVariable @Parameter(description = "User id") Long id,
            @AuthenticationPrincipal AdacUserDetails principal) {
        return ResponseEntity.ok(userService.getById(id, principal));
    }

    @Operation(summary = "List a user's inscriptions", description = "SUPER_ADMIN: every formation the user is enrolled in. ADMIN: only the formations he teaches, and only for a stagiaire of his (404 otherwise). One { id, formation } each; empty for non-stagiaires.")
    @ApiResponse(responseCode = "200", description = "OK",
            content = @Content(array = @ArraySchema(schema = @Schema(implementation = UserInscriptionResponse.class))))
    @ApiResponse(responseCode = "404", description = "No such user",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @GetMapping("/{id}/inscriptions")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<List<UserInscriptionResponse>> getInscriptions(
            @PathVariable @Parameter(description = "User id") Long id,
            @AuthenticationPrincipal AdacUserDetails principal) {
        return ResponseEntity.ok(userService.getInscriptionsOf(id, principal));
    }

    @Operation(summary = "Suspend a user", description = "SUPER_ADMIN only. The user can no longer log in. Refuses self-suspension and suspending the last active SUPER_ADMIN.")
    @ApiResponse(responseCode = "200", description = "OK",
            content = @Content(schema = @Schema(implementation = UserResponse.class)))
    @ApiResponse(responseCode = "404", description = "No such user",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "Self-suspension, or this is the last active SUPER_ADMIN",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PatchMapping("/{id}/deactivate")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<UserResponse> deactivate(
            @PathVariable Long id, @AuthenticationPrincipal AdacUserDetails principal) {
        return ResponseEntity.ok(userService.deactivate(id, principal));
    }

    @Operation(summary = "Reactivate a suspended user", description = "SUPER_ADMIN only. Rejects a user who was never activated in the first place — see docs/ARCHI.md.")
    @ApiResponse(responseCode = "200", description = "OK",
            content = @Content(schema = @Schema(implementation = UserResponse.class)))
    @ApiResponse(responseCode = "404", description = "No such user",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "This user was never activated — use resend-activation instead",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PatchMapping("/{id}/reactivate")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<UserResponse> reactivate(@PathVariable Long id) {
        return ResponseEntity.ok(userService.reactivate(id));
    }

    @Operation(summary = "Edit any user's data", description = "SUPER_ADMIN only. Partial update of nom/prenom/email — a correction path (typo fix), never role/isActive. If email changes on a never-activated account, a fresh activation code is sent to the new address.")
    @ApiResponse(responseCode = "200", description = "OK",
            content = @Content(schema = @Schema(implementation = UserResponse.class)))
    @ApiResponse(responseCode = "404", description = "No such user",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "Email already used by another user",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<UserResponse> updateUser(
            @PathVariable Long id, @Valid @RequestBody UpdateUserRequest request,
            @AuthenticationPrincipal AdacUserDetails principal) {
        return ResponseEntity.ok(userService.updateUser(id, request, principal));
    }

    @Operation(summary = "Update own profile", description = "Any authenticated role. Partial update — only emailNotificationsEnabled for now (docs/tech.md); stored but no longer stops notification emails, which are always sent (NOTES-04). No GET /api/users/me: GET /api/auth/me already returns the caller's full profile.")
    @ApiResponse(responseCode = "200", description = "OK",
            content = @Content(schema = @Schema(implementation = UserResponse.class)))
    @ApiResponse(responseCode = "401", description = "Not authenticated",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PatchMapping("/me")
    public ResponseEntity<?> updateMe(
            @Valid @RequestBody UpdateProfileRequest request,
            @AuthenticationPrincipal AdacUserDetails principal) {

        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new ErrorResponse(HttpStatus.UNAUTHORIZED.value(), "Authentification requise"));
        }
        return ResponseEntity.ok(userService.updateMe(principal, request));
    }

    @Operation(summary = "Change own password", description = "Any authenticated role. The old password must match. Wrong attempts are rate-limited (5 per 15 min).")
    @ApiResponse(responseCode = "204", description = "Password changed")
    @ApiResponse(responseCode = "400", description = "New password breaks the rule (8-72 chars, one uppercase, one digit) or body invalid",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "401", description = "Not authenticated",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "Old password is wrong",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "429", description = "Too many wrong attempts",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PatchMapping("/me/password")
    public ResponseEntity<?> changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            @AuthenticationPrincipal AdacUserDetails principal) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new ErrorResponse(HttpStatus.UNAUTHORIZED.value(), "Authentification requise"));
        }
        userService.changePassword(principal, request);
        return ResponseEntity.noContent().build();
    }
}
