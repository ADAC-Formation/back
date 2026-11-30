-- NOTES-07 du front — « Parcours et qualifications » d'un formateur (indicateur Qualiopi 21, décisions V1 à V12
-- de front/docs/decisions/decisions-cv-formateurs.md). Un document peut appartenir à un compte (le CV, les diplômes
-- d'un formateur) au lieu d'une formation ou d'une inscription. Changement additif : toute ligne existante a déjà
-- exactement une des deux anciennes cibles et la nouvelle colonne est nulle, donc la nouvelle contrainte est vraie.

ALTER TABLE documents ADD COLUMN owner_user_id BIGINT REFERENCES users(id);

ALTER TABLE documents DROP CONSTRAINT chk_documents_exactly_one_target;
ALTER TABLE documents ADD CONSTRAINT chk_documents_exactly_one_target
    CHECK (num_nonnulls(formation_id, inscription_id, owner_user_id) = 1);

CREATE INDEX idx_documents_owner_user_id ON documents(owner_user_id);
