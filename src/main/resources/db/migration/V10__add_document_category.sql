-- NOTES-08 du front — « Supports à envoyer » d'un formateur (décisions K1 à K10 de
-- front/docs/decisions/decisions-documents-formateur.md). Les fichiers rattachés à un compte (V9) sont rangés par
-- catégorie : QUALIFICATION (« Parcours et qualifications ») ou LIBRARY (supports à envoyer dans ses formations).
-- Les fichiers de compte existants sont des qualifications ; un document de formation ou d'inscription n'a pas de
-- catégorie.

ALTER TABLE documents ADD COLUMN category VARCHAR(20);

UPDATE documents SET category = 'QUALIFICATION' WHERE owner_user_id IS NOT NULL;

ALTER TABLE documents ADD CONSTRAINT chk_documents_category_values
    CHECK (category IN ('QUALIFICATION', 'LIBRARY'));
ALTER TABLE documents ADD CONSTRAINT chk_documents_category_for_account
    CHECK ((owner_user_id IS NULL) = (category IS NULL));
