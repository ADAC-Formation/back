package com.adac.portail.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConversationResponse {

    private Long conversationId;

    private UserResponse participant;
    private MessageResponse lastMessage;
    private int unreadCount;

    // Formations de l'interlocuteur visibles par l'appelant, triées par intitulé (NOTES-06 du front).
    @Builder.Default
    private List<ConversationFormationResponse> formations = List.of();
    private boolean archived;
}
