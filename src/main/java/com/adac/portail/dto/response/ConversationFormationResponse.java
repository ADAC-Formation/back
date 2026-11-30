package com.adac.portail.dto.response;

import com.adac.portail.entity.enums.FormationStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/**
 * Formation de l'interlocuteur d'une conversation, telle que l'appelant peut la voir (NOTES-06 du front :
 * filtrer les conversations par formation). Résumé volontairement court : le détail reste dans
 * {@code GET /api/formations/{id}}.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConversationFormationResponse {

    private Long id;
    private String intitule;
    private FormationStatus status;
    private LocalDate dateDebut;
    private LocalDate dateFin;
}
