# Rapport de passation d'un ticket backend

Utiliser ce rapport pour interrompre ou reprendre un ticket entre Claude Code et Codex. Il doit être enregistré avant le commit du ticket, après la mise à jour des critères, tests et statuts. Le hash du commit, lorsqu'il existe, est affiché dans la réponse finale et n'impose pas de modifier ce rapport.

## État à enregistrer

```md
## Ticket <ID> — <titre>

- Outil ayant préparé le rapport : Claude Code | Codex
- Branche et HEAD observés : <branche> / <hash>
- Statut de la fiche et de docs/TICKETS.md : <statut>
- Dépendances vérifiées : <résultat>
- Travail réalisé : <résumé factuel>
- Tests exécutés : <commande et résultat>
- Revue : <portée, constats BLOCKING/CRITICAL/SUGGESTION et corrections>
- Documentation mise à jour : <fichiers>
- État Git observé : <indexé, non indexé, non suivi ; séparer les changements étrangers>
- Étape suivante : <action précise ou raison d'arrêt>
- Risques, divergences ou décisions attendues : <liste>
```

## Reprise

L'agent qui reprend lit ce rapport, puis exécute l'inspection complète définie dans `docs/BACKEND_WORKFLOW.md` : branche, HEAD, index, modifications non indexées, fichiers non suivis, ticket, dépendances et pertinence des résultats de tests. Le rapport ne remplace pas ces vérifications.

Conserver la branche et les changements existants. Préserver les changements étrangers lorsqu'ils ne chevauchent pas le ticket. Demander une décision seulement si les fichiers du ticket ont été modifiés concurremment, si les changements se chevauchent, ou si l'état ne permet pas une reprise fiable. Présenter le plan de reprise et attendre sa validation avant toute action.

## Historique des passations

## Ticket 029 — Messagerie individuelle

- Outil ayant préparé le rapport : Claude Code
- Branche et HEAD observés : feature/messagerie / HEAD initial 5b37f62
- Statut de la fiche et de docs/TICKETS.md : Done (les deux, cohérents)
- Dépendances vérifiées : TICKET-005 (Done)
- Anomalie : le rapport de passation obligatoire n'avait pas été enregistré avant le commit
  5b37f62 (le workflow partagé docs/BACKEND_WORKFLOW.md / docs/AGENT_HANDOFF.md n'existait pas
  encore au moment de ce commit). 5b37f62 n'a pas été amendé ; cette entrée régularise le
  rapport après coup, dans un commit documentaire séparé.
- Travail réalisé : endpoints de messagerie individuelle (GET /api/messages, GET
  /api/messages/{conversationId}, POST /api/messages/send limité à un seul destinataire,
  PATCH /api/messages/{id}/read sur un seul message) ; MessageController, MessageService/Impl,
  NotificationService/Impl (slice minimale en avance sur TICKET-033) ; UnauthorizedException et
  BadRequestException. Revue branch-wide (4 agents) ayant trouvé et corrigé 6 CRITICAL : oracle
  d'énumération d'utilisateurs (404 vs 403 sur destinataire/conversation inconnus, désormais
  indistinguables), contenu de notification pouvant dépasser la colonne DB et notify() couplé à
  la même transaction que l'envoi (découplé via TransactionSynchronization, tronqué à 255
  caractères), N+1 sur GET /api/messages (remplacé par deux requêtes batchées), crash
  Collectors.toMap sur un message multi-destinataires, DTO dupliqué dans sendMessage,
  markAsRead non idempotent.
- Tests exécutés : `mvn test` — 216/216 GREEN (73 nouveaux tests pour ce ticket)
- Revue : review-code branch-wide (clean-code, security, backend, tests — 4 agents Opus) ; les 6
  CRITICAL ci-dessus corrigés et re-testés (GREEN confirmé après correctifs) ; SUGGESTIONS
  partiellement appliquées (élément `null` dans recipientIds → 400, corrigé ; pagination et
  rate-limiting sur l'envoi signalés mais différés, hors périmètre de ce ticket — nécessitent une
  décision de contrat avec Manon pour la pagination).
- Documentation mise à jour : docs/tech.md (§7 Messagerie, §8 sémantique entityId d'une
  notification MESSAGE), docs/ARCHI.md (design final des requêtes batchées, oracle fermé,
  découplage transactionnel), docs/TICKETS.md, docs/tickets/TICKET-029.md (note de révision sur
  l'écart avec le sketch initial, critères d'acceptation cochés) — tous inclus dans 5b37f62.
- État Git observé : commit 5b37f62 (`feat(messaging): add individual messaging endpoints with
  role-based access; update docs`) poussé sur feature/messagerie. Fichiers de configuration
  étrangers au ticket, modifiés/ajoutés en parallèle et laissés hors de ce commit et de ce
  rapport : `.claude/skills/backend-agent/SKILL.md`, `CLAUDE.md` (modifiés), `AGENTS.md`,
  `docs/ADAC_KNOWLEDGE.md`, `docs/AGENT_HANDOFF.md`, `docs/BACKEND_WORKFLOW.md`, `.agents/`
  (ajoutés, non suivis) — coordination Claude Code / Codex apparue en cours de session, sans
  chevauchement avec les fichiers de TICKET-029.
