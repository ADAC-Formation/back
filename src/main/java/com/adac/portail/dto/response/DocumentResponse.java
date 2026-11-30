package com.adac.portail.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DocumentResponse {

    private Long id;

    private String fileName;

    private Long fileSize;

    private String mimeType;
    private UploaderResponse uploadedBy;
    private Long formationId;
    private Long inscriptionId;
    // Compte formateur propriétaire (« Parcours et qualifications », NOTES-07) ; null pour un document de formation ou d'inscription.
    private Long userId;
    private OffsetDateTime createdAt;
}
