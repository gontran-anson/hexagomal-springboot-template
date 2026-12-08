# ADR-0002 — Le cas d'usage est le port entrant (pas d'interface)

- Statut : **remplacé** par [ADR-0006](0006-ports-api-et-spi.md) (2026-12-08)
- Date : 2026-12-08

## Contexte

L'hexagonal « livre » déclare chaque port entrant comme une interface (`PlaceOrderUseCase`) implémentée par
un service (`PlaceOrderService`). Le projet d'origine le faisait (`port/api/*ServicePort` + `services/*`),
avec des interfaces fourre-tout (`CrudPort`) regroupant de nombreuses méthodes.

Constat : chaque interface n'a **qu'une** implémentation, ne sera jamais remplacée par une autre, et double
le nombre de fichiers à lire et à maintenir.

## Décision

- Un cas d'usage est une classe concrète `final` du domaine, nommée par un verbe, avec **une seule méthode
  publique `execute`** (esprit des *actions* de `server-portal`).
- Le contrôleur dépend directement de cette classe.
- Les **ports sortants**, eux, restent des interfaces : ils ont réellement plusieurs implémentations
  (adaptateur de prod, fake de test) et c'est là qu'est l'inversion de dépendance.

## Conséquences

- La direction des dépendances est intacte : l'adaptateur entrant dépend du domaine, jamais l'inverse.
- Un cas d'usage = un fichier ; pas d'interface `CrudPort` qui oblige à implémenter des méthodes inutiles.
- Si un jour un cas d'usage doit avoir deux implémentations, on extrait l'interface à ce moment-là
  (refactoring mécanique, local).