- Étape suivante : aucun nouveau ticket entamé. Reprise à décider par Charlotte (candidat
  identifié mais non démarré : TICKET-030, lui-même dépendant de TICKET-022, bloqué tant que la
  PR catégories #4 n'est pas mergée dans dev).
- Risques, divergences ou décisions attendues :
  - Écart assumé entre le sketch initial de TICKET-029.md (URLs avec préfixe `/conversations`,
    marquage "lu" par conversation entière) et le contrat réel implémenté (docs/tech.md, marquage
    par message unique) — décision validée avec Charlotte en session, documentée dans la note de
    révision du fichier ticket.
  - Les fichiers de coordination Codex listés ci-dessus restent non commités dans ce dépôt local ;
    aucune décision prise sur leur sort par cette intervention.

## Ticket 033 — Backend, Notifications (CRUD + logique)

- Outil ayant préparé le rapport : Claude Code
- Branche et HEAD observés : feature/notifications, créée depuis dev à jour (dev ne contient à ce
  stade ni TICKET-026 (feature/documents) ni TICKET-030 (feature/messagerie), toutes deux encore
  sur leur propre branche non mergée)
- Statut de la fiche et de docs/TICKETS.md : Done (les deux, cohérents)
- Dépendances vérifiées : TICKET-005 (Done), TICKET-029 (Done)
- Écarts assumés (tech.md prime, même règle que TICKET-029/030) : endpoint cloche `/unread` (pas
  `/bell`), réponse `{count, notifications}` ; `DELETE /api/notifications/{id}` sans suffixe
  `/bell` ; `PATCH /api/notifications/read-all` ajouté (absent de la fiche, déjà dans tech.md) ;
  `notify(...)` garde sa signature réelle (TICKET-029) ; enum `NotificationType` réel. Un vrai
  choix métier tranché avec Charlotte avant codage : 404 (pas 403 comme écrit dans la fiche) pour
  l'accès à la notification d'un autre utilisateur, cohérent avec l'oracle déjà fermé ailleurs.
- Travail réalisé : `NotificationController` (nouveau), `NotificationService`/`Impl` étendus
  (`getNotifications`, `getUnread`, `markAsRead`, `markAllAsRead`, `deleteFromBell`),
  `NotificationRepository` (requêtes cloche/historique/filtre + bulk update `read-all`),
  `UnreadNotificationsResponse` (nouveau DTO). Revue branch-wide (2 agents Opus : sécurité,
  backend+clean-code) — relancée une fois après un échec initial pour rate-limit de session
  (reset atteint le lendemain). 0 BLOCKING, mais plusieurs CRITICAL corrigés : historique et
  cloche non bornés (jamais de purge réelle, `DELETE` n'est qu'un flag) → cappés à 200/50 lignes ;
  aucun log sur l'unique frontière d'autorisation de la fonctionnalité (vérification
  d'appartenance) → WARN ajouté ; tests contrôleur matchaient le principal avec `any()` au lieu de
  `eq(currentPrincipal())` (convention `WithMockAdacUser`) → corrigé, critique ici puisqu'il n'y a
  aucune autre couche d'autorisation sur ces endpoints. Vérification d'appartenance poussée dans
  la requête (`findByIdAndRecipient`) plutôt qu'un fetch + comparaison Java. `@Modifying` du bulk
  `read-all` complété avec `flushAutomatically = true`. `MethodArgumentTypeMismatchException`
  géré dans `GlobalExceptionHandler` (`?read=abc` → 400 propre).
- Tests exécutés : `mvn test` — 389/389 GREEN (33 nouveaux tests pour ce ticket, dont ceux ajoutés
  en revue)
- Revue : review-code branch-wide (sécurité, backend+clean-code — 2 agents Opus, relancés après un
  rate-limit) ; tous les CRITICAL corrigés et re-testés (GREEN confirmé). Déféré, disclosé dans la
  fiche : le `content` d'une notification vient de `nom`/`prenom` utilisateur sans restriction de
  caractères (TICKET-019) et est maintenant exposé au frontend — risque XSS stocké si le frontend
  rend ce champ en HTML brut plutôt qu'en texte ; à coordonner avec Manon, hors périmètre ici.
- Documentation mise à jour : docs/tech.md (§8 — endpoints `/unread`, `/read-all`, `DELETE` sans
  suffixe, plafonds 200/50), docs/ARCHI.md (`UnreadNotificationsResponse`), docs/TICKETS.md,
  docs/tickets/TICKET-033.md (écarts, critères cochés, section revue).
- État Git observé : tous les fichiers du ticket indexés avant commit ; aucun fichier étranger.
- Étape suivante : aucun nouveau ticket entamé. Plus de ticket backend admissible restant dans
  docs/TICKETS.md hors branches déjà ouvertes non mergées (feature/documents — TICKET-026,
  feature/messagerie — TICKET-030) et tickets infra/frontend hors périmètre de cet agent —
  TICKET-034 (Service email) dépend de TICKET-007 (Done) et TICKET-015 (Done), donc admissible ;
  à confirmer avec Charlotte.
- Risques, divergences ou décisions attendues :
  - Risque XSS stocké via `nom`/`prenom` non restreints, disclosé ci-dessus — décision produit à
    prendre avec Charlotte/Manon, pas tranchée par cette intervention.
  - Trois branches backend actives en parallèle non mergées (feature/documents, feature/messagerie,
    feature/notifications) — aucune PR ouverte sur aucune des trois à ce stade, sur décision de
    Charlotte (attend explicitement avant de pousser).

## Ticket 034 — Backend, Service email (JavaMailSender + templates)

- Outil ayant préparé le rapport : Claude Code
- Branche et HEAD observés : feature/notifications (même branche que TICKET-033 — fiche : "Switch
  to existing", pas "Create")
- Statut de la fiche et de docs/TICKETS.md : Done (les deux, cohérents)
- Dépendances vérifiées : TICKET-007 (Done), TICKET-015 (Done)
- Décision validée avec Charlotte avant codage : migration de `ActivationServiceImpl` (texte brut
  via `MailSender`/`SimpleMailMessage`) vers `EmailService` (HTML) incluse dans ce ticket, bien
  qu'absente de la liste "Files to create or modify" d'origine — `docs/ARCHI.md` l'anticipait déjà
  explicitement. `EmailService.sendActivationEmail`/`sendPasswordResetEmail` lèvent toujours
  `MailException` sur échec SMTP exactement comme l'ancien appel direct, donc toute la logique
  anti-oracle existante (rate-limit, `catch (MailException)`) n'a pas changé de comportement.
- Travail réalisé : `EmailService`/`Impl` (nouveau), `EmailTemplateBuilder` (nouveau, HTML brandé
  ADAC), migration de `ActivationServiceImpl` (~20 tests adaptés). Revue branch-wide (2 agents
  Opus : sécurité, backend+clean-code) — 0 BLOCKING, converge sur 1 CRITICAL commun : `prenom`/
  `content` interpolés dans le HTML sans échappement (latent aujourd'hui — `prenom` réglable
  SUPER_ADMIN uniquement, `sendNotificationEmail` sans appelant en prod — mais le test d'origine
  bénissait explicitement l'absence d'échappement comme "hors périmètre TICKET-033", ce qui
  aurait activement induit en erreur le futur câblage). Corrigé avec `HtmlUtils.htmlEscape`.
  Corrigés aussi : tests `EmailServiceImplTest` qui ne vérifiaient que l'appel à `send()` sans le
  contenu réel (sujet/destinataire/from/Content-Type) ; le wrap `MessagingException →
  MailPreparationException` n'avait aucun test alors qu'il conditionne l'anti-oracle de
  `ActivationServiceImpl` ; `if/else` sur `TokenType` remplacé par un `switch` exhaustif ;
  duplication du gabarit HTML supprimée ; email loggé via l'objet exception contredisant la
  politique déjà énoncée dans le fichier ; test ajouté liant le code emailé au hash stocké.
- Tests exécutés : `mvn test` — 403/403 GREEN (14 nouveaux tests pour ce ticket)
- Revue : review-code branch-wide (sécurité, backend+clean-code — 2 agents Opus) ; tous les
  CRITICAL corrigés et re-testés (GREEN confirmé). Déféré, disclosé dans la fiche : l'appel SMTP
  reste dans la transaction `@Transactional` de `resendActivation`/`forgotPassword` au lieu du
  pattern `afterCommit` déjà utilisé ailleurs (`UserServiceImpl`, `MessageServiceImpl`) —
  pré-existant, pas une régression, remaniement plus large que ce ticket.
- Documentation mise à jour : docs/ARCHI.md (migration `ActivationServiceImpl` actée),
  docs/TICKETS.md, docs/tickets/TICKET-034.md (décision, critères cochés, section revue).
- État Git observé : tous les fichiers du ticket indexés avant commit ; aucun fichier étranger.
- Étape suivante : aucun nouveau ticket entamé. Plus de ticket backend admissible restant hors
  branches déjà ouvertes non mergées (feature/documents — TICKET-026, feature/messagerie —
  TICKET-030) et tickets infra/frontend hors périmètre de cet agent. `feature/notifications`
  (TICKET-033 + TICKET-034) est la seule des trois qui pourrait être proposée en PR maintenant si
  Charlotte le souhaite — TICKET-036 (frontend) est le prochain sur cette branche.
- Risques, divergences ou décisions attendues :
  - `sendNotificationEmail` n'a toujours aucun appelant en production — décision de câblage
    (TICKET-033/036) à prendre séparément, avec l'échappement HTML désormais en place pour cette
    éventualité.
  - Refactor `afterCommit` de l'envoi SMTP différé (voir ci-dessus) — dette technique disclosée,
    pas bloquante.

## Ticket 030 — Backend, Messagerie groupée + filtres

- Outil ayant préparé le rapport : Claude Code
- Branche et HEAD observés : feature/messagerie (recréée depuis dev à jour — l'ancienne
  feature/messagerie, TICKET-029, avait déjà été mergée dans dev via PR #6 entre-temps)
- Statut de la fiche et de docs/TICKETS.md : Done (les deux, cohérents)
- Dépendances vérifiées : TICKET-029 (Done), TICKET-022 (Done)
- Écarts assumés (validés avec Charlotte avant codage) : pas de `POST /api/messages/group` dédié
  — réutilise `POST /api/messages/send` (`filter`) conformément à `docs/tech.md`, déjà pré-posé par
  TICKET-005 (`SendMessageRequest.Filter`, `MessageFilterType`) ; "documents manquants"
  (`MISSING_DOCS`) défini comme "stagiaire sans aucun document ciblé sur aucune inscription",
  faute de notion de "document requis" dans le schéma — voir docs/STORIES.md US-014.
- Travail réalisé : `MessageServiceImpl.sendMessage` étendu (branche `filter`, 3 types :
  FORMATION/MISSING_DOCS/MANUAL), `GET /api/messages/group/preview` ajouté,
  `InscriptionRepository.findStagiairesWithNoDocuments()`. Revue branch-wide (2 agents Opus :
  sécurité, backend+clean-code) ayant trouvé et corrigé 2 BLOCKING identiques indépendamment :
  (1) le filtre FORMATION réimplémentait la règle de visibilité de formation au lieu de réutiliser
  `FormationService.findVisibleFormationOrThrow`, et en la copiant renvoyait 403 au lieu de 404
  pour un ADMIN non-propriétaire — rouvrant l'oracle d'énumération de formations qu'une revue
  précédente (TICKET-019/022) avait fermé ; (2) la résolution des destinataires groupés ne
  repassait jamais par `canMessage` (matrice TICKET-029), laissant un ADMIN atteindre/découvrir
  (preview) un stagiaire désactivé que l'envoi individuel au même destinataire rejette en 403.
  Corrigés en délégant à `findVisibleFormationOrThrow` (STAGIAIRE rejeté avant tout lookup) et en
  filtrant la liste résolue par `canMessage` avant de la retourner. Corrigés aussi : userIds
  dupliqués dans MANUAL (faux 404), aucun test ne prouvait que `MessageResponse.recipients`
  contenait bien tous les destinataires, `GET /group/preview` contournait la validation Bean
  (`@Validated` + `List<@NotNull Long>` ajoutés), pas de handler pour paramètre manquant/invalide
  sur le nouvel endpoint GET (ajoutés à GlobalExceptionHandler).
- Tests exécutés : `mvn test` — 388/388 GREEN (37 nouveaux tests pour ce ticket)
- Revue : review-code branch-wide (sécurité, backend+clean-code — 2 agents Opus) ; les 2 BLOCKING
  et 4 CRITICAL/SUGGESTION notables ci-dessus corrigés et re-testés (GREEN confirmé). Déféré,
  disclosé dans la fiche : fan-out des notifications en N transactions séparées au lieu d'un batch
  — acceptable à l'échelle actuelle, nécessiterait une méthode batch sur NotificationService
  (TICKET-033), hors périmètre ici.
- Documentation mise à jour : docs/tech.md (§7 — endpoint preview, règle 404 vs 403 FORMATION,
  définition MISSING_DOCS), docs/STORIES.md (US-014, note de révision), docs/TICKETS.md,
  docs/tickets/TICKET-030.md (écarts, critères cochés, section revue).
- État Git observé : tous les fichiers du ticket indexés avant commit ; aucun fichier étranger.
  Note technique de session : la DB Postgres locale (persistante, pas recréée par run) portait
  encore la migration V5/`storage_path` d'une session précédente sur feature/documents (non
  mergée) — nettoyée manuellement (colonne + ligne flyway_schema_history) pour retrouver l'état
  attendu de cette branche (V1-V4) ; un `mvn clean` a aussi été nécessaire (target/classes gardait
  le fichier V5 d'un build précédent). Aucun impact sur le code committé.
- Étape suivante : aucun nouveau ticket entamé. Prochain ticket backend admissible dans
  docs/TICKETS.md : TICKET-033 (Notifications CRUD, deps TICKET-005/TICKET-029 toutes Done).
- Risques, divergences ou décisions attendues :
  - Fan-out de notifications non batché (voir ci-dessus) — dette technique disclosée, pas
    d'action requise tant que le volume reste modeste.
  - `feature/documents` (TICKET-026) reste une branche séparée non mergée à ce stade — le ticket
    026 lui-même a son propre rapport de passation sur cette branche.

## Ticket 026 — Backend, Upload Supabase + download

- Outil ayant préparé le rapport : Claude Code
- Branche et HEAD observés : feature/documents / créée depuis dev à jour (post-merge PR #6,
  feature/messagerie — workflow partagé + TICKET-029)
- Statut de la fiche et de docs/TICKETS.md : Done (les deux, cohérents)
- Dépendances vérifiées : TICKET-022 (Done), TICKET-023 (Done)
- Travail réalisé : endpoints `POST/GET/DELETE /api/documents`, `GET /api/documents/{id}/download` ;
  `DocumentController`, `DocumentService`/`Impl`, `StorageService`/`Impl` (HTTP Supabase — écart
  assumé vs la fiche, voir sa note de révision), `FileValidator` (extension + signature magic-bytes
  + taille), `StorageException` (502). Migration V5 (`documents.storage_path`, nullable puis
  backfill puis NOT NULL — DB dev persistante, pas recréée par run). Revue branch-wide (3 agents
  Opus : sécurité, backend, clean-code) ayant trouvé et corrigé : injection de paramètre
  `Content-Disposition` via le nom de fichier brut (BLOCKING), `mimeType` client non validé,
  absence de vérification de contenu (extension seule), `DELETE` ne supprimait jamais l'objet
  Supabase (fuite RGPD), absence de timeout sur le `RestTemplate` + appel externe dans la
  transaction DB, upload non atomique (objet orphelin si l'écriture DB échoue après un upload
  réussi), double encodage d'URL (`exchange(String,...)` ré-encodait une URL déjà encodée —
  `fileUrl` pouvait pointer sur un objet inexistant), N+1 sur `uploadedBy` en liste, incohérence
  entre la règle DELETE codée et `docs/tech.md` (corrigé côté doc, la fiche du ticket faisait déjà
  foi), couverture de test manquante sur le chemin d'autorisation par inscription, auto-notification
  d'un stagiaire déposant sur sa propre inscription, oracle 403 vs 404 pour un ADMIN non-propriétaire
  en lecture (aligné sur la convention `FormationServiceImpl`).
- Tests exécutés : `mvn test` — 425/425 GREEN (68 nouveaux tests pour ce ticket)
- Revue : review-code branch-wide (sécurité, backend, clean-code — 3 agents Opus) ; tous les
  BLOCKING/CRITICAL listés ci-dessus corrigés et re-testés (GREEN confirmé après correctifs).
  Deux points explicitement différés (documentés dans la fiche § "Ajouté en revue") : (1)
  `downloadDocument` garde l'appel Supabase dans sa transaction en lecture seule — le séparer
  proprement demanderait soit un fetch-graph plus profond, soit un second bean pour contourner
  l'auto-invocation Spring, jugé hors budget de ce ticket ; le timeout ajouté borne le risque au
  lieu de l'éliminer ; (2) pas de rate-limiting/quota sur l'upload ni de streaming sur le download
  (mêmes raisons que la pagination différée en TICKET-029 — nécessitent une décision produit).
- Documentation mise à jour : docs/tech.md (§6, règle DELETE), docs/ARCHI.md (StorageException,
  liste des exceptions fusionnée avec dev), docs/DB_MODEL.md/.mmd (storage_path), docs/TICKETS.md,
  docs/tickets/TICKET-026.md (écart SupabaseConfig/StorageService, critères cochés, section revue).
- État Git observé : tous les fichiers du ticket indexés avant commit ; aucun fichier étranger.
- Étape suivante : aucun nouveau ticket entamé. Prochain ticket backend admissible dans
  docs/TICKETS.md : TICKET-030 (Messagerie groupée + filtres, dépendances TICKET-029/022 toutes
  Done) — à confirmer avec Charlotte avant de démarrer.
- Risques, divergences ou décisions attendues :
  - `downloadDocument` et l'absence de rate-limiting/streaming restent des dettes techniques
    disclosées (voir ci-dessus) — pas d'action requise immédiate, à garder en tête si le volume de
    documents ou le trafic de téléchargement grossit.

## Ticket 050 — Backend, PUT /users/{id} (édition par SUPER_ADMIN)

- Outil ayant préparé le rapport : Claude Code
- Branche et HEAD observés : feature/users, recréée depuis dev à jour (l'ancienne feature/users,
  TICKET-019/020, était déjà mergée dans dev)
- Statut de la fiche et de docs/TICKETS.md : Done (les deux, cohérents)
- Dépendances vérifiées : TICKET-019 (Done, UserController/UserService existants), TICKET-015
  (Done, ActivationService.sendActivationCode/hasEverActivated existants)
- Origine : besoin exprimé par Charlotte pendant un test manuel réel de l'application (lancement
  local + curl) — aucun endpoint ne permettait de corriger le nom/prénom/email d'un compte après
  création. Décision produit validée avant codage : renvoi automatique du code d'activation à la
  nouvelle adresse si le compte n'a jamais été activé.
- Travail réalisé : `UpdateUserRequest` (nouveau DTO), `PUT /api/users/{id}` (SUPER_ADMIN
  uniquement) sur `UserController`, `UserServiceImpl.updateUser` (partial update nom/prénom/email,
  jamais role/isActive). Revue branch-wide (2 agents Opus : sécurité, backend+clean-code) ayant
  trouvé et corrigé 3 BLOCKING : (1) `{"email":""}`/`{"nom":""}` passaient la validation et
  auraient vidé une colonne NOT NULL/UNIQUE (verrouillage permanent du compte) — `@Size(min=1)`
  ajouté sur les trois champs ; (2) le mail d'activation était envoyé dans la transaction au lieu
  de passer par `sendActivationCodeAfterCommit` déjà existant, réintroduisant le bug "code mailé
  pour une ligne qui rollback" déjà corrigé sur create* — corrigé en réutilisant le helper ; (3)
  `RateLimitException` du renvoi d'activation faisait échouer et rollback toute la correction —
  capturée dans un nouveau helper partagé `sendActivationCodeIgnoringRateLimit`. 2 CRITICAL
  corrigés dans le périmètre du ticket : vérification de doublon d'email passée en
  `findByEmailIgnoreCase` (était case-sensitive, laissait passer des doublons ne différant que par
  la casse) ; ajout d'un log d'audit (ids uniquement) sur chaque édition, absent jusque-là pour un
  changement d'identité privilégié. 1 CRITICAL disclosed et **non corrigé** (décision de
  Charlotte) : le JWT est indexé sur l'email (désormais modifiable par ce ticket), cassant
  l'hypothèse de sujet stable — risque accepté et documenté dans docs/ARCHI.md (même traitement
  que le risque logout/reset déjà accepté), recommandation d'ouvrir un ticket dédié pour basculer
  le JWT sur `User.id`.
