# ADR-0012 — Relations entre modèles : des identifiants dans le domaine, assemblées en lot à la sortie

- Statut : accepté
- Date : 2026-12-14

## Contexte

Une API a besoin de relations (un `Post` et son auteur, ses commentaires, ses tags), dans un même module comme
entre modules. L'approche ORM habituelle (`@ManyToOne`, `@OneToMany`, chargement paresseux d'Hibernate) casse
l'hexagone : l'entité JPA sortirait de l'infrastructure, un module dépendrait des entités d'un autre, et le
chargement paresseux cache des requêtes (N+1) derrière un simple accesseur.

## Décision

- **Le domaine ne connaît que des identifiants** : `Post.authorId`, jamais un `User`. Une référence est une
  colonne + clé étrangère (belongsTo, déclarée par un champ : `author:User`, `parent:Category:optional`).
- **Chaque référence ouvre la relation inverse** : le port API du module qui référence gagne `listByAuthor(ids)`
  (en lot) et `listByAuthor(ids, page)` (paginé), et tout port API a `getAll(ids)`. C'est tout ce qu'il faut pour
  hasMany, hasOne et hasManyThrough, sans toucher au module référencé.
- **belongsToMany** : une table de liaison sans suppression logique (un lien retiré disparaît), avec son port,
  son service et son adaptateur dans le module qui déclare la relation. Ses liens sont retirés quand l'un des
  deux côtés est supprimé.
- **Preload** : `?include=a,b.c` (3 niveaux au plus), rendu dans `application` par `<M>Includes`. Une relation
  = un composant `Relation<M>` qui charge sa valeur **pour toute la liste en une requête**. Une relation
  `--preload` est toujours incluse. Nom inconnu → 400.
- **Lazy** : une sous-ressource paginée par relation (`GET /users/{id}/posts`), son propre contrôleur.
- **Suppression** : une relation hasMany / hasOne déclare `keep` (défaut, ADR-0009), `cascade` ou `restrict`, sous
  forme de `@Bean OnDelete`. Tout service généré supprime par `DeletionRulesPort`, qui applique les règles du
  modèle puis la suppression **dans une transaction** (une cascade refusée plus loin annule tout).
- **Droits** : avec l'outil auth, inclure une relation demande le droit de lecture du module visé
  (`@PreAuthorize` sur `load`), une sous-ressource celui des deux modules.
- `./hexa relation:add` / `relation:remove` génèrent ou retirent tout cela ; le code existant n'est modifié
  qu'entre repères (`hexa:begin relation-<nom>`).

## Conséquences

- Pas de N+1 par construction : le nombre de requêtes dépend du nombre de relations incluses, pas de la taille
  de la page. En contrepartie, le preload d'un hasMany charge tous les enfants des éléments de la page.
- Les modules restent indépendants : une relation dépend des ports API de l'autre module, jamais de ses entités ;
  `module:remove` refuse tant qu'une relation l'utilise.
- Un module écrit à la main ne bénéficie des règles `--on-delete` que s'il supprime par `DeletionRulesPort`.
- Les tables de liaison sont la seule exception à « toute table a `deleted_at` » (ADR-0009).
