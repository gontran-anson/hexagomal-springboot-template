# ADR-0013 — Verrouillage optimiste : une version dans le modèle, ETag / If-Match dans l'API

- Statut : accepté
- Date : 2026-12-14

## Contexte

Deux personnes ouvrent la même fiche, chacune la modifie : sans contrôle, la seconde écrase la première sans le
savoir (*lost update*). Un verrou en base pendant l'édition est impossible en HTTP (pas de session) ; il faut
détecter le conflit à l'écriture.

## Décision

- **Chaque module généré a une colonne `version`** (`@Version` sur l'entité) : Hibernate écrit
  `UPDATE … WHERE id = ? AND version = ?` et l'augmente ; zéro ligne touchée → `ConflictException` (**409**).
- **La version est dans le modèle du domaine** (`Long version`, `null` tant qu'il n'est pas enregistré) : sans
  elle, le domaine ne pourrait ni comparer la version attendue, ni la rendre au client. Le service compare la
  version attendue à l'actuelle avant d'écrire ; `@Version` couvre la course entre la lecture et l'écriture.
- **HTTP standard** : `GET` et `PUT` renvoient `ETag: "3"` (et `version` dans le corps) ; `PUT` accepte
  `If-Match: "3"`. Version périmée → **409** plutôt que 412 : un seul code pour « modifié entre-temps », que le
  conflit soit vu par le service ou par la base.
- **`If-Match` est facultatif** : sans lui, la dernière écriture gagne (mais deux écritures simultanées restent
  détectées). Un client qui édite une fiche affichée doit l'envoyer.
- `JpaCrudAdapter.save` écrit tout de suite (`saveAndFlush`) : l'erreur sort de l'adaptateur (traduite en 409)
  et la version renvoyée est la nouvelle.

## Conséquences

- Un `PUT` qui ne change rien ne change pas la version (Hibernate n'écrit rien).
- Les entités écrites à la main (outil auth) n'ont pas de version : à ajouter de la même façon si besoin.
- `DELETE` ne contrôle pas la version (supprimer une fiche modifiée entre-temps reste voulu).
