# Agents IA : commencer ici

API REST Spring Boot 4 / Java 17, en **architecture hexagonale**. Le code s'écrit d'abord par **génération**
(`./hexa`) ; ensuite, on complète le code généré comme du code ordinaire.

## Philosophie

- **Domaine pur** : le métier (modèles, ports, services) vit dans `domain`, en Java seul ; toute technique
  (Spring, JPA, HTTP, Redis…) vit autour.
- **Ports** : un contrôleur appelle le domaine par un **port API** ; le domaine joint l'extérieur par un
  **port SPI**, qu'un **adaptateur** implémente.
- **Générer, puis modifier** : modules, relations, outils et migrations naissent d'une commande, jamais à la main.
- **À la demande** : un outil (cache, fichiers, e-mails, auth…) existe dans le projet seulement après `./hexa feature:add`.
- **Prouvé** : une tâche est finie quand `./hexa test` passe (tests et règles d'architecture ArchUnit).

## Carte

| Dossier | Contenu |
| --- | --- |
| `domain/` | Modèles (records), ports `port/api` et `port/spi`, services. Aucune dépendance |
| `application/` | Contrôleurs REST, DTO, `?include=` des relations : les adaptateurs entrants |
| `infrastructure/` | Adaptateurs sortants : entités JPA, stockage, cache, messages… |
| `launcher/` | Démarrage, `@Bean` de câblage, configuration, migrations SQL, tests fonctionnels |
| `features/` | Les outils optionnels, installés par `./hexa` (ne pas les copier à la main) |
| `docs/` | La documentation détaillée et les décisions (`docs/adr/`, qui font foi) |

Dans chaque module Maven, le code est rangé par fonctionnalité : `com.dev.api.<fonctionnalité>.<rôle>`.

## Faire une tâche

1. **Trouver la commande** qui produit le squelette (table ci-dessous), et la lancer avant d'écrire du code.
2. **Compléter le code** généré en suivant [regles.md](regles.md).
3. **Tester** : chaque nouvelle méthode de service a son test unitaire, chaque nouvel endpoint son test fonctionnel.
4. **Vérifier** : la tâche est finie quand `./hexa test` passe. Une règle ArchUnit qui casse se corrige dans le code.

| Besoin | Commande |
| --- | --- |
| Un modèle avec son CRUD | `./hexa module:create Post title:String author:User` |
| Une relation entre modèles | `./hexa relation:add User hasMany Post` |
| Un outil (cache, stockage, verrous, messages, e-mails, auth) | `./hexa feature:add cache` |
| Changer de base de données | `./hexa db:use postgres` |
| Modifier le schéma SQL | `./hexa migration:create add_phone_to_users` |
| Accélérer une liste filtrée ou triée | `./hexa index:add Post status createdAt` |
| Changer d'hébergeur de CI (GitHub, GitLab) | `./hexa ci:use gitlab` |
| Lancer l'API / tout vérifier | `./hexa dev` / `./hexa test` |

`./hexa` seul affiche toutes les commandes et leurs options.

## À lire selon la tâche

- **Écrire ou modifier du code** : [regles.md](regles.md), à chaque fois.
- **Nommer un concept, comprendre un terme du projet** : [glossaire.md](glossaire.md).
- **Approfondir un sujet** : `docs/ARCHITECTURE.md` (couches, ajouter une fonctionnalité), `docs/GENERATEUR.md`
  (modules, relations), `docs/OUTILS.md` (erreurs, pagination, fichiers, cache, verrous, messages, e-mails,
  transactions, migrations), `docs/EXPLOITATION.md` (sondes, métriques, traces, logs), `docs/AUTH.md`, `docs/TESTS.md`, `docs/API-DOC.md`.
- **Comprendre pourquoi** : `docs/adr/`.