- Tests exécutés : `mvn test` — 523/523 GREEN (28 nouveaux tests pour ce ticket, répartis
  UserControllerTest/UserServiceImplTest/JwtAuthenticationIntegrationTest)
- Revue : review-code branch-wide (sécurité, backend+clean-code — 2 agents Opus, relancée une fois
  après un échec initial pour rate-limit de session) ; les 3 BLOCKING et 2 des 3 CRITICAL corrigés
  et re-testés (GREEN confirmé). SUGGESTIONS appliquées : canari role/isActive non modifiables,
  imports statiques au lieu de noms qualifiés. Non appliqué, disclosed : notifier l'ancienne
  adresse d'un changement d'email sur un compte activé (nécessiterait un nouveau template
  EmailService + décision produit) ; contrainte DB (index fonctionnel `lower(email)`) et fix
  symétrique sur `createPendingUser` pour le gap case-sensitivity (pré-existant, pas introduit par
  ce ticket, hors périmètre).
- Documentation mise à jour : docs/tech.md (§2, PUT /api/users/{id} + note effet de bord session),
  docs/ARCHI.md (risque résiduel accepté JWT/email), docs/TICKETS.md (statut Done, totaux,
  note de révision), docs/tickets/TICKET-050.md (critères cochés, section revue complète).
