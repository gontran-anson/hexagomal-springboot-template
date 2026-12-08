# ADR-0006 — Ports API (entrants) et SPI (sortants), un port API par ressource

- Statut : accepté — remplace [ADR-0002](0002-use-case-as-inbound-port.md)
- Date : 2026-12-08

## Contexte

L'ADR-0002 faisait du cas d'usage (classe concrète, méthode `execute`) le port entrant, sans interface, et
appelait « port » les seules interfaces sortantes. À l'usage, le vocabulaire prêtait à confusion avec celui de
l'équipe et du projet d'origine : pour nous, **le port est ce que le contrôleur utilise pour appeler le
domaine**, et **l'adaptateur est ce que le domaine appelle pour joindre l'extérieur**. Un CRUD produisait aussi
cinq classes de cas d'usage et un contrôleur à cinq dépendances.

## Décision

- `domain/<fonctionnalité>/port/api/` : les interfaces **appelées par les adaptateurs entrants** (contrôleurs,
  handlers de messages). **Une interface par ressource** : `UserServicePort` (`create`, `get`, `list`,
  `update`, `delete` + opérations métier). Données d'entrée en records imbriqués (`UserServicePort.Command`).
- `domain/<fonctionnalité>/service/` : `UserService implements UserServicePort` — classe `final`, ports SPI
  reçus par le constructeur, aucune annotation. C'est là qu'est le métier.
- `domain/<fonctionnalité>/port/spi/` : les interfaces **appelées par le domaine** pour joindre l'extérieur
  (`UserPersistencePort`, `ObjectStoragePort`, `CachePort`…).
- `infrastructure/<fonctionnalité>/adapter/` : les **adaptateurs**, qui implémentent les ports SPI.
- Un contrôleur ne dépend que de ports API ; il ne voit ni service concret, ni port SPI (vérifié par `ArchitectureTest`).

## Conséquences

- Vocabulaire aligné sur l'équipe et sur payment-ms ; les mots « port API / port SPI » disent qui appelle qui.
- Un CRUD = un port API + un service, au lieu de cinq classes ; le contrôleur a une seule dépendance.
- Le port API a une seule implémentation en production : c'est assumé. Il sert de contrat lisible (ce que la
  ressource sait faire, sans le code) et de frontière vérifiable par ArchUnit.
- Un service qui grossit se découpe en plusieurs services derrière le même port, ou en plusieurs ports
  (`UserServicePort`, `UserAdminServicePort`) : la frontière ne bouge pas.
