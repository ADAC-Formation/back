-- NOTES-20 du front — archiver une conversation. Une conversation n'a pas de table propre : c'est la paire
-- (utilisateur, interlocuteur). L'archivage est propre à chacun : une ligne (user_id, partner_id) range la
-- conversation pour user_id seulement ; partner_id la voit toujours. Aucune ligne = conversation non archivée.
-- Un nouveau message ne supprime pas la ligne (décision de Manon, 2026-11-30).

CREATE TABLE conversation_archives (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    partner_id   BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    archived_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    -- Garantie par la base : deux archivages simultanés ne créent pas de doublon (INSERT … ON CONFLICT DO NOTHING).
    CONSTRAINT uk_conversation_archives_user_partner UNIQUE (user_id, partner_id)
);
