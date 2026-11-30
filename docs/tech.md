# Contrat API — Portail de Formation ADAC

> Source de vérité entre le front (Manon) et le back (Charlotte).
> Toute modification ici doit être répercutée dans les deux repos.
> Swagger UI : `http://localhost:8080/swagger-ui.html`

---

## Configuration

| | Valeur |
|---|---|
| Backend base URL | `http://localhost:8080/api` |
| Frontend base URL | `http://localhost:5173` (`app.frontend-url`, variable `APP_FRONTEND_URL` ; en prod, défaut `https://portail.adac.asso.fr`) : base des liens des e-mails |
| Auth | Cookie HttpOnly `jwt` — **pas de header Authorization** |
| Content-Type | `application/json` (sauf upload : `multipart/form-data`) |
| Axios config | `withCredentials: true` sur toutes les requêtes |

---

## Format d'erreur standard

```json
{
  "status": 400,
  "message": "Description de l'erreur",
  "details": ["détail 1", "détail 2"]
}
```

## Codes HTTP

| Situation | Code |
|---|---|
| Lecture réussie | 200 |
| Création réussie | 201 |
| Succès sans contenu | 204 |
| Données invalides | 400 |
| Non authentifié | 401 |
| Non autorisé (rôle insuffisant) | 403 |
| Ressource introuvable | 404 |
| Erreur serveur | 500 |
| Envoi d'un retour impossible (serveur de mail) — `POST /api/feedback` seulement | 503 |

---

## 1. Authentification

### POST /api/auth/login
Connexion — pose le cookie HttpOnly `jwt` sur succès.
```json
// Body
{ "email": "string", "password": "string" }

// 200 OK
{ "id": 1, "email": "string", "prenom": "string", "nom": "string",
  "role": "SUPER_ADMIN | ADMIN | STAGIAIRE", "isActive": true,
  "emailNotificationsEnabled": true }

// 401 — identifiants invalides
{ "status": 401, "message": "Identifiants invalides" }

// 403 — compte non activé
{ "status": 403, "message": "Compte non activé. Veuillez consulter vos emails." }

// 429 — 5 échecs sur ce couple email+IP en moins de 15 min (voir docs/ARCHI.md § Authentification)
{ "status": 429, "message": "Trop de tentatives. Réessayez dans 15 minutes." }
```

### POST /api/auth/logout
Déconnexion — expire le cookie. **Nécessite d'être authentifié** (cookie `jwt` valide) — pas dans
la liste des routes publiques (voir `docs/ARCHI.md` § Authentification).
```json
// 204 No Content
// 401 — pas de cookie valide
```

### POST /api/auth/activate
Activation du compte (premier accès après création par l'admin).
`newPassword` : 8-72 caractères, au moins une majuscule et un chiffre (validé côté serveur —
voir `docs/STORIES.md` US-002 AC-03 ; le frontend doit valider la même règle côté client).

Un code expiré, déjà utilisé, faux, **ou dont les 3 tentatives autorisées sont épuisées**
renvoient tous la **même** réponse 400 — volontairement indifférenciable, sans quoi une 429
distincte confirmerait qu'un compte existant a un code actif (voir `docs/ARCHI.md` §
Authentification). Contrairement à `/resend-activation` ci-dessous, `/activate` ne renvoie donc
jamais 429.
```json
// Body
{ "email": "string", "code": "string", "newPassword": "string" }

// 200 OK
{ "message": "Compte activé avec succès" }

// 400 — code invalide, expiré, ou tentatives épuisées (indifférenciable, voir ci-dessus)
{ "status": 400, "message": "Code invalide ou expiré" }
```

### POST /api/auth/resend-activation
Renvoie un nouveau code d'activation. Limité à 3 codes émis par utilisateur sur 15 minutes
(compteur indépendant de celui de `/activate` ci-dessus — voir docs/DB_MODEL.md §
activation_tokens). **Contrairement à `/forgot-password` ci-dessous**, le 429 est renvoyé tel
quel dès que la limite est atteinte pour un email connu — un email inconnu ou un compte déjà
activé/suspendu renvoie 200 sans rien faire, donc le 429 confirme qu'un compte existant et
pas-encore-activé a atteint sa limite (compromis assumé, voir `docs/ARCHI.md` §
Authentification).
```json
// Body
{ "email": "string" }

// 200 OK (même réponse si email connu ou inconnu — sécurité)
{ "message": "Si cet email existe, un code vous a été envoyé." }

// 429 — trop de codes envoyés récemment
{ "status": 429, "message": "Trop de demandes. Réessayez dans 15 minutes." }
```

### POST /api/auth/forgot-password
Demande de réinitialisation — envoie un email avec code. Limité à 3 codes / 15 min comme
resend-activation (même compteur, type `PASSWORD_RESET`), mais **la limite atteinte reste
invisible** : contrairement à `/resend-activation`, cet endpoint renvoie toujours 200, jamais
429 — sinon la réponse elle-même confirmerait qu'un compte existe et est actif.
```json
// Body
{ "email": "string" }

// 200 OK (même réponse si email connu, inconnu, ou rate-limité — sécurité)
{ "message": "Si cet email existe, un code vous a été envoyé." }
```

### POST /api/auth/reset-password
Réinitialisation du mot de passe. Même règle de mot de passe que `/activate` ci-dessus
(8-72 caractères, majuscule + chiffre). Même règle de 400 indifférenciable (invalide / expiré /
tentatives épuisées) que `/activate` — voir sa note ci-dessus ; jamais de 429 ici non plus.
```json
// Body
{ "email": "string", "code": "string", "newPassword": "string" }

// 200 OK
{ "message": "Mot de passe mis à jour avec succès" }

// 400 — code invalide, expiré, ou tentatives épuisées (indifférenciable)
{ "status": 400, "message": "Code invalide ou expiré" }
```

### GET /api/auth/me
Récupère l'utilisateur courant (vérifie si le cookie est valide).
```json
// 200 OK → UserResponse
// 401 → non authentifié
```

---

## 2. Utilisateurs

### GET /api/users/formateurs
Liste des formateurs.
- SUPER_ADMIN : tous (actifs + suspendus)
- ADMIN : actifs uniquement
```json
// Query params optionnels : ?active=true
// 200 OK → UserResponse[]
```

