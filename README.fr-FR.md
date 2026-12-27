# UniLogin — Minecraft 1.6.4 Forge

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · **Français** · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## Objectif

UniLogin est un mod d'authentification et d'inscription à autorité serveur pour Minecraft Java Edition 1.6.4 sur Forge 9.11.1.1345. Il maintient chaque joueur non authentifié ou non inscrit verrouillé tant qu'il n'a pas terminé son inscription ou sa connexion, protégeant ainsi les serveurs en mode hors ligne et à authentification mixte contre les parties non autorisées.

Le même Universal Jar est installé sur le serveur et, en option, sur le client. L'add-on client est facultatif : les clients vanilla peuvent s'authentifier entièrement par commandes de chat.

- Inscription et connexion via des commandes de chat ou une interface graphique facultative en jeu.
- Protocole d'authentification chiffré ; les mots de passe sont stockés uniquement sous forme de hachages salés.
- Isolation des joueurs, limites de tentatives, délai d'authentification, bannissements temporaires de compte/IP, sessions IP, journalisation d'audit, localisation et commandes d'administration configurables.
- Version : Minecraft 1.6.4 · Forge 9.11.1.1345 · Java 8 · version du mod 1.0.0.
- Artefact : `UniLogin-1.0.0-1.6.4-Forge.jar`.

## Utilisation

### Installation

1. Installez Minecraft 1.6.4 avec Forge 9.11.1.1345.
2. Placez `UniLogin-1.0.0-1.6.4-Forge.jar` dans le répertoire `mods/` du serveur. Ce fichier unique est à la fois le build serveur et le build client.
3. Pour utiliser l'interface de connexion facultative, placez également le même jar dans le répertoire `mods/` du client.
4. Démarrez le serveur. Au premier démarrage, UniLogin crée sa configuration et sa base de données sous `config/unilogin/`.

Cette branche est réservée au serveur : il n'y a pas d'interface graphique cliente. Utilisez les commandes de chat pour l'inscription et la connexion ; le serveur envoie des rappels par chat sur cette version.

### Première connexion

Le mode d'isolation par défaut est `lockdown` : le joueur reste à sa position d'origine et dans son mode de jeu d'origine et ne peut ni se déplacer ni interagir avant son authentification. `void` n'est pas disponible sur cette version de Minecraft (pas de prise en charge des dimensions personnalisées par data pack) ; un réglage `void` explicite revient à `lockdown`.

- S'inscrire dans le chat : `/register <password> <confirm>`.
- Se connecter dans le chat : `/login <password>` (alias : `/l <password>`).
- Avec l'add-on client installé, `/login gui` (ou l'invite) ouvre l'écran de connexion. Cet écran permet de basculer vers les commandes de chat ou de se déconnecter.
- Après une authentification réussie, le joueur est replacé à sa position et dans son mode de jeu d'origine et peut se déplacer et interagir normalement.
- `/logout` renvoie le joueur à l'état verrouillé.
- Le délai d'authentification par défaut est de 60 secondes et la limite de tentatives par défaut est de 3.

### Commandes

| Commande | Description |
|---|---|
| `/register <password> <confirm>` | Créer un compte et se connecter. |
| `/login <password>`, `/l <password>` | Se connecter avec un mot de passe. |
| `/login gui`, `/unilogin gui` | Ouvrir l'écran de connexion (nécessite l'add-on client). |
| `/logout` | Se déconnecter et revenir à l'état verrouillé. |
| `/changepassword <old> <new>` | Changer le mot de passe du compte. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | Commandes d'administration (niveau de permission 4 par défaut). |

- Les mots de passe font de 6 à 64 caractères et peuvent contenir des lettres, des chiffres et `_ . - ! @ # % ^ & * + = ?`. Un mot de passe ne peut pas être identique au nom d'utilisateur ni figurer sur la liste intégrée des mots de passe courants.
- Configuration : `config/unilogin/config.json`. Elle couvre le délai et le nombre de tentatives d'authentification, le mode d'isolation, l'affichage et l'intervalle des rappels, le stockage, les bannissements, les sessions, la localisation et les options associées. Redémarrez le serveur ou exécutez `/unilogin reload` pour appliquer les modifications prises en charge.
- Stockage : SQLite est utilisé par défaut sous `config/unilogin/` ; H2, MySQL/MariaDB et PostgreSQL sont pris en charge par configuration.

## Fonctionnement

- **Autorité du serveur.** L'état des comptes, les challenges, les échéances, les compteurs de tentatives et les bannissements sont conservés sur le serveur. L'interface client n'est qu'une vue ; le serveur ne fait jamais confiance à un indicateur « authentifié » fourni par le client.
- **Échange chiffré.** Après l'arrivée vanilla, le serveur envoie un challenge chiffré via la charge utile personnalisée `unilogin:auth`. Le client répond par une requête protégée par RSA-2048 OAEP-SHA-256 et AES-128-GCM ; les ID de requête, les données associées et les nonces à usage unique empêchent les rejeux. Les mots de passe sont stockés sous forme de hachages `bcrypt-sha256`.
- **Isolation.** Les joueurs non authentifiés sont verrouillés avant le début du jeu normal. En mode `void`, le mod utilise une dimension de data pack pure (`unilogin:void` ; sans enregistrement de dimension Java), place le joueur en SPECTATOR à un point d'ancrage privé et fige ses déplacements et interactions. En mode `lockdown`, le joueur reste à sa position et dans son mode de jeu d'origine, tout déplacement, toute interaction et tout accès aux conteneurs étant bloqués. Le regard à la souris est autorisé ; tout écart de position est immédiatement corrigé.
- **Confidentialité et récupération en état verrouillé.** Pendant le verrouillage, la liste des onglets, les métadonnées de scoreboard, d'équipe et de barre de boss des autres joueurs ainsi que le chat sont masqués, et l'écran affiche des rappels persistants sous forme de titre/sous-titre/barre d'action. Après l'authentification, la position, le mode de jeu et les métadonnées d'origine sont restaurés ; `/logout` les masque de nouveau. La récupération à la reconnexion ramène à un endroit sûr les joueurs bloqués dans le vide.
- **Chat et GUI.** Le serveur pilote le même parcours via des commandes de chat et des messages vanilla localisés de titre/barre d'action. Si l'add-on client est installé, `/login gui` ouvre l'écran de connexion ; sinon, le parcours par chat reste entièrement utilisable.
- **Compatibilité.** Pour une même version de Minecraft, les builds Forge, Fabric et NeoForge (lorsqu'ils existent) partagent le protocole 1, le schéma 1 et l'API 1.0.0, afin que les mêmes comptes et la même base de données puissent être utilisés d'un loader à l'autre. Des versions de Minecraft différentes ne sont pas compatibles au niveau du protocole. L'add-on client doit correspondre à la version de Minecraft et au loader du serveur.

## Compilation

- Prérequis : **JDK 8 (Gradle 9.5.0 needs a modern launcher JDK)**, le wrapper Gradle inclus dans le dépôt (Gradle 9.5.0), et un accès réseau lors de la première compilation pour télécharger les dépendances Minecraft/loader.
- Compiler l'Universal Jar :

```bash
./gradlew clean build
```

Sous Windows, utilisez `gradlew.bat clean build`.

- Résultat : `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar` — l'unique artefact. C'est l'Universal Jar destiné à la fois au serveur et au client.
- Exécutez les tests avec `./gradlew test`.

## Licence

MITNC-1.0 — voir [LICENSE](LICENSE).

Les composants tiers intégrés au jar et leurs licences sont répertoriés dans [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
