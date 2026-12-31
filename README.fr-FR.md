# UniLogin — Minecraft 1.6.4 Forge

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · **Français** · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## Objectif

UniLogin est un mod d'authentification et d'inscription à autorité serveur pour Minecraft Java Edition 1.6.4 sur Forge 9.11.1.1345. Il maintient chaque joueur non authentifié ou non inscrit verrouillé tant qu'il n'a pas terminé son inscription ou sa connexion, protégeant ainsi les serveurs en mode hors ligne et à authentification mixte contre les parties non autorisées.

**UniLogin pour Forge 1.6.4 s’installe uniquement sur le serveur.** Les joueurs doivent tout de même utiliser un client équipé d’une version compatible de Forge/FML. Le client Minecraft sans modification ne peut pas se connecter. UniLogin ne fournit aucune interface graphique côté client. L’inscription et la connexion se font par commandes de chat. Les rappels apparaissent dans le chat.

- Inscrivez-vous avec `/register <password> <confirm>` et connectez-vous avec `/login <password>` ou `/l <password>`. La commande `/logout` verrouille à nouveau la session.
- Le serveur conserve les empreintes `bcrypt-sha256` des mots de passe, chacune avec son propre sel.
- Isolation des joueurs, limites de tentatives, délai d'authentification, bannissements temporaires de compte/IP, sessions IP, journalisation d'audit, localisation et commandes d'administration configurables.
- Version : Minecraft 1.6.4 · Forge 9.11.1.1345 · Java 8 · version du mod 1.0.0.
- [Téléchargement](https://github.com/Codfish789/UniLogin/releases/tag/1.6.4-Forge) · [`UniLogin-1.0.0-1.6.4-Forge.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.6.4-Forge/UniLogin-1.0.0-1.6.4-Forge.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.6.4-Forge/SHA256SUMS.txt)

Avant l’installation, comparez la somme SHA-256 du fichier JAR à celle du fichier joint `SHA256SUMS.txt`. Avant toute mise à jour, arrêtez le serveur et sauvegardez ensemble le monde, la configuration et la base de données.

Sur les serveurs dédiés avec `online-mode=true`, UniLogin ignore par défaut sa propre étape de connexion. Conservez ce réglage dans `server.properties`. Pour exiger un mot de passe supplémentaire, après le premier démarrage, réglez `auth.enableInOnlineMode` sur `true` dans `config/unilogin/config.json`. Forge 1.6.4 utilise les commandes du chat et ignore `premium.policy`.

## Utilisation

### Installation

1. Installez Minecraft 1.6.4 avec Forge 9.11.1.1345.
2. Placez `UniLogin-1.0.0-1.6.4-Forge.jar` dans le répertoire `mods/` du serveur.
3. Démarrez le serveur. Au premier démarrage, UniLogin crée sa configuration et sa base de données sous `config/unilogin/`.

### Première connexion

Seul le mode `lockdown` est disponible dans cette version. Le joueur conserve son monde et son mode de jeu. Le serveur bloque les déplacements, les interactions et l’accès aux conteneurs jusqu’à l’authentification. Si vous choisissez `void`, le serveur applique `lockdown`.

- S'inscrire dans le chat : `/register <password> <confirm>`.
- Se connecter dans le chat : `/login <password>` (alias : `/l <password>`).
- `/logout` renvoie le joueur à l'état verrouillé.
- Le délai d'authentification par défaut est de 60 secondes et la limite de tentatives par défaut est de 3.

### Commandes

| Commande | Description |
|---|---|
| `/register <password> <confirm>` | Créer un compte et se connecter. |
| `/login <password>`, `/l <password>` | Se connecter avec un mot de passe. |
| `/logout` | Se déconnecter et revenir à l'état verrouillé. |
| `/changepassword <old> <new>` | Changer le mot de passe du compte. |
| `/unregister <password>` | Supprimer son propre compte si cette option est activée. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `reload`, `purge` | Commandes d’administration pour la console, RCON et les opérateurs authentifiés. |

- Les mots de passe font de 6 à 64 caractères et peuvent contenir des lettres, des chiffres et `_ . - ! @ # % ^ & * + = ?`. Un mot de passe ne peut pas être identique au nom d'utilisateur ni figurer sur la liste intégrée des mots de passe courants.
- Configuration : `config/unilogin/config.json`. Elle couvre le délai et le nombre de tentatives d'authentification, le mode d'isolation, l'affichage et l'intervalle des rappels, le stockage, les bannissements, les sessions, la localisation et les options associées. Redémarrez le serveur ou exécutez `/unilogin reload` pour appliquer les modifications prises en charge.
- Stockage : SQLite est utilisé par défaut sous `config/unilogin/` ; H2, MySQL/MariaDB et PostgreSQL sont pris en charge par configuration.
- Pour une connexion directe, réglez `proxy.mode` sur `NONE`. UniLogin ne prend pas encore en charge la transmission des adresses IP par `BUNGEE` ou `VELOCITY`. Dans ces deux modes, le serveur ne considère pas l’adresse du proxy comme celle du joueur et désactive les sessions, les bannissements et les limites d’inscription par IP.
- Cette version inclut **H2 2.1.214**. Avant toute mise à niveau ou tout changement de chargeur de mods, arrêtez le serveur et sauvegardez la base de données. Vérifiez la compatibilité de la version du moteur H2, du format de fichier et des noms de classes du JAR. Ces noms peuvent varier même si la version de H2 reste la même. En cas d’incompatibilité, utilisez la version et le JAR d’origine pour exporter en SQL les données d’une copie de la base. Importez le SQL dans une nouvelle base avec la version cible. N’écrasez pas les fichiers d’origine.

## Fonctionnement

- Les clients compatibles avec le protocole 1 protègent les requêtes d’authentification sur `unilogin` avec RSA-2048 OAEP-SHA-256 et AES-128-GCM. Les commandes de chat ne bénéficient pas de ce chiffrement.
- Pendant le verrouillage, le serveur masque les entrées des autres joueurs dans la liste des joueurs et leurs données du tableau des scores. Après l’authentification, il synchronise à nouveau les données que le joueur peut consulter. UniLogin écarte les messages publics et privés destinés au joueur pendant le verrouillage. Après l’authentification, le joueur ne reçoit que les nouveaux messages.
- Cette version utilise le schéma 1 et l’API 1.0.0. Minecraft 1.6.4 ne dispose pas d’UUID de joueur. Les comptes sont identifiés par le nom d’utilisateur en minuscules. Les commandes `binduuid` et `migrate` ne sont pas disponibles.

## Compilation

- Exécutez le wrapper Gradle 9.5.0 fourni avec le **JDK 25**. La première compilation nécessite un accès réseau pour télécharger les dépendances.
- Utilisez le **JDK 8** pour la compilation.
- Compiler l'Universal Jar :

```bash
./gradlew clean build
```

Sous Windows, utilisez `gradlew.bat clean build`.

- Installez uniquement `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar`. Les fichiers portant la mention `dev` ou `dev-shadow` sont destinés au développement.
- Exécutez les tests avec `./gradlew test`.

## Licence

MITNC-1.0 — voir [LICENSE](LICENSE).

Les composants tiers intégrés au jar et leurs licences sont répertoriés dans [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
