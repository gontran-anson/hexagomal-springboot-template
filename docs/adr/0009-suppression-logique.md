# ADR-0009 — La suppression est logique (soft delete)

- Statut : accepté
- Date : 2026-12-08

## Contexte

Une suppression physique (`DELETE FROM`) perd l'historique et casse les références : on ne peut pas supprimer un
`User` encore cité par un `Post` (409), et une erreur de manipulation est définitive.

## Décision

- Toute entité étend `AuditableEntity`, annotée `@SoftDelete(strategy = TIMESTAMP, columnName = "deleted_at")`
  (Hibernate). Un `delete` devient `UPDATE … SET deleted_at = <maintenant>` ; toute lecture JPA (`findById`,
  `findAll`, `existsById`, requêtes dérivées, JPQL) ajoute `deleted_at IS NULL`. Aucun code dans les adaptateurs.
- Chaque table a la colonne `"deleted_at" TIMESTAMP(6) WITH TIME ZONE` (le générateur l'écrit).
- Les références vers un élément supprimé **restent** (la ligne existe, la clé étrangère tient), sauf règle
  `--on-delete=cascade|restrict` d'une relation (ADR-0012). Une **nouvelle**
  référence vers lui est refusée : `existsById` répond `false` → 422.
- Le domaine n'en sait rien : `deleteById` du port SPI garde le même contrat vu de lui (l'élément disparaît).

## Conséquences

- Supprimer un modèle référencé ne donne plus de 409 ; les données qui le référencent gardent leur `xxxId`
  (un `GET` sur cet id répond 404).
- **Unicité** : une ligne supprimée occupe toujours sa valeur. Sur PostgreSQL, un index unique partiel
  `CREATE UNIQUE INDEX … WHERE deleted_at IS NULL` libère la valeur ; H2 ne le permet pas (en dev, contrôler
  l'unicité dans le service, `existsByEmail` ignorant déjà les supprimés).
- **SQL natif** (`@Query(nativeQuery = true)`) : non filtré, ajouter `deleted_at IS NULL` à la main.
- Pas de restauration ni de purge fournies : à ajouter (requête native) quand un besoin réel apparaît.
- RGPD : une suppression logique n'efface pas les données personnelles ; une demande d'effacement demande une
  purge ou une anonymisation explicite.
