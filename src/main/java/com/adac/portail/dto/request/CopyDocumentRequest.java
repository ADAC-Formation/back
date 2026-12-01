package com.adac.portail.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Envoi d'un support (document LIBRARY d'un compte formateur) dans une formation, en copie (NOTES-08 du front).
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CopyDocumentRequest {

    @NotNull
    private Long formationId;
}