### POST /api/users/formateurs
Créer un formateur (SUPER_ADMIN uniquement). Déclenche l'email d'activation.
```json
// Body
{ "nom": "string", "prenom": "string", "email": "string" }

// 201 Created → UserResponse
// 409 — email déjà utilisé
{ "status": 409, "message": "Cet email est déjà utilisé" }
```

### GET /api/users/stagiaires
Liste des stagiaires.
- SUPER_ADMIN : tous (actifs + désactivés)
- ADMIN : actifs uniquement (filtre par défaut : ses formations)
```json
// Query params : ?active=true | ?formationId=1
// 200 OK → UserResponse[]
```

### POST /api/users/stagiaires
Créer un stagiaire (SUPER_ADMIN uniquement). Déclenche l'email d'activation. `formationIds`
(**obligatoire, au moins une formation** depuis NOTES-25) inscrit le stagiaire dans la même transaction : tout ou rien.
L'import Excel (`POST /api/users/import`) reste l'exception : il crée des stagiaires sans inscription.
```json
// Body
{ "nom": "string", "prenom": "string", "email": "string", "formationIds": [1, 2] }

// 201 Created → UserResponse
// 400 — `formationIds` absent ou vide (« Au moins une formation est obligatoire ») : rien n'est créé
// 400 — une des formations est archivée (« Formation archivée, inscription impossible ») : rien n'est créé
// 404 — une des formations est introuvable : rien n'est créé
// 409 — email déjà utilisé
```

### POST /api/users/import
Créer des comptes depuis un fichier Excel (SUPER_ADMIN uniquement, TICKET-051). **Ligne par ligne** :
chaque ligne valide crée un compte en attente d'activation et déclenche son email d'activation
(comme `POST /users/formateurs` et `/stagiaires`) ; une ligne invalide est rapportée dans `errors`
et ne crée rien. Aucune inscription à une formation.

Une ligne d'en-tête (ignorée), puis une ligne par compte, 200 lignes au plus :

| # | Colonne | Requis | Format |
|---|---|---|---|
| A | nom | oui | texte, 255 caractères max |
| B | prenom | oui | texte, 255 caractères max |
| C | email | oui | adresse email ; ni déjà utilisée par un compte, ni répétée dans le fichier (casse ignorée) |
| D | role | oui | `Formateur` \| `Stagiaire` (casse ignorée) |

```json
// Content-Type: multipart/form-data
// Body: file (fichier .xlsx, 2 Mo max)
// 200 OK → AccountImportResponse
{
  "created": [ /* UserResponse, dans l'ordre du fichier */ ],
  "errors": [ { "ligne": 3, "colonne": "email", "message": "e-mail déjà utilisé" } ]
}
// "ligne" = numéro de ligne Excel (l'en-tête est la ligne 1) ; "colonne" ∈ nom | prenom | email | role
// Messages : "valeur manquante", "adresse e-mail invalide", "valeur trop longue (255 caractères au maximum)",
//   "e-mail déjà utilisé", "e-mail déjà présent ligne N", "valeur invalide \"X\" (attendu Formateur ou Stagiaire)"
// 400 — fichier refusé en entier (ErrorResponse) : pas un .xlsx lisible, plus de 2 Mo,
//       plus de 200 lignes, ou aucun compte dans le fichier
// 403 — rôle insuffisant
```