- État Git observé : tous les fichiers du ticket indexés avant commit ; aucun fichier étranger
  (le fichier non suivi docs/ponytail-review-dev-vs-main.md, apparu par ailleurs en session, a été
  laissé de côté — sans rapport avec ce ticket).
- Étape suivante : PR feature/users → dev (fiche indique "last ticket currently planned on this
  branch") — à ouvrir sur validation de Charlotte, pas encore fait à ce stade. Aucun nouveau ticket
  entamé après.
- Risques, divergences ou décisions attendues :
  - Risque JWT/email (voir ci-dessus) accepté pour ce ticket par Charlotte — un ticket dédié pour
    basculer le sujet du JWT sur l'id utilisateur reste recommandé, non priorisé pour l'instant.
  - Gap de case-sensitivity sur `createPendingUser` (création) — même faille que celle corrigée
    dans `updateUser`, pré-existante, non traitée ici (hors périmètre TICKET-050).

## Correctif — inscriptionId pour le stagiaire + suppression de ses uploads (lié TICKET-028)

- Contexte : point bloquant remonté par Manon (front) : un stagiaire ne pouvait pas connaître son
  `inscriptionId`, donc impossible de déposer son premier document. Décisions de Charlotte :
  option 1 (champ dans `FormationResponse`) et le stagiaire peut supprimer ses propres uploads.
- Travail réalisé : `FormationResponse.inscriptionId` (nullable, renseigné seulement pour le
  stagiaire inscrit sur `GET /formations` et `GET /formations/{id}`) ;
  `InscriptionRepository.findByStagiaireAndFormation` ; `DocumentServiceImpl.deleteDocument`
  autorise le STAGIAIRE sur ses propres uploads (SUPER_ADMIN inchangé, ADMIN inchangé).
- Tests : `mvn clean test` — 526/526 GREEN (RED initial : erreur de compilation, symboles absents).
- Documentation : docs/tech.md (FormationResponse, DELETE /documents), docs/STORIES.md (AC-06),
  docs/tickets/TICKET-026.md, Swagger du DELETE.
- Branche : fix/stagiaire-inscription-id (depuis dev). Revue review-code : voir rapport final.
- Divergence connue : N+1 léger sur `GET /formations` pour un stagiaire (1 requête par formation
  pour l'inscription), identique au compte d'inscriptions déjà fait par formation.

## Ticket 051 — POST /users/import (comptes par fichier Excel)

- Outil ayant préparé le rapport : Claude Code (session conduite par Manon, D66 du front)
- Branche et HEAD observés : feature/user-import (worktree `back-notes09`, depuis origin/dev) / 9a50cac
- Statut de la fiche et de docs/TICKETS.md : Done (les deux, cohérents)
- Dépendances vérifiées : TICKET-019 (Done)
- Travail réalisé : `POST /api/users/import` ligne par ligne (création des lignes valides, erreurs
  `{ligne, colonne, message}` pour les autres) ; `AccountImportParser` ; lecture commune des classeurs
  extraite dans `ExcelWorkbooks`, import des formations inchangé
- Tests exécutés : RED constaté (405 sans route, stubs `UnsupportedOperationException`), puis
  `mvn test` → 579 tests, 0 échec (PostgreSQL 16 jetable et `JWT_SECRET` aléatoire pour les tests de contexte)
- Revue : `review-code` indisponible dans cet environnement, relecture manuelle ; 0 BLOCKING, 0 CRITICAL ;
  1 SUGGESTION non appliquée (envoi synchrone des emails d'activation, voir la fiche)
- Documentation mise à jour : docs/tech.md, docs/TICKETS.md, docs/tickets/TICKET-051.md, ce rapport
- État Git observé : uniquement les fichiers du ticket ; aucun changement étranger
- Étape suivante : relecture par Charlotte ; push et PR vers `dev` seulement sur demande de Manon
- Risques, divergences ou décisions attendues : durée de la requête pour un gros fichier (emails
  synchrones) ; plafond de 200 lignes à confirmer

## Ticket 053 — Inscriptions : stagiaire jamais activé, désinscription avec documents

- Outil ayant préparé le rapport : Claude Code (session conduite par Manon, D66 du front)
- Branche et HEAD observés : feature/formation-inscriptions (depuis origin/dev) / d43d4c9 avant commit
- Statut de la fiche et de docs/TICKETS.md : Done (les deux, cohérents)
- Dépendances vérifiées : TICKET-023 (Done), TICKET-026 (Done)
- Travail réalisé : `POST …/inscriptions` accepte un stagiaire jamais activé (suspendu refusé) ;
  `DELETE …/inscriptions/{stagiaireId}` supprime les documents de l'inscription puis l'inscription,
  puis les fichiers (échec journalisé), et répond 409 sur une formation archivée
- Tests exécutés : RED constaté (clé étrangère sur base réelle, compte jamais activé refusé), puis
  `mvn clean test` → 596 tests, 0 échec (PostgreSQL 16 jetable et `JWT_SECRET` aléatoire)
- Revue : `review-code` indisponible dans cet environnement, relecture manuelle ; 0 BLOCKING, 0 CRITICAL ;
  1 constat appliqué (chemins vides), 1 SUGGESTION hors ticket (même chemin vide dans `deleteDocument`)
- Documentation mise à jour : docs/tech.md, docs/TICKETS.md, docs/tickets/TICKET-053.md, ce rapport
- État Git observé : uniquement les fichiers du ticket ; aucun changement étranger
- Étape suivante : relecture par Charlotte ; push et PR vers `dev` seulement sur demande de Manon
- Risques, divergences ou décisions attendues : suppression définitive de documents (preuves Qualiopi)
  à la désinscription, décidée par Manon (J6)
- Complément (même jour, J10) : `POST /users/stagiaires` refuse une formation archivée dans
  `formationIds` (400, rien n'est créé) ; `mvn clean test` → 597 tests, 0 échec
## Correctif — dépôt sur une inscription : 500 LazyInitializationException (lié TICKET-026)

- Outil ayant préparé le rapport : Claude Code (session conduite par Manon)
- Contexte : constaté par Manon le 2026-11-21 en local : tout dépôt de document sur une inscription
  (stagiaire sur la sienne, ou chargée pour un stagiaire) répond 500. `uploadDocument` n'est pas
  transactionnel (envoi Supabase puis enregistrement avec compensation) et `open-in-view` est à `false` :
  le contrôle « formation archivée » ajouté par `80a8c54` lisait `getStatus()` sur le proxy paresseux
  `inscription.getFormation()`, hors session. Le dépôt sur une formation n'était pas touché.
- Branche et HEAD observés : fix/document-upload-lazy-formation (worktree `back-fix-upload`, depuis
  origin/dev d43d4c9)
- Travail réalisé : la formation de l'inscription est relue par `formationRepository.findById` avant le
  contrôle d'archivage (404 si introuvable, cas théorique). Aucun changement de contrat.
- Tests exécutés : `DocumentUploadIntegrationTest` (nouveau, vraie session JPA hors transaction : dépôt du
  stagiaire, dépôt de la chargée, refus 409 sur formation archivée) — RED constaté (3 tests,
  `LazyInitializationException`), puis GREEN ; `DocumentServiceImplTest` adapté (stub de
  `formationRepository.findById` sur les chemins inscription) ; suite complète `mvn clean test` sur un
  PostgreSQL 16 jetable et un `JWT_SECRET` aléatoire : 593 tests, 0 échec (590 sur origin/dev + 3).
- Revue : `review-code` non installé dans cet environnement ; remplacé par `/code-review` (niveau low) sur le
  diff, plus une relecture manuelle des autres accès paresseux de `uploadDocument` (seuls des `getId()` sur
  proxy, sans chargement). 0 BLOCKING, 0 CRITICAL, 0 SUGGESTION. Les fichiers de test n'entrent pas dans
  la revue de niveau low.
- Documentation mise à jour : ce rapport ; journal `docs/charlotte/changements-back.md` du front.
  `docs/tech.md` inchangé (contrat identique).
- État Git observé : uniquement les fichiers du correctif.
- Étape suivante : relecture par Charlotte ; push et PR vers `dev` seulement sur demande de Manon.
- Risques, divergences ou décisions attendues : une requête de plus par dépôt sur inscription ; une
  requête `join fetch` dans `InscriptionRepository` serait l'alternative.
## Ticket 052 — Catalogue des types de document (CRUD, SUPER_ADMIN)

- Outil ayant préparé le rapport : Claude Code (session conduite par Manon, plan validé par Manon le 2026-11-20)
- Branche et HEAD observés : feature/document-types (depuis origin/dev 9a50cac), voir `git log` pour le dernier commit
- Statut de la fiche et de docs/TICKETS.md : Done (les deux, cohérents)
- Dépendances vérifiées : TICKET-046 (catégories, Done), TICKET-026 (documents, Done)
- Travail réalisé : migration V6 (`document_types`, `document_type_categories`, index unique sur `UPPER(nom)`,
  CHECK de délai), entité, dépôt, service, contrôleur `/api/document-types` (SUPER_ADMIN, sur le modèle des
  catégories), mapper (`unmappedTargetPolicy = ERROR`), 409 dédié. Aucune donnée dans la migration.
- Tests exécutés : `mvn test -Dtest='DocumentType*Test'` — 61/61 GREEN (RED confirmé à chaque couche : dépôt et
  contrôleur par erreur de compilation, service par `UnsupportedOperationException`, retouches de revue par échec
  des nouveaux tests). Suite complète : seuls échouent `CategoryRepositoryTest` (2) et
  `ActivationTokenRepositoryTest` (1), dépendants des données de la base locale, sans rapport avec ce ticket ;
  `FlywayMigrationTest` mis à jour pour V6.
- Revue : `/code-review` medium sur `origin/dev..HEAD` ; 9 constats, 0 BLOCKING ; 2 CRITICAL et 2 SUGGESTION
  corrigés, 5 non appliqués avec leur raison (voir la fiche, section Revue).
- Documentation mise à jour : docs/tech.md (« Types de document »), docs/DB_MODEL.md et .mmd,
  docs/tickets/TICKET-052.md, docs/TICKETS.md.
- État Git observé : arbre propre hors la présente documentation ; aucun changement étranger au ticket.
- Étape suivante : relecture par PR ; puis les tickets de la checklist (dépôt typé, checklist du stagiaire, vue de
  la chargée et du formateur, retrait du filtre MISSING_DOCS).
- Risques, divergences ou décisions attendues : la migration V6 est le point sensible de la relecture ; décision
  de produit prise par Manon (catégories désactivées liables, GET réservé à SUPER_ADMIN, pas de verrou optimiste).

## Ticket 052 (complément) — Fournisseur d'un type de document (`providedBy`)

- Outil ayant préparé le rapport : Claude Code (session de Manon, D66 du front)
- Branche et HEAD observés : feature/document-types / 1d4ef38 avant le commit
- Statut de la fiche et de docs/TICKETS.md : Done (inchangé ; complément décrit dans la fiche)
- Dépendances vérifiées : TICKET-052 déjà sur la branche ; V7 libre sur `origin/dev` et les branches ouvertes (dernière : V5 ; V6 sur cette branche)
- Travail réalisé : colonne `provided_by` (V7, défaut STAGIAIRE, CHECK), enum `DocumentProvider`, champ `providedBy` de l'entité, de la requête et de la réponse, défaut appliqué par le service
- Tests exécutés : `mvn test -Dtest='DocumentType*Test'` sur PostgreSQL 16 jetable : 71 tests verts ; `mvn test` complet : 698 tests, 1 échec attendu (`FlywayMigrationTest` fige la dernière version : passé de V6 à V7, puis vert)
- Revue : diff relu dans la session (pas d'agent `review-code` disponible : signalé). Aucun BLOCKING ni CRITICAL. SUGGESTION non appliquée : un PUT sans `providedBy` remet `STAGIAIRE` ; voulu, le PUT remplace tous les champs et le front envoie toujours le champ
- Documentation mise à jour : docs/tech.md, docs/DB_MODEL.md, docs/DB_MODEL.mmd, docs/tickets/TICKET-052.md, ce rapport
- État Git observé : seuls les fichiers de ce complément sont modifiés
- Étape suivante : fusion dans `local/integration` pour le back local ; pas de push (Manon décide)
- Risques, divergences ou décisions attendues : la PR #27 grossit d'une migration ; à relire par Charlotte

## Correctif — Clé de stockage sans accent (`fix/storage-key-accents`)

- Outil ayant préparé le rapport : Claude Code (session de Manon, D66 du front)
- Branche et HEAD observés : fix/storage-key-accents / 82e74d6 (= `origin/dev`) avant le commit
- Statut de la fiche et de docs/TICKETS.md : sans ticket (correctif, comme `fix/document-upload-lazy-formation`)
- Dépendances vérifiées : aucune ; part de `origin/dev` à jour (PR #27 à #30 mergées)
- Travail réalisé : un dépôt dont le nom contient un accent (« CV à jour.docx », ou tout dépôt depuis un créneau « Pièce d'identité - … ») répondait `502 « Service de stockage indisponible »` : Supabase refuse la clé d'objet (`400 InvalidKey`). Nouveau `utils/StorageKeys.safeFileName` (accents retirés, ligatures écrites en deux lettres, tout caractère hors `[A-Za-z0-9._-]` remplacé par `_`, séparateurs en bord retirés, 120 caractères au plus en gardant l'extension, `fichier` si rien ne reste) ; utilisé pour les clés `formations/…` et `inscriptions/…` de `DocumentServiceImpl`. Le nom enregistré (`fileName`) et affiché reste celui d'origine ; le téléchargement l'envoie déjà en UTF-8 (`ContentDisposition`)
- Tests exécutés : RED vérifié (`StorageKeysTest` 17 échecs sur 18 avec un bouchon, 2 échecs dans `DocumentServiceImplTest`), puis GREEN ; `mvn test` complet sur PostgreSQL 16 jetable : 735 tests, 0 échec
- Revue : diff relu dans la session (pas d'agent `review-code` disponible : signalé). Aucun BLOCKING ni CRITICAL. Effet de bord utile : une barre oblique dans le nom ne peut plus sortir du dossier de la formation ou de l'inscription. SUGGESTION non appliquée : un message `502` plus parlant quand Supabase répond `4xx` (point déjà ouvert pour Charlotte, carte #62 du front)
- Documentation mise à jour : ce rapport ; journal du front `docs/charlotte/changements-back.md`. Pas de changement de contrat (`tech.md` inchangé), ni de schéma ; les fichiers déjà stockés gardent leur clé
- État Git observé : seuls les fichiers de ce correctif sont modifiés
- Étape suivante : back local sur cette branche pour que Manon refasse le dépôt ; push et PR seulement sur demande de Manon
- Risques, divergences ou décisions attendues : aucun

## Correctif — Notifications par e-mail toujours envoyées (`fix/notification-emails-always`, NOTES-04)

- Outil ayant préparé le rapport : Claude Code (session de Manon, D66 du front ; plan validé par Manon le 2026-11-28)
- Branche et HEAD observés : fix/notification-emails-always / fd81682 (= `origin/dev`) avant le commit
- Statut de la fiche et de docs/TICKETS.md : sans ticket (correctif décidé par Manon : NOTES-04, #74 du front ; Q17 de `points-pour-charlotte.md`)
- Dépendances vérifiées : aucune ; part de `origin/dev` à jour
- Travail réalisé : `EmailServiceImpl.sendNotificationEmail` n'abandonne plus l'envoi quand `emailNotificationsEnabled = false` : les notifications partent toujours, pour tous les rôles. Le champ reste dans l'entité, `UserResponse` et `PATCH /api/users/me` (aucun endpoint cassé, aucune migration) ; les comptes qui l'avaient coupé reçoivent de nouveau les e-mails sans changement de données
- Tests exécutés : `EmailServiceImplTest.sendNotificationEmailWithToggleDisabledSendsNothing` remplacé par `sendNotificationEmailAlwaysSendsEvenWithNotificationsDisabled` : RED (« Wanted but not invoked »), puis GREEN (13/13) ; `mvn test` complet sur PostgreSQL 16 jetable : 745 tests, 2 échecs **déjà présents sur `origin/dev` `fd81682`** (vérifié sans ce correctif) : `FlywayMigrationTest.flywayMigratedV7AndHibernateOnlyValidates` attend V7 alors que `origin/dev` contient V8 (à mettre à jour par qui a ajouté V8), et `NotificationRepositoryTest.bellQueryOrdersMostRecentFirst`, instable (dates égales, déjà signalé le 2026-11-23)
- Revue : pas d'agent `review-code` disponible dans cet environnement : signalé. `/code-review` a revu un autre diff (écarts `dev` / `main` : `docker-compose.yml`, `.env.example`), pas ce correctif ; diff relu à la main. Aucun BLOCKING ni CRITICAL. Constat : `sendNotificationEmail` n'a **aucun appelant** sur `origin/dev` : aucune notification n'est envoyée par e-mail aujourd'hui ; la règle s'appliquera dès que l'envoi sera branché (NOTES-28 à 30 du front). Hors de ce correctif, relevé par `/code-review` sans vérification au déploiement : `MAIL_FROM: ${MAIL_FROM}` dans `docker-compose.yml` passe une chaîne vide si `.env` ne le définit pas, et le défaut `no-reply@adac.fr` d'`application.yml` est alors ignoré
- Documentation mise à jour : docs/tech.md (`PATCH /api/users/me`, `UserResponse`), description Swagger de `PATCH /me`, ce rapport ; journal du front `docs/charlotte/changements-back.md`
- État Git observé : seuls les fichiers de ce correctif sont modifiés
- Étape suivante : push et PR seulement sur demande de Manon
- Risques, divergences ou décisions attendues : à décider plus tard avec Charlotte : retirer le champ (contrat cassé, D66 cas 4) ou le garder inutilisé
## Correctif — Formation obligatoire à la création d'un stagiaire (`fix/stagiaire-requires-formation`, NOTES-25)

- Outil ayant préparé le rapport : Claude Code (session de Manon, D66 du front ; plan validé par Manon le 2026-11-28)
- Branche et HEAD observés : fix/stagiaire-requires-formation / fd81682 (= `origin/dev`) avant le commit
- Statut de la fiche et de docs/TICKETS.md : sans ticket (décision de Manon : NOTES-25, #96 du front ; Q20 de `points-pour-charlotte.md`)
- Dépendances vérifiées : aucune ; part de `origin/dev` à jour
- Travail réalisé : `UserServiceImpl.createStagiaire` refuse `formationIds` absent ou vide (`400 « Au moins une formation est obligatoire »`) avant de créer le compte : rien n'est créé, inscrit ni envoyé. Le contrôle est dans le service, car `CreateUserRequest` sert aussi à `createFormateur`. `POST /api/users/formateurs` et `POST /api/users/import` (qui crée des stagiaires sans inscription) sont inchangés
- Tests exécutés : `UserServiceImplTest.createStagiaireWithNoFormationIdsSkipsEnrollment` remplacé par `createStagiaireWithoutFormationThrowsBadRequestAndCreatesNothing` (paramétré : `null` et `[]`) : RED (2 échecs), puis GREEN ; `UserControllerTest.createStagiaireWithoutFormationReturnsBadRequestWithMessage` documente le contrat (`400` et message) : vert dès l'écriture, puisque le `400` de `BadRequestException` existait déjà ; `mvn test` complet sur PostgreSQL 16 jetable : 747 tests, 1 échec **déjà présent sur `origin/dev` `fd81682`** (`FlywayMigrationTest.flywayMigratedV7AndHibernateOnlyValidates` attend V7 alors que `dev` contient V8 ; vérifié sans ce correctif le même jour)
- Revue : pas d'agent `review-code` disponible dans cet environnement : signalé ; diff relu à la main. Aucun BLOCKING ni CRITICAL
- Documentation mise à jour : docs/tech.md (`POST /api/users/stagiaires`), description Swagger, ce rapport ; journal du front `docs/charlotte/changements-back.md`
- État Git observé : seuls les fichiers de ce correctif sont modifiés
- Étape suivante : push et PR seulement sur demande de Manon
- Risques, divergences ou décisions attendues : changement de contrat (`formationIds` devient obligatoire) : tout autre client qui créait un stagiaire sans formation reçoit désormais `400`. Le seul client connu est le front, déjà à jour (J11)

## Évolution — Formations de l'interlocuteur dans la liste des conversations (`feature/conversation-formations`, NOTES-06)

- Outil ayant préparé le rapport : Claude Code (session de Manon, D66 du front ; plan validé par Manon le 2026-11-30)
- Branche et HEAD observés : feature/conversation-formations / f63018f (= `origin/dev`) avant le commit
- Statut de la fiche et de docs/TICKETS.md : sans ticket (décision de Manon : NOTES-06, #76 du front ; Q22 de `points-pour-charlotte.md`)
- Dépendances vérifiées : aucune ; part de `origin/dev` à jour
- Travail réalisé : `ConversationResponse` gagne `formations` (`ConversationFormationResponse` : `id`, `intitule`, `status`, `dateDebut`, `dateFin`). Formations d'un interlocuteur stagiaire = ses inscriptions, d'un formateur = celles qu'il anime, d'une chargée = aucune ; filtrées selon l'appelant (SUPER_ADMIN : toutes ; ADMIN : celles qu'il anime ; STAGIAIRE : celles où il est inscrit) et triées par intitulé. Deux requêtes groupées pour toute la liste (`InscriptionRepository.findAllWithFormationByStagiaireIdIn`, `FormationRepository.findAllByFormateur_IdIn`), plus une pour un appelant stagiaire ; aucun N+1. Changement additif : aucun champ retiré ni renommé
- Tests exécutés : `MessageServiceImplTest` (4 nouveaux : chargée, formateur sans fuite des formations d'un autre formateur, stagiaire limité aux formations partagées, description complète) : RED (compilation : `ConversationFormationResponse` absent), puis GREEN ; `InscriptionRepositoryTest` et `FormationRepositoryTest` (une requête chacun) : écrits avant l'implémentation mais lancés seulement après (verts) ; `MessageControllerTest.getConversationsSerializesTheParticipantsFormations` documente le JSON ; `mvn test` complet sur PostgreSQL 16 jetable : 754 tests, 1 échec **déjà présent sur `origin/dev`** (`FlywayMigrationTest.flywayMigratedV7AndHibernateOnlyValidates` attend V7, `dev` contient V8)
- Revue : pas d'agent `review-code` disponible dans cet environnement : signalé ; diff relu à la main (autorisations par rôle, requêtes groupées, `formateur` paresseux lu par son seul identifiant). Aucun BLOCKING ni CRITICAL
- Documentation mise à jour : docs/tech.md (§7 `GET /api/messages`, `ConversationResponse`, `ConversationFormationResponse`), description Swagger, ce rapport ; journal du front `docs/charlotte/changements-back.md`
- État Git observé : seuls les fichiers de cette évolution sont modifiés
- Étape suivante : push et PR seulement sur demande de Manon
- Risques, divergences ou décisions attendues : expose à un formateur les formations (les siennes seulement) de ses interlocuteurs, et à un stagiaire les formations partagées : aucune donnée qu'ils ne voient pas déjà par `GET /api/formations`
## Fonctionnalité — Archiver une conversation (`feature/conversation-archive`, NOTES-20)

- Outil ayant préparé le rapport : Claude Code (session de Manon, D66 du front ; plan validé par Manon le 2026-11-30, migration comprise)
- Branche et HEAD observés : feature/conversation-archive / f63018f (= `origin/dev`) avant le commit
- Statut de la fiche et de docs/TICKETS.md : sans ticket (NOTES-20, #91 du front ; Q23 de `points-pour-charlotte.md`)
- Dépendances vérifiées : aucune ; part de `origin/dev` à jour. La PR #34 (`feature/conversation-formations`) touche aussi `ConversationResponse`, `MessageServiceImpl.getConversations` et `tech.md` §7 : petit conflit à résoudre par la branche fusionnée en second
- Travail réalisé : migration `V8__add_conversation_archives.sql` (table `conversation_archives`, une ligne par paire (utilisateur, interlocuteur) archivée, UNIQUE, FK `ON DELETE CASCADE`), entité `ConversationArchive`, `ConversationArchiveRepository` (`archive` en `INSERT … ON CONFLICT DO NOTHING`, idempotent même en concurrence ; `unarchive` ; `findArchivedPartnerIds`). `PATCH /api/messages/conversations/{id}/archive` et `/unarchive` (`204`, `404` utilisateur inconnu, idempotents). `GET /api/messages` ajoute `archived` à chaque conversation, propre à l'appelant. Décisions de Manon : un nouveau message ne désarchive pas ; l'archivage ne marque rien comme lu
- Tests exécutés : RED d'abord (endpoints `404`, table absente à la validation Hibernate, squelettes `UnsupportedOperationException`), puis GREEN. `mvn clean test` complet sur PostgreSQL 16 jetable neuf : 752 tests, 0 échec. `FlywayMigrationTest` attend désormais V8. Note : l'échec « attend V7, dev contient V8 » signalé dans les deux rapports précédents venait d'un `target/` périmé (V8 de la branche locale non poussée `feature/document-checklist`), pas de `origin/dev`, qui s'arrêtait à V7 ; `mvn clean` le fait disparaître
- Revue : pas d'agent `review-code` ni de skills `java-springboot` / `spring-boot-test-patterns` dans cet environnement : signalé ; diff relu à la main. Aucun BLOCKING ni CRITICAL. SUGGESTIONS non appliquées : (1) `404` sur un identifiant inconnu permet à un utilisateur connecté de savoir si un id existe, comme `PATCH …/read` déjà en place ; (2) on peut archiver une paire sans aucun message (ligne sans effet visible) ; le front ne propose l'action que sur une conversation existante
- Documentation mise à jour : docs/tech.md (§7 et `ConversationResponse`), docs/DB_MODEL.mmd, docs/DB_MODEL.md, descriptions Swagger, ce rapport ; journal du front `docs/charlotte/changements-back.md`
- État Git observé : seuls les fichiers de cette fonctionnalité sont modifiés
- Étape suivante : push et PR seulement sur demande de Manon
- Risques, divergences ou décisions attendues : changement de schéma (D66 cas 3, validé par Manon, à relire par Charlotte, Q23). Conflit de numéro de migration si `feature/document-checklist` (locale, V8) devait un jour être reprise : la renuméroter
## Évolution — E-mails des notifications, inscription, bienvenue (`feature/notification-emails`, NOTES-29, NOTES-30, NOTES-40)

- Outil ayant préparé le rapport : Claude Code (session de Manon, D66 du front ; plan validé par Manon le 2026-11-30)
- Branche et HEAD observés : feature/notification-emails / f63018f (= `origin/dev`) avant le commit
- Statut de la fiche et de docs/TICKETS.md : sans ticket (décisions de Manon M1 à M10, `docs/decisions/decisions-emails.md` du front ; Q21 et Q24 de `points-pour-charlotte.md`)
- Dépendances vérifiées : aucune ; part de `origin/dev` à jour. Indépendant des PR #34 et #35 (aucun fichier de la messagerie touché ; `tech.md` : sections Configuration, 5 et 8, pas la 7)
- Travail réalisé : (1) chaque notification part aussi par e-mail (`NotificationServiceImpl.notify`), sauf si le destinataire a déjà une notification non lue et non retirée de la cloche du même `type`, `entityType` et `entityId` ; envoi après le commit, asynchrone (`NotificationEmailDispatcher`, `AsyncConfig`, deux fils), échec journalisé sans faire échouer l'action ; lien vers `/messages/{id}`, `/formations/{id}` ou `/notifications` à partir de `app.frontend-url` (défaut dev `http://localhost:5173`, prod `https://portail.adac.asso.fr`, variable `APP_FRONTEND_URL` facultative) ; (2) gabarit commun avec la signature de la charte 2023 (activation, réinitialisation, notifications ; pas l'e-mail interne des retours), texte jamais en gris `#949598` ; l'e-mail d'activation devient un e-mail de bienvenue avec un lien vers `/activation?email=…` ; (3) nouveau type `FORMATION_ENROLLED`, créé à chaque inscription (`POST /api/formations/{id}/inscriptions` et `formationIds` de `POST /api/users/stagiaires`) par `EnrolmentNotifier`. Aucune migration (`notifications.type` est un `VARCHAR(50)`)
- Tests exécutés : RED d'abord (22 tests en échec pour la raison attendue après des squelettes sans comportement), puis GREEN ; nouveaux : `NotificationEmailDispatcherTest`, `EnrolmentNotifierTest`, cas e-mail de `NotificationServiceImplTest`, `EmailTemplateBuilderTest`, `EmailServiceImplTest`, `MessageNotificationIntegrationTest.aMessageEmailsTheRecipientOnceUntilTheNotificationIsRead` (vraie transaction, envoi asynchrone, règle « non lue ») ; `mvn clean test` complet sur PostgreSQL 16 jetable : 752 tests, 0 échec
- Revue : pas d'agent `review-code` disponible dans cet environnement : signalé ; diff relu à la main. Aucun BLOCKING ni CRITICAL. SUGGESTION appliquée sur décision de Manon : un compte suspendu (inactif après une activation) ne reçoit plus d'e-mail de notification ; la notification reste enregistrée. `mvn clean test` après ce changement : 754 tests, 0 échec
- Documentation mise à jour : docs/tech.md (Configuration, §5 inscriptions, §8 notifications, `NotificationResponse.type`), descriptions Swagger des deux endpoints d'inscription, ce rapport ; journal du front `docs/charlotte/changements-back.md`
- État Git observé : seuls les fichiers de ce changement sont modifiés
- Étape suivante : push et PR seulement sur demande de Manon
- Risques, divergences ou décisions attendues : changement de ce que les utilisateurs reçoivent (e-mails) et contrat additif (nouveau type de notification) ; textes provisoires (inscription, mention de confidentialité) en attendant ceux de l'ADAC (I5)
## Évolution — Parcours et qualifications d'un formateur (`feature/formateur-qualifications`, NOTES-07)

- Outil ayant préparé le rapport : Claude Code (session de Manon, D66 du front ; plan validé par Manon le 2026-11-30, décisions V1 à V12 de `docs/decisions/decisions-cv-formateurs.md` du front)
- Branche et HEAD observés : feature/formateur-qualifications / 05a82ad (= `origin/dev`) avant le premier commit
- Statut de la fiche et de docs/TICKETS.md : sans ticket (NOTES-07 de l'ADAC, indicateur Qualiopi 21 ; Q25 de `points-pour-charlotte.md`)
- Dépendances vérifiées : aucune ; part de `origin/dev` à jour. Indépendant de la PR #34 (aucun fichier de la messagerie touché ; `tech.md` : sections 6 et 8 et DTOs, pas la 7)
- Travail réalisé : (1) migration `V9__add_document_owner_user.sql` : `documents.owner_user_id` (FK `users`, index), contrainte `chk_documents_exactly_one_target` remplacée par `num_nonnulls(formation_id, inscription_id, owner_user_id) = 1` ; `Document.owner`, `DocumentRepository.findAllByOwner`, `DocumentResponse.userId` ; (2) `POST /api/documents` et `GET /api/documents` acceptent `userId` (exactement une cible parmi les trois) : `SUPER_ADMIN` sur tout compte formateur, `ADMIN` sur le sien seulement, sinon `403` ; compte inconnu `404`, compte non `ADMIN` `400`, dépôt sur un compte suspendu `409` (un compte jamais activé accepte) ; téléchargement et suppression d'un fichier de compte suivent les mêmes droits (le formateur peut supprimer un fichier qu'y a déposé la chargée), sans règle d'archivage ; stockage sous `users/<id>/` ; (3) `NotificationType.QUALIFICATION_UPLOADED` avec `sendsEmail() == false` (seul type sans e-mail), `EntityType.USER` (lien `/admin/formateurs/<id>`) ; un dépôt du formateur lui-même notifie chaque `SUPER_ADMIN` actif
- Tests exécutés : RED d'abord (compilation : `owner`, `findAllByOwner`, signatures à `userId`), puis GREEN ; nouveaux : `DocumentRepositoryTest` (+2, contrainte réelle), `DocumentMapperTest` (+2), `DocumentServiceImplTest` (+21), `DocumentControllerTest` (+2), `NotificationServiceImplTest` (+2), `FlywayMigrationTest` (attend V9) ; appels existants complétés par `userId` nul. `mvn clean test` complet sur PostgreSQL 16 jetable neuf : 798 tests, 0 échec
- Revue : pas d'agent `review-code` disponible dans cet environnement : signalé ; diff relu à la main. Aucun BLOCKING ni CRITICAL. SUGGESTIONS non appliquées : (1) les notifications aux chargées partent l'une après l'autre ; un échec arrête les suivantes (journalisé, le dépôt reste fait), même règle que les autres dépôts ; (2) un `ADMIN` reçoit `403` pour le compte d'un autre sans recherche préalable : il ne peut pas savoir si l'id existe
- Documentation mise à jour : docs/tech.md (§6, §8, `DocumentResponse`, `NotificationResponse`), docs/DB_MODEL.mmd, docs/DB_MODEL.md, descriptions Swagger, ce rapport ; journal du front `docs/charlotte/changements-back.md`
- État Git observé : seuls les fichiers de cette fonctionnalité sont modifiés
- Étape suivante : push et PR seulement sur demande de Manon
- Risques, divergences ou décisions attendues : changement de schéma (D66 cas 3) et de qui voit quoi (cas 1), décidés par Manon (V4, V5), à relire par Charlotte (Q25). Exception à la règle « chaque notification part par e-mail » limitée à ce type (V9). Durée de conservation des fichiers d'un formateur parti : question RGPD pour l'ADAC

## Évolution — Supports à envoyer d'un formateur (`feature/formateur-supports`, NOTES-08)

- Outil ayant préparé le rapport : Claude Code (session de Manon, D66 du front ; change OpenSpec `2026-11-30-formateur-documents` validé par Manon le 2026-11-30, décisions K1 à K10 de `docs/decisions/decisions-documents-formateur.md` du front)
- Branche et HEAD observés : feature/formateur-supports / 00162f4 (= `origin/dev`, après les merges de #34 et #37) avant le premier commit ; bb12dda avant ce rapport
- Statut de la fiche et de docs/TICKETS.md : sans ticket (NOTES-08 de l'ADAC, élargie ; Q26 de `points-pour-charlotte.md`)
- Dépendances vérifiées : NOTES-07 (V9, PR #37) mergée dans `dev`
- Travail réalisé : (1) migration `V10__add_document_category.sql` : `documents.category` (`QUALIFICATION` / `LIBRARY`), lignes de compte existantes à `QUALIFICATION`, contraintes `chk_documents_category_values` et `chk_documents_category_for_account` (catégorie si et seulement si compte) ; `DocumentCategory`, `Document.category`, `DocumentRepository.findAllByOwnerAndCategory`, `DocumentResponse.category` ; (2) `POST` et `GET /api/documents` acceptent `category` avec `userId` (défaut `QUALIFICATION`, donc le front d'avant reste juste ; `category` sans `userId` ou inconnue → `400`) ; la notification `QUALIFICATION_UPLOADED` ne part que pour `QUALIFICATION` ; (3) `POST /api/documents/{id}/copies` `{ formationId }` : copie indépendante d'un support dans une formation (fichier relu puis réécrit sous `formations/<id>/` par la nouvelle surcharge `StorageService.upload(byte[]…)`, nouveau `Document` déposé par l'appelant), droits du compte source puis règles d'un dépôt sur la formation (`403`, `409` archivée, `404`), `400` si la source n'est pas un support, notification `DOCUMENT_UPLOADED` aux inscrits ; fichier retiré si l'enregistrement échoue (`saveOrDeleteStoredFile`, partagé avec le dépôt)
- Tests exécutés : RED d'abord (compilation : `DocumentCategory`, `findAllByOwnerAndCategory`, `copyToFormation`, `upload(byte[])`), puis GREEN ; nouveaux : `DocumentRepositoryTest` (+3, contraintes réelles), `DocumentMapperTest`, `DocumentServiceImplTest` (+17), `DocumentControllerTest` (+6), `StorageServiceImplTest` (+2), `FlywayMigrationTest` (attend V10) ; stubs `upload(any(), …)` précisés en `any(MultipartFile.class)` (surcharge). `mvn clean test` complet sur PostgreSQL 16 jetable neuf : 833 tests, 1 échec connu et sans lien (`NotificationRepositoryTest.bellQueryOrdersMostRecentFirst`, instable sur `origin/dev`, signalé le 2026-11-23)
- Revue : pas d'agent `review-code` disponible dans cet environnement : signalé ; diff relu à la main. Aucun BLOCKING ni CRITICAL. Corrigé : la copie vérifiait la catégorie (`400`) avant les droits (`403`), ce qui laissait un formateur distinguer un CV d'un support sur un autre compte ; droits d'abord, test ajouté. SUGGESTIONS non appliquées : (1) la copie lit le fichier en mémoire, comme le dépôt (plafond de 10 Mo de `FileValidator`) ; (2) un appel par formation, sans endpoint groupé (le front agrège, comme les inscriptions)
- Documentation mise à jour : docs/tech.md (§6, §8, `DocumentResponse`), docs/DB_MODEL.mmd, docs/DB_MODEL.md, descriptions Swagger, ce rapport ; journal du front `docs/charlotte/changements-back.md`
- État Git observé : seuls les fichiers de cette fonctionnalité sont modifiés
- Étape suivante : push et PR seulement sur demande de Manon
- Risques, divergences ou décisions attendues : changement de schéma (D66 cas 3) décidé par Manon (K4), à relire par Charlotte (Q26) ; la chargée peut envoyer le support d'un formateur dans une formation d'un autre formateur (le back l'autorise comme tout dépôt de la chargée ; le front ne propose que les formations du formateur, K7)
