package com.adac.portail.entity.enums;

/**
 * Type d'une notification. Chaque type part aussi par e-mail (décision M2 du front), sauf
 * {@link #QUALIFICATION_UPLOADED}, qui reste dans la cloche (exception ponctuelle V9, NOTES-07).
 */
public enum NotificationType {
    NEW_MESSAGE(true),
    DOCUMENT_UPLOADED(true),
    FORMATION_UPDATED(true),
    FORMATION_ENROLLED(true),
    QUALIFICATION_UPLOADED(false);

    private final boolean sendsEmail;

    NotificationType(boolean sendsEmail) {
        this.sendsEmail = sendsEmail;
    }

    public boolean sendsEmail() {
        return sendsEmail;
    }
}
