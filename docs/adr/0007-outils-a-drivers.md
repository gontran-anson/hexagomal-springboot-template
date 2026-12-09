# ADR-0007 — Outils techniques à « drivers » interchangeables

- Statut : accepté
- Date : 2026-12-08

## Contexte

Les services ont besoin des mêmes briques techniques : stocker des fichiers, mettre en cache, verrouiller,
publier des messages. La technologie change selon l'environnement (disque en dev, S3/MinIO/RustFS en prod ;
mémoire en test, Redis/RabbitMQ en prod) et d'un projet à l'autre. Le projet Node de l'équipe s'appuie sur
des abstractions de ce type (Drive, BentoCache) : le code métier est le même quelle que soit la technologie.

## Décision

- Chaque outil est **un port SPI générique** dans `common` (`ObjectStoragePort`, `CachePort`, `LockPort`,
  `MessagePublisherPort`), sans rien de spécifique à une technologie dans sa signature.
- Plusieurs **adaptateurs** dans `infrastructure/…/common/adapter/<outil>/`, choisis par `app.<outil>.driver`.
  Le driver par défaut ne demande aucune installation (mémoire, disque) : l'API démarre et se teste seule.
- Chaque driver actif enregistre sa **sonde** `/health`.
- Un même **test de contrat** joue contre chaque driver (disque et S3 réel via Testcontainers ; mémoire et
  Redis…) : c'est lui qui garantit l'interchangeabilité.
- Le cache reprend les idées de BentoCache : L1 mémoire + L2 Redis + bus d'invalidation, anti-ruée, grâce.

## Conséquences

- Passer de la mémoire à Redis, ou du disque à S3, est une ligne de configuration.
- Le port vise le plus petit dénominateur commun : une fonction propre à une technologie (versions d'objets
  S3, priorités RabbitMQ…) passe par un port dédié dans la fonctionnalité qui en a besoin, pas par le port générique.
- Les tests d'adaptateurs avec Docker sont ignorés (et non en échec) sur une machine sans Docker.
- Complété par [ADR-0010](0010-outils-optionnels-et-bases-interchangeables.md) : chaque outil est optionnel et
  s'ajoute par `./hexa feature:add`.