### GET /api/users/{id}
Profil d'un utilisateur. Réservé à SUPER_ADMIN et ADMIN — un STAGIAIRE consulte son propre profil
via `PATCH /api/users/me` (pas de `GET /api/users/me` séparé pour l'instant), jamais celui d'un
tiers par id.
```json
// 200 OK → UserResponse
// 403 — appelant STAGIAIRE
// 404
```

### GET /api/users/{id}/inscriptions
Formations auxquelles un utilisateur est inscrit. **SUPER_ADMIN** : toutes. **ADMIN (formateur)** : seulement
celles qu'il anime, et seulement pour un stagiaire actif de l'une de ses formations (mêmes règles de visibilité
que `GET /api/users/{id}`).
```json
// 200 — [{ "id": 5, "formation": FormationResponse }]  (tableau vide si aucune inscription)
// 403 — appelant STAGIAIRE
// 404 — utilisateur inconnu ; pour un ADMIN, aussi un utilisateur qu'il ne peut pas voir
```

### PATCH /api/users/me
Modifier son propre profil (tous les rôles).
```json
// Body (tous les champs optionnels)
{ "emailNotificationsEnabled": true }

// 200 OK → UserResponse
```

> `emailNotificationsEnabled` est accepté et enregistré, mais **n'empêche plus l'envoi** depuis NOTES-04 : les notifications par e-mail partent toujours, pour tous les rôles (suivi Qualiopi, ind. 30). Le front n'affiche plus ce réglage.

### PATCH /api/users/me/password
Changer son propre mot de passe (tous les rôles).
```json
// Body
{ "oldPassword": "string", "newPassword": "string" }
// newPassword : 8 à 72 caractères, au moins une majuscule et un chiffre (même règle que /auth/activate)

// 204 No Content
// 400 — newPassword ne respecte pas la règle, ou body invalide
// 401 — non authentifié
// 403 — ancien mot de passe incorrect (volontairement pas 401 : le front traite 401 comme « session expirée »)
// 429 — 5 ancien mots de passe erronés en 15 min : verrou temporaire
```

### PUT /api/users/{id}
Modifier les infos d'un utilisateur (SUPER_ADMIN uniquement) — corriger un nom ou un email erroné.
N'importe quel rôle cible (stagiaire, formateur, ou un autre SUPER_ADMIN). Ne modifie jamais
`role` ni `isActive` (voir `deactivate`/`reactivate` pour ça).
```json
// Body (tous les champs optionnels)
{ "nom": "string", "prenom": "string", "email": "string" }

// 200 OK → UserResponse
// 409 — email déjà utilisé par un autre compte
{ "status": 409, "message": "Cet email est déjà utilisé" }
// 404
```
Si `email` est modifié et que le compte n'a jamais été activé, un nouveau code d'activation est
automatiquement renvoyé à la nouvelle adresse (aucun mail si le compte est déjà activé).

> **Effet de bord** : le JWT authentifie par email (voir § Configuration). Modifier l'email d'un
> compte déjà activé invalide silencieusement toutes ses sessions en cours — l'utilisateur doit se
> reconnecter. Comparaison insensible à la casse (`Jane@adac.fr` = `jane@adac.fr`) pour la
> détection de doublon, afin d'éviter deux comptes ne différant que par la casse. Voir
> `docs/ARCHI.md` — Authentification pour le risque résiduel accepté et sa justification.

### PATCH /api/users/{id}/deactivate
Désactiver / suspendre un compte (SUPER_ADMIN uniquement).
```json
// 200 OK → UserResponse
```

### PATCH /api/users/{id}/reactivate
Réactiver un compte (SUPER_ADMIN uniquement).
```json
// 200 OK → UserResponse
```

---

## 3. Catégories

Une formation appartient toujours à exactement une catégorie (`categoryId` obligatoire à la création).
Une catégorie ne se supprime jamais — uniquement activation/désactivation (voir `DB_MODEL.md`).

### GET /api/categories
Liste des catégories.
```json
// Query params : ?active=true   // ex : pour peupler le sélecteur de création de formation
// 200 OK → CategoryResponse[]
```

### POST /api/categories
Créer une catégorie (SUPER_ADMIN uniquement). Utilisé aussi depuis le bouton "Créer nouvelle
catégorie" du formulaire de création de formation.
```json
// Body
{ "nom": "string", "couleur": "#RRGGBB" }

// 201 Created → CategoryResponse
// 409 — nom déjà utilisé
{ "status": 409, "message": "Cette catégorie existe déjà" }
```

### PUT /api/categories/{id}
Modifier le nom et/ou la couleur d'une catégorie (SUPER_ADMIN uniquement) — ex : correction d'une
faute de frappe. Les formations déjà créées avec cette catégorie reflètent le nouveau nom/couleur
(pas de duplication, simple FK).
```json
// Body
{ "nom": "string", "couleur": "#RRGGBB" }

// 200 OK → CategoryResponse
// 409 — nom déjà utilisé par une autre catégorie
```

### PATCH /api/categories/{id}/activate
Réactiver une catégorie désactivée (SUPER_ADMIN uniquement).
```json
// 200 OK → CategoryResponse
```

### PATCH /api/categories/{id}/deactivate
Désactiver une catégorie (SUPER_ADMIN uniquement) — disparaît du sélecteur de création de
formation, mais reste inchangée sur les formations qui la référencent déjà.
```json
// 200 OK → CategoryResponse
```

### Types de document (TICKET-052)

Catalogue des pièces que les stagiaires fournissent (« Pièce d'identité », « Certificat médical »…), tenu par
la chargée de formation. Un type est **obligatoire ou facultatif**, éventuellement **sensible**, vaut pour
**toutes les formations** ou pour une ou plusieurs **catégories**, peut avoir un **délai** relatif aux dates de
la formation et une liste de **formats acceptés**. Un type ne se supprime jamais : on le désactive.
Cette tranche ne relie pas encore les documents déposés à un type (voir les tickets suivants).

Tous les endpoints de `/api/document-types` sont **SUPER_ADMIN uniquement** (`403` pour ADMIN et STAGIAIRE, `401` sans
session). La seule lecture ouverte aux autres rôles est `GET /api/formations/{id}/document-types` (ci-dessous).
Il n'y a pas de « obligatoire / facultatif » : tout type actif qui s'applique à une formation est une pièce à envoyer.
`providedBy` dit **qui** l'envoie : `STAGIAIRE` (pièce de son inscription) ou `ADAC` (pièce de la formation, déposée
par la chargée de formation ou le formateur).

```json
// DocumentTypeResponse
{
  "id": 4,
  "nom": "Certificat médical",
  "aide": "Moins de 3 mois",                 // nullable
  "isSensitive": true,
  "appliesToAllFormations": false,
  "categories": [ CategoryResponse ],        // vide si appliesToAllFormations ; triées par nom
  "deadlineDays": 7,                         // nullable, 0 à 365, avec deadlineAnchor
  "deadlineAnchor": "BEFORE_START",          // BEFORE_START | AFTER_END, nullable
  "allowedFormats": ["pdf", "jpg"],          // vide = règle générale (§ 6 : pdf, jpg, jpeg, png, docx, xlsx, 10 Mo)
  "providedBy": "STAGIAIRE",                 // STAGIAIRE | ADAC
  "isActive": true,
  "createdAt": "2026-11-20T09:00:00Z",
  "updatedAt": "2026-11-20T09:00:00Z"        // renseigné dès la création, comme pour les catégories
}
```

### GET /api/document-types
Liste des types, triés par nom (sans tenir compte de la casse ni des accents).
```json
// Query params : ?active=true   // seulement les types actifs
// 200 OK → DocumentTypeResponse[]
```

### GET /api/formations/{id}/document-types
Les types actifs à envoyer pour une formation, **des deux fournisseurs** (`providedBy` les distingue) : ceux de
« toutes les formations » et ceux liés à la catégorie de la formation, triés par nom (sans tenir compte de la casse ni des accents). Mêmes droits que `GET /api/formations/{id}` :
la chargée de formation, le formateur de cette formation (`404` pour une autre), le stagiaire inscrit (`403` sinon).
```json
// 200 OK → DocumentTypeResponse[]
```

### POST /api/document-types
Créer un type.
```json
// Body (isSensitive et appliesToAllFormations obligatoires)
{
  "nom": "string",                    // 255 au plus
  "aide": "string",                   // optionnel, 500 au plus
  "isSensitive": false,
  "appliesToAllFormations": false,
  "categoryIds": [1, 2],              // requis (non vide) si appliesToAllFormations=false, vide sinon
  "deadlineDays": 7,                  // optionnel, 0 à 365 ; avec deadlineAnchor, ou aucun des deux
  "deadlineAnchor": "BEFORE_START",   // BEFORE_START | AFTER_END
  "allowedFormats": ["pdf", "jpg"],   // optionnel ; pdf, jpg, jpeg, png, docx, xlsx ; vide = règle générale
  "providedBy": "ADAC"                // optionnel, STAGIAIRE | ADAC ; absent = STAGIAIRE
}

// 201 Created → DocumentTypeResponse
// 400 — nom vide ou trop long, aide trop longue, drapeau manquant, délai incomplet ou hors bornes, format inconnu,
//       providedBy inconnu,
//       catégories données avec appliesToAllFormations=true, ou aucune catégorie avec appliesToAllFormations=false
// 404 — une des catégories est inconnue
// 409 — nom déjà utilisé (casse ignorée)
{ "status": 409, "message": "Ce type de document existe déjà" }
```

### PUT /api/document-types/{id}
Modifier un type : **remplace tous les champs** (même corps que `POST`) ; `isActive` n'est pas touché. Les
formations déjà en cours reflètent le changement (le catalogue est lu en direct).
```json
// 200 OK → DocumentTypeResponse
// 400/404 — mêmes cas que POST, plus 404 si le type est inconnu
// 409 — nom déjà utilisé par un autre type
```

### PATCH /api/document-types/{id}/activate
Réactiver un type désactivé (idempotent).
```json
// 200 OK → DocumentTypeResponse
// 404 — type inconnu
```

### PATCH /api/document-types/{id}/deactivate
Désactiver un type (idempotent) ; il n'est plus proposé, mais les documents déjà déposés sont conservés.
```json
// 200 OK → DocumentTypeResponse
// 404 — type inconnu
```

---

## 4. Formations

### GET /api/formations
Liste des formations. Périmètre non filtrable (pas de `?mine`/`?formateurId` — TICKET-022 review :
retirés du contrat, jamais implémentés) :
- SUPER_ADMIN : toutes (actives + archivées)
- ADMIN : uniquement les siennes (celles où il est `formateur`), tous statuts
- STAGIAIRE : uniquement les formations où il est inscrit
```json
// Query params : ?status=ACTIVE|ARCHIVED | ?categoryId=1 — filtrent à l'intérieur du périmètre ci-dessus
// 200 OK → FormationResponse[]
```
> `?categoryId` filtre par catégorie — disponible pour SUPER_ADMIN et ADMIN.

### POST /api/formations
Créer une formation (SUPER_ADMIN uniquement).
```json
// Body
{
  "intitule": "string",
  "description": "string",  // optionnel, nullable
  "dateDebut": "2026-03-10",
  "dateFin": "2026-03-12",
  "modalite": "VISIO | PRESENTIEL | MIXTE",
  "categoryId": 1,          // obligatoire
  "formateurId": 2          // nullable — si null : Super Admin auto-assigné
}

// 201 Created → FormationResponse
// 400 — categoryId manquant ou introuvable, ou formateurId n'est pas un formateur actif
//       (STAGIAIRE ou compte désactivé)
```

### POST /api/formations/import
Import Excel (SUPER_ADMIN uniquement). Tout ou rien : une seule ligne invalide rejette tout le
fichier (400 listant chaque erreur ligne/colonne), aucune formation créée.

> **Colonnes — placeholder** (voir mémoire projet `ticket-023-excel-import-blocked`) : Charlotte
> n'a pas encore le fichier réel du client, ce schéma sera corrigé dès qu'elle l'aura. Une ligne
> d'en-tête (ignorée), puis une ligne par formation :
>
> | # | Colonne | Requis | Format |
> |---|---|---|---|
> | A | intitule | oui | texte |
> | B | description | non | texte |
> | C | dateDebut | oui | `AAAA-MM-JJ` ou cellule date Excel |
> | D | dateFin | oui | `AAAA-MM-JJ` ou cellule date Excel |
> | E | modalite | oui | `VISIO`\|`PRESENTIEL`\|`MIXTE` |
> | F | categorie | oui | nom exact d'une catégorie existante |
> | G | formateur | non | email d'un formateur actif ; vide → Super Admin auto-assigné |

```
// Content-Type: multipart/form-data
// Body: file (fichier .xlsx)
// 201 Created → FormationResponse[]
// 400 — format fichier invalide (pas un .xlsx), ou une/plusieurs lignes invalides
//       (categorie/formateur introuvable, date invalide, modalite invalide, colonne requise vide)
```

### GET /api/formations/{id}
Détail d'une formation. Même périmètre que la liste : SUPER_ADMIN voit tout, ADMIN uniquement ses
propres formations (404 sinon — même raisonnement que `GET /api/users/{id}`, un statut qui ne
confirme pas l'existence à quelqu'un qui n'a pas le droit de la voir), STAGIAIRE uniquement s'il y
est inscrit (403).
```json
// 200 OK → FormationResponse (liste des inscrits et documents : pas encore dans cette réponse,
//           voir TICKET-023/026)
// 403 — STAGIAIRE non inscrit
// 404 — inconnue, ou ADMIN non-formateur de cette formation
```

### PUT /api/formations/{id}
Modifier une formation (SUPER_ADMIN uniquement).
```json
// Body (tous les champs optionnels)
{
  "intitule": "string",
  "description": "string",
  "dateDebut": "2026-03-10",
  "dateFin": "2026-03-12",
  "modalite": "VISIO | PRESENTIEL | MIXTE",
  "categoryId": 1,
  "formateurId": 2
}
// 200 OK → FormationResponse
// 400 — formation archivée (modification impossible), categoryId introuvable, formateurId invalide,
//       ou dateFin avant dateDebut
// 404
// 409 — verrou optimiste (modifiée entre-temps par une autre requête, ex. concurrent avec
//       PATCH .../archive) — recharger et réessayer
```

### PATCH /api/formations/{id}/archive
Archiver une formation (SUPER_ADMIN uniquement).
```json
// 200 OK → FormationResponse (status: "ARCHIVED")
```

### PATCH /api/formations/{id}/formateur
> Pas encore implémenté (TICKET-022 ne couvre que `PUT /api/formations/{id}`, qui accepte déjà
> `formateurId` — un endpoint dédié reste à faire si le produit en a besoin séparément).

Assigner un formateur (SUPER_ADMIN uniquement).
```json
// Body
{ "formateurId": 2 }   // null → Super Admin auto-assigné

// 200 OK → FormationResponse
```

---

## 5. Inscriptions

### GET /api/formations/{id}/inscriptions
Liste des stagiaires inscrits à une formation. **SUPER_ADMIN/ADMIN uniquement** — jamais STAGIAIRE,
même inscrit (review, TICKET-023 : `InscriptionResponse.stagiaire` inclut l'email de chaque
inscrit, donc autoriser un STAGIAIRE reviendrait à donner l'email de tous ses co-inscrits). ADMIN
reste scopé à ses propres formations (404 sinon), même règle que `GET /api/formations/{id}`.
```json
// 200 OK → InscriptionResponse[]
// 403 — rôle insuffisant (STAGIAIRE)
// 404 — formation inconnue, ou ADMIN non-formateur de cette formation
```

### POST /api/formations/{id}/inscriptions
Inscrire un stagiaire (SUPER_ADMIN uniquement). `stagiaireId` doit être un compte `STAGIAIRE`
existant et non suspendu (404 sinon, même traitement qu'un id inconnu). Un compte **jamais activé**
(créé, en attente d'activation) peut être inscrit, pour l'inscrire dès sa création ; un compte
suspendu (inactif après avoir été activé) ne le peut pas.
```json
// Body
{ "stagiaireId": 5 }

// 201 Created → InscriptionResponse
// 400 — formation archivée
// 404 — formation ou stagiaire introuvable, ou stagiaire suspendu
// 409 — déjà inscrit
```

Chaque inscription crée une notification `FORMATION_ENROLLED` pour le stagiaire (voir §8), même s'il n'a jamais activé son compte. Idem pour chaque formation de `POST /api/users/stagiaires`. Rien à la désinscription.

### DELETE /api/formations/{id}/inscriptions/{stagiaireId}
Désinscrire un stagiaire (SUPER_ADMIN uniquement). Idempotent : désinscrire un stagiaire qui ne
l'était pas renvoie quand même 204. **Les documents de l'inscription sont supprimés avec elle**
(lignes et fichiers du stockage, définitivement) ; un fichier qui ne se supprime pas du stockage est
journalisé sans faire échouer la désinscription. Refusé sur une formation archivée.
```json
// 204 No Content
// 404 — formation inconnue
// 409 — formation archivée (« Formation archivée, désinscription impossible »)
```

---

## 6. Documents

Un document est rattaché à **exactement une** cible : une formation (`formationId`), une inscription (`inscriptionId`) ou le compte d'un formateur (`userId`, section « Parcours et qualifications » : CV, diplômes — indicateur Qualiopi 21, NOTES-07 du front). Droits sur un compte formateur : `SUPER_ADMIN` sur tout compte formateur ; `ADMIN` sur son propre compte seulement (y compris un fichier qu'y a déposé la chargée de formation) ; tout autre appelant `403`. `userId` d'un compte inconnu → `404` ; d'un compte qui n'est pas `ADMIN` → `400`.

Les fichiers d'un compte ont une **catégorie** (`category`, NOTES-08 du front) : `QUALIFICATION` (« Parcours et qualifications », valeur prise quand `category` est absent) ou `LIBRARY` (« Supports à envoyer » : ce que le formateur garde pour l'envoyer dans ses formations, voir `POST /api/documents/{id}/copies`). Mêmes droits pour les deux catégories. `category` avec `formationId` ou `inscriptionId`, ou une valeur inconnue → `400`.

### GET /api/documents
Liste des documents selon le contexte.
```json
// Query params : ?formationId=1 | ?inscriptionId=3 | ?userId=12 — exactement un
//   avec ?userId : ?category=QUALIFICATION (défaut) | LIBRARY — seuls les fichiers de cette catégorie
// 200 OK → DocumentResponse[]
// 400 — aucun ou plusieurs paramètres ; userId qui n'est pas un formateur ; category sans userId, ou inconnue
// 403 — userId : ni la chargée de formation ni le formateur lui-même
// 404 — userId : compte inconnu
```

### POST /api/documents
Uploader un document.
```
// Content-Type: multipart/form-data
// Body:
//   file: File
//   formationId: number (nullable)
//   inscriptionId: number (nullable)
//   userId: number (nullable) — compte d'un formateur
//   — exactement un des trois doit être renseigné
//   category: 'QUALIFICATION' | 'LIBRARY' (nullable) — avec userId seulement ; QUALIFICATION si absent

// Rôles :
//   SUPER_ADMIN → formationId, inscriptionId ou userId (tout compte formateur)
//   ADMIN → formationId (ses formations) ou userId (son propre compte)
//   STAGIAIRE → inscriptionId uniquement (ses inscriptions)

// Dépôt d'un formateur sur son propre compte, catégorie QUALIFICATION : notification QUALIFICATION_UPLOADED
// à chaque SUPER_ADMIN actif, dans la cloche seulement (aucun e-mail) — voir § 8. Dépôt de la chargée, ou
// d'un support (LIBRARY) : aucune notification.

// 201 Created → DocumentResponse
// Formats acceptés : pdf, jpg, jpeg, png, docx, xlsx — 10 Mo max
// 400 — type de fichier non autorisé ou taille dépassée ; category sans userId, ou inconnue
// 403 — droits insuffisants
// 404 — formation, inscription ou compte inconnu
// 409 — formation archivée, ou compte formateur suspendu (inactif après une activation ; un compte
//       jamais activé accepte les dépôts)
```

### POST /api/documents/{id}/copies
Envoyer un support (document `LIBRARY` d'un compte formateur) dans une formation, en **copie indépendante** (NOTES-08 du front) : un nouveau document de la formation, même fichier et même nom, déposé par l'appelant. Supprimer le support ne touche pas la copie ; un support peut être envoyé dans plusieurs formations (un appel par formation). La copie suit les règles d'un dépôt sur la formation, notification `DOCUMENT_UPLOADED` aux inscrits (et son e-mail, § 8) comprise. Un compte formateur suspendu n'empêche pas l'envoi.
```json
// Body : { "formationId": 7 }   // requis
// Rôles : l'appelant doit pouvoir lire le support (SUPER_ADMIN, ou le formateur propriétaire) et déposer
//   sur la formation (SUPER_ADMIN : toutes ; ADMIN : ses formations)
// 201 Created → DocumentResponse (la copie : formationId renseigné, userId et category null)
// 400 — formationId absent ; le document n'est pas un support (LIBRARY)
// 403 — support d'un autre compte, ou formation d'un autre formateur
// 404 — document ou formation inconnus
// 409 — formation archivée
```

### GET /api/documents/{id}/download
Télécharger un fichier.
```
// 200 OK — flux binaire (Content-Type selon mimeType)
// 403 — accès non autorisé
// 404
```

### DELETE /api/documents/{id}
Supprimer un document (SUPER_ADMIN : tous ; ADMIN : uniquement ses propres uploads, quelle que soit
la formation, et tous les fichiers de son propre compte ; STAGIAIRE : uniquement ses propres uploads).
Téléchargement et suppression d'un fichier de compte suivent les droits du compte ; un compte suspendu
garde ses fichiers.
```json
// 204 No Content
// 403 — STAGIAIRE ou ADMIN sur un document qu'il n'a pas lui-même uploadé
// 404 — document inconnu
// 409 — formation archivée (suppression refusée)
```

---

## 7. Messagerie

### GET /api/messages
Liste des conversations (derniers messages de chaque fil).
```json
// 200 OK → ConversationResponse[]
// Triées par date DESC (plus récent en premier)
```
Chaque conversation porte `formations` : les formations de l'autre participant (celles où un stagiaire est
inscrit, celles qu'un formateur anime ; aucune pour une chargée de formation), **limitées à celles que
l'appelant peut voir** : toutes pour SUPER_ADMIN, celles qu'il anime pour ADMIN, celles où il est inscrit
pour STAGIAIRE. Triées par intitulé. Sert au filtre « Formation » de la messagerie (NOTES-06 du front).

> Les conversations archivées par l'appelant sont incluses, avec `archived: true` (le client les range à part).

### GET /api/messages/recipients
Liste des utilisateurs que l'appelant peut contacter (mêmes règles de rôle que `POST /send`, l'appelant est exclu).
```json
// 200 — UserResponse[]
```

### PATCH /api/messages/conversations/{conversationId}/read
Marque comme lus tous les messages non lus reçus de l'autre participant (`conversationId` = id de cet utilisateur). Idempotent.
```json
// 204 No Content
// 404 — utilisateur inconnu
```

### PATCH /api/messages/conversations/{conversationId}/archive
Archive la conversation **pour l'appelant seulement** : l'autre participant la voit toujours. Un nouveau message
ne la désarchive pas, et l'archivage ne marque rien comme lu. Idempotent.
```json
// 204 No Content
// 404 — utilisateur inconnu
```

### PATCH /api/messages/conversations/{conversationId}/unarchive
Remet la conversation dans la liste principale de l'appelant. Idempotent (`204` aussi si elle n'était pas archivée).
```json
// 204 No Content
// 404 — utilisateur inconnu
```

### GET /api/messages/{conversationId}
Tous les messages d'un fil de conversation.
```json
// 200 OK → MessageResponse[]
// Triés par date ASC
```
> `conversationId` = l'`id` (userId) de l'autre participant — **pas** une entité `Conversation` distincte,
> aucune table dédiée en base. Un fil = tous les messages échangés entre l'utilisateur courant et cet
> utilisateur (calculé côté backend en filtrant `messages`/`message_recipients` sur cette paire). Voir
> `DB_MODEL.md` — Décisions 3NF.

### POST /api/messages/send
Envoyer un message individuel ou groupé.
```json
// Body — message individuel
{
  "recipientIds": [3],
  "content": "string"
}

// Body — message groupé avec filtre (TICKET-030)
{
  "content": "string",
  "filter": {
    "type": "FORMATION",         // FORMATION | MISSING_DOCS | MANUAL
    "formationId": 1,            // requis si type=FORMATION
    "userIds": [4, 7],           // requis (non vide) si type=MANUAL — "sélection libre"
    "excludedUserIds": [9]       // optionnel, tout type : ces personnes sont retirées des destinataires résolus
  }
}

// 201 Created → MessageResponse (recipients = tous les destinataires résolus, isGroup: true)
// Exactement un des deux : recipientIds (individuel) ou filter (groupé).
//
// Rôles par filter.type :
//   FORMATION     → SUPER_ADMIN (n'importe quelle formation) ou ADMIN (ses formations uniquement)
//   MISSING_DOCS  → SUPER_ADMIN uniquement. "Documents manquants" = stagiaire dont AUCUNE
//                    inscription n'a de document ciblé (aucune notion de "document requis" par
//                    type dans ce schéma — voir docs/DB_MODEL.md) ; toutes formations confondues,
//                    pas de formationId.
//   MANUAL        → SUPER_ADMIN uniquement
//
// Qui reçoit un message groupé (pour tous les rôles) : les comptes actifs ET les comptes jamais activés (le
// message les attend dans leur fil et leur cloche, ils le voient à la première connexion). Les comptes
// SUSPENDUS (activés un jour, puis désactivés) n'en reçoivent pas. Un envoi individuel garde sa règle propre.
//
// 400 — recipientIds/filter : ni l'un ni l'autre, ou les deux ; recipientIds sans exactement un
//       élément ; formationId manquant pour FORMATION ; userIds manquant/vide pour MANUAL ; ou le
//       filtre ne résout aucun destinataire (exclusions comprises : tout exclure donne 400)
// 403 — le rôle de l'appelant ne peut pas écrire à ce destinataire (individuel) ; STAGIAIRE sur
//       FORMATION ; ADMIN/STAGIAIRE sur MISSING_DOCS/MANUAL
// 404 — destinataire (individuel) ou un des userIds (MANUAL) introuvable ; formation introuvable
//       OU ADMIN sur la formation d'un autre formateur pour FORMATION (même 404 dans les deux cas
//       — voir GET /api/formations/{id} : un 403 confirmerait l'existence de la formation à
//       quelqu'un qui n'a pas le droit de la voir)
```

### GET /api/messages/group/preview
Prévisualiser les destinataires d'un envoi groupé, sans envoyer (US-014 AC-03). Mêmes règles de
rôle/filtre que la branche groupée de `POST /api/messages/send` ci-dessus.
```json
// Query params : ?filterType=FORMATION&formationId=1 | ?filterType=MISSING_DOCS
//              | ?filterType=MANUAL&userIds=4&userIds=7
// 200 OK → UserResponse[] — un groupe qui ne résout personne répond 200 avec [] (contrairement à l'envoi,
//          qui répond 400 : l'aperçu sert justement à voir qu'il est vide)
// 400/403/404 — mêmes règles que POST /api/messages/send (branche groupée) pour les paramètres manquants,
//          le rôle de l'appelant et la formation introuvable
```

### PATCH /api/messages/{id}/read
Marquer un message comme lu — un seul message, pas tout le fil de conversation.
```json
// 200 OK
```

---

## 8. Notifications

> `entityType = 'MESSAGE'` : `entityId` est l'id de l'**autre participant** de la conversation
> (= le `conversationId` de `GET /api/messages/{conversationId}`), **pas** l'id du message lui-même
> — il n'existe pas d'endpoint pour récupérer un message unique, donc la navigation "cliquer la
> notification" doit rouvrir le fil, pas un message isolé (TICKET-029).

**Types** : `NEW_MESSAGE` (tout message reçu, groupé compris), `DOCUMENT_UPLOADED` (document déposé sur une formation ou pour un stagiaire), `FORMATION_ENROLLED` (inscription à une formation : « Vous êtes inscrit(e) à la formation « Intitulé » du jj/mm/aaaa », `entityType = 'FORMATION'`). `FORMATION_UPDATED` existe mais rien ne le crée. `QUALIFICATION_UPLOADED` (un formateur a déposé un fichier de la catégorie `QUALIFICATION` sur son compte ; un support `LIBRARY` ne notifie personne : « Prénom Nom a ajouté un fichier à son parcours et ses qualifications », `entityType = 'USER'`, `entityId` = id du formateur ; destinataires : les `SUPER_ADMIN` actifs).

**E-mail** : chaque notification part aussi par e-mail à son destinataire (**sauf le type `QUALIFICATION_UPLOADED`**, qui reste dans la cloche), quel que soit son rôle et `emailNotificationsEnabled`, **sauf** à un compte suspendu (inactif après une activation ; un compte jamais activé les reçoit) et s'il a déjà une notification non lue (et non retirée de la cloche) du même `type`, `entityType` et `entityId` : un seul e-mail tant qu'il n'a pas lu. L'e-mail reprend `content` et un bouton « Ouvrir le portail » vers la page concernée (`/messages/{entityId}`, `/formations/{entityId}`, `/admin/formateurs/{entityId}`, sinon `/notifications`), jamais le corps d'un message. Il part après le commit, hors du fil de la requête : un échec d'envoi est journalisé et ne fait jamais échouer l'action.

### GET /api/notifications
Toutes les notifications (page plein écran — conservées, non supprimables).
```json
// Query params : ?read=true|false | ?sort=date
// 200 OK → NotificationResponse[] — capé aux 200 plus récentes (TICKET-033, review sécurité :
//          la table ne purge jamais, seul deletedFromBell masque de la cloche — pas de pagination
//          au-delà de ce plafond pour l'instant)
```

### GET /api/notifications/unread
Notifications non lues (pour la cloche).
```json
// 200 OK
{ "count": 3, "notifications": NotificationResponse[] }
// "notifications" capé aux 50 plus récentes ; "count" reste le total réel même au-delà (TICKET-033)
```
> Appelé par **polling** côté frontend (toutes les 30-60s) — pas de WebSocket/SSE. Choix volontaire pour
> rester cohérent avec `INFRASTRUCTURE.md` (pas de connexion persistante à maintenir, pas de complexité
> serveur additionnelle pour ce volume d'utilisateurs).

### PATCH /api/notifications/{id}/read
Marquer une notification comme lue.
```json
// 200 OK → NotificationResponse
```

### PATCH /api/notifications/read-all
Marquer toutes les notifications comme lues.
```json
// 200 OK
```

### DELETE /api/notifications/{id}
Supprimer de la cloche (uniquement — la notification reste dans l'historique).
```json
// 204 No Content
```

---

## 9. Retours (bouton « Envoyer un retour »)

### POST /api/feedback
Envoyer un bug ou une suggestion au développeur, par email. **Rien n'est stocké** (ni base, ni
stockage de fichiers, ni journal applicatif).
```
// Content-Type: multipart/form-data
// Body:
//   type: "BUG" | "SUGGESTION" (casse indifférente)
//   message: string — 10 à 2000 caractères après suppression des espaces de début et de fin
//   page: string — chemin de la page, sans paramètres (indicatif, tronqué à 500 caractères)
//   userAgent: string — navigateur (indicatif, tronqué à 500 caractères)
//   viewport: string — taille de fenêtre, ex. "1280x720" (indicatif, tronqué à 500 caractères)
//   appVersion: string — version du front (indicatif, tronqué à 500 caractères)
//   screenshot: File (facultatif) — png, jpeg ou webp d'après la signature du fichier, 3 Mo max

// Rôles : SUPER_ADMIN, ADMIN. L'auteur (nom, email, rôle) est l'utilisateur de session ;
// toute partie "email" ou "role" envoyée par le client est ignorée.

// 201 Created — pas de corps, l'email est parti
// 400 — type invalide :            "Type de retour invalide (Bug ou Suggestion)"
//       message hors limites :     "Le message doit contenir entre 10 et 2000 caractères"
//       image trop lourde :        "Image trop lourde (3 Mo maximum)"
//       image d'un autre format :  "Format d'image non autorisé (png, jpeg ou webp)"
// 401 — non authentifié
// 403 — STAGIAIRE
// 413 — requête au-delà de la limite globale d'upload (20 Mo) : "Fichier trop volumineux"
// 429 — plus de 10 retours en une heure glissante pour cet utilisateur :
//       "Trop de retours envoyés. Réessayez dans une heure."
//       (compteur en mémoire, remis à zéro au redémarrage ; un envoi en échec ne compte pas)
// 503 — l'email n'a pas pu partir (serveur de mail, destinataire non configuré) :
//       "Envoi impossible pour le moment, réessayez plus tard."
```
Email envoyé : à `FEEDBACK_RECIPIENT` (propriété `app.feedback.recipient`, vide par défaut — chaque
envoi répond alors 503), expéditeur `MAIL_FROM`, `Reply-To` = email de l'auteur, sujet
`[ADAC][Bug|Suggestion] Prénom Nom — <page>`, corps HTML avec tous les champs échappés, capture en
pièce jointe (`capture.png|jpg|webp`).

---

## DTOs

### UserResponse
| Champ Java | Type Java | Type JS | Notes |
|---|---|---|---|
| id | Long | number | |
| email | String | string | |
| nom | String | string | |
| prenom | String | string | |
| role | Role (enum) | `'SUPER_ADMIN' \| 'ADMIN' \| 'STAGIAIRE'` | |
| isActive | boolean | boolean | |
| activated | boolean | boolean | `true` si le compte a déjà été activé au moins une fois. `isActive=false` + `activated=false` → « Jamais activé » (action : renvoyer le code) ; `isActive=false` + `activated=true` → « Suspendu » (action : réactiver) |
| emailNotificationsEnabled | boolean | boolean | conservé pour compatibilité ; sans effet sur l'envoi des notifications depuis NOTES-04 (voir `PATCH /api/users/me`) |
| createdAt | LocalDateTime | string | ISO 8601 |

### CategoryResponse
| Champ Java | Type Java | Type JS | Notes |
|---|---|---|---|
| id | Long | number | |
| nom | String | string | |
| couleur | String | string | `"#RRGGBB"` |
| isActive | boolean | boolean | |
| createdAt | LocalDateTime | string | ISO 8601 |

### FormationResponse
| Champ Java | Type Java | Type JS | Notes |
|---|---|---|---|
| id | Long | number | |
| intitule | String | string | |
| description | String (nullable) | `string \| null` | |
| dateDebut | LocalDate | string | `"2026-03-10"` |
| dateFin | LocalDate | string | `"2026-03-12"` |
| modalite | Modalite (enum) | `'VISIO' \| 'PRESENTIEL' \| 'MIXTE'` | |
| status | FormationStatus (enum) | `'ACTIVE' \| 'ARCHIVED'` | |
| category | CategoryResponse | CategoryResponse | toujours renseigné, même si `category.isActive` est `false` |
| formateur | UserResponse | UserResponse | peut être le Super Admin |
| inscriptionsCount | int | number | calculé |
| inscriptionId | Long (nullable) | `number \| null` | renseigné uniquement pour un STAGIAIRE inscrit (son propre id d'inscription, à passer à `POST /api/documents` et `GET /api/documents?inscriptionId=`) ; `null` pour SUPER_ADMIN et ADMIN |
| createdAt | LocalDateTime | string | ISO 8601 |

### InscriptionResponse
| Champ Java | Type Java | Type JS | Notes |
|---|---|---|---|
| id | Long | number | |
| stagiaire | UserResponse | UserResponse | |
| formation | FormationResponse | FormationResponse | |
| inscritLe | LocalDateTime | string | ISO 8601 |

### DocumentResponse
| Champ Java | Type Java | Type JS | Notes |
|---|---|---|---|
| id | Long | number | |
| fileName | String | string | nom original |
| fileSize | Long | number | en octets |
| mimeType | String | string | ex: `application/pdf` |
| uploadedBy | UploaderResponse | `{ id, prenom, nom }` | uniquement ces 3 champs (pas d'e-mail ni de rôle) ; le téléchargement passe par `GET /api/documents/{id}/download` |
| formationId | Long (nullable) | `number \| null` | |
| inscriptionId | Long (nullable) | `number \| null` | |
| userId | Long (nullable) | `number \| null` | compte formateur propriétaire (« Parcours et qualifications » ou support à envoyer) ; `null` pour un document de formation ou d'inscription |
| category | DocumentCategory (nullable) | `'QUALIFICATION' \| 'LIBRARY' \| null` | catégorie d'un document de compte ; `null` pour un document de formation ou d'inscription |
| createdAt | LocalDateTime | string | ISO 8601 |

### MessageResponse
| Champ Java | Type Java | Type JS | Notes |
|---|---|---|---|
| id | Long | number | |
| content | String | string | |
| sender | UserResponse | UserResponse | |
| recipients | List\<UserResponse\> | UserResponse[] | |
| isGroup | boolean | boolean | |
| readAt | LocalDateTime (nullable) | `string \| null` | ISO 8601 |
| createdAt | LocalDateTime | string | ISO 8601 |

### ConversationResponse
| Champ Java | Type Java | Type JS | Notes |
|---|---|---|---|
| conversationId | Long | number | = `userId` de l'autre participant, pas un ID de table dédiée |
| participant | UserResponse | UserResponse | l'autre personne |
| lastMessage | MessageResponse | MessageResponse | |
| unreadCount | int | number | |
| formations | List<ConversationFormationResponse> | ConversationFormationResponse[] | formations de l'autre participant visibles par l'appelant, triées par intitulé ; `[]` si aucune |
| archived | boolean | boolean | `true` si l'appelant a archivé cette conversation (propre à chacun) |

### ConversationFormationResponse
| Champ Java | Type Java | Type JS | Notes |
|---|---|---|---|
| id | Long | number | |
| intitule | String | string | |
| status | FormationStatus (enum) | string | `'ACTIVE'` ou `'ARCHIVED'` |
| dateDebut | LocalDate | string | `YYYY-MM-DD` |
| dateFin | LocalDate | string | `YYYY-MM-DD` |

### NotificationResponse
| Champ Java | Type Java | Type JS | Notes |
|---|---|---|---|
| id | Long | number | |
| type | NotificationType (enum) | string | `'NEW_MESSAGE'`, `'DOCUMENT_UPLOADED'`, `'FORMATION_ENROLLED'`, `'QUALIFICATION_UPLOADED'` (`'FORMATION_UPDATED'` jamais créé) ; une valeur inconnue doit rester affichable |
| content | String | string | texte lisible ex: "Nouveau message de Marie" |
| entityType | EntityType (enum) | string | `'FORMATION' \| 'MESSAGE' \| 'USER'` (`USER` : `entityId` = id d'un formateur) |
| entityId | Long | number | pour la navigation |
| isRead | boolean | boolean | |
| createdAt | LocalDateTime | string | ISO 8601 |

---

## Conventions

- **Dates** : ISO 8601 — `LocalDate` → `"2026-03-10"` / `LocalDateTime` → `"2026-03-10T14:30:00"`
- **IDs** : `Long` Java → `number` JavaScript
- **Enums** : `UPPER_CASE` Java → string literal JavaScript
- **Listes vides** : retourner `[]` jamais `null`
- **Auth** : cookie HttpOnly `jwt` — Axios doit avoir `withCredentials: true`
- **Pagination** : non prévue en V1 (volumétrie faible)

---

_Contrat API créé le 2026-08-21 — toute modification doit être validée par Charlotte ET Manon_
