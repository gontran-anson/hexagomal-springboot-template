# ADR-0011 — Authentification : comptes et droits chez nous, connexion locale ou Keycloak

- Statut : accepté
- Date : 2026-12-09

## Contexte

Les projets créés depuis le template ont besoin d'authentifier les appels et de contrôler les droits par module.
Certains gèrent eux-mêmes la connexion (pas de dépendance externe) ; d'autres la confient à Keycloak (SSO,
fédération, double authentification gérée ailleurs). Dans les deux cas, les comptes, profils et droits font partie
du domaine : ils doivent rester dans notre base, quel que soit le fournisseur.

## Décision

- **Un seul modèle d'habilitation** : compte → profils → rôles, plus des rôles ajoutés ou retirés par compte.
  Un rôle est un droit élémentaire `ressource:action`, fixé par les migrations ; un profil groupe des rôles et se
  modifie par l'API. Droits effectifs mis en cache (`CachePort`), invalidés à chaque changement.
- **Trois outils** : `auth` (interne : comptes, profils, rôles, sécurité HTTP), installé par l'un des deux
  fournisseurs, qui s'excluent (`conflicts:`) : `auth-local` et `auth-keycloak`. Les deux implémentent les mêmes
  ports SPI : `TokenVerifierPort` (ce jeton est-il valide, pour qui ?) et `IdentityProviderPort` (créer la connexion
  d'un compte, la couper).
- **Sans état** : chaque requête porte son jeton (`Authorization: Bearer`, ou cookie `HttpOnly` pour un navigateur,
  avec protection CSRF). Tout est fermé par défaut (`app.auth.public-paths` pour l'ouvert) ; droits fins par
  `@PreAuthorize("hasAuthority('post:read')")` sur le contrôleur. 401/403/429 au format ProblemDetail.
- **Local** : jeton d'accès court (JWT HS256 ou jeton opaque) + session en base avec jeton de renouvellement à
  rotation et détection de réutilisation ; révocation par le cache. BCrypt, TOTP (RFC 6238), blocage après échecs,
  limite par IP, liens à usage unique hachés, réponses qui ne révèlent pas l'existence d'un compte.
- **Keycloak** : signature vérifiée localement (JWKS), puis introspection à la 1re rencontre d'un jeton, résultat en
  cache jusqu'à min(expiration, 5 min). Lien jeton → compte par `sub`, ou par e-mail vérifié pour un compte créé
  avant ; création des utilisateurs Keycloak par son API d'administration.
- **Générateur** : avec l'outil installé, chaque module demande son accès (`roles` par défaut, `authenticated`,
  `public`) ; `roles` ajoute les `@PreAuthorize` et une migration qui crée les rôles et les donne au profil `admin`.

## Conséquences

- Changer de fournisseur garde comptes, profils et rôles ; les comptes Keycloak se relient d'eux-mêmes par e-mail
  vérifié.
- Plusieurs instances : le cache Redis rend la révocation (local) et l'introspection (Keycloak) communes ; sans
  lui, chaque instance a son cache et la révocation n'est immédiate que sur l'instance qui l'a faite.
- Les tests fonctionnels s'authentifient (`TestAuthentication`, propre à chaque fournisseur) ; aucun Keycloak n'est
  nécessaire pour `./hexa test`.
- Hors périmètre pour l'instant : OIDC générique, serveur OAuth2 maison, audit en base.
