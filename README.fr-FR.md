# UniLogin — Minecraft 1.21.11 Fabric

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · **Français** · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## Objectif

UniLogin est un mod d'authentification et d'inscription à autorité serveur pour Minecraft Java Edition 1.21.11 sur Fabric 0.20.1. Il maintient chaque joueur non authentifié ou non inscrit verrouillé tant qu'il n'a pas terminé son inscription ou sa connexion, protégeant ainsi les serveurs en mode hors ligne et à authentification mixte contre les parties non autorisées.

Installez le fichier Universal Jar sur le serveur. Les joueurs peuvent utiliser les commandes de chat sans installer UniLogin sur le client.

- Inscription et connexion via des commandes de chat ou une interface graphique facultative en jeu.
- Le serveur conserve les empreintes `bcrypt-sha256` des mots de passe, chacune avec son propre sel.
- Isolation des joueurs, limites de tentatives, délai d'authentification, bannissements temporaires de compte/IP, sessions IP, journalisation d'audit, localisation et commandes d'administration configurables.
- Version : Minecraft 1.21.11 · Fabric 0.20.1 · Java 21 · version du mod 1.0.0.
- [Téléchargement](https://github.com/Codfish789/UniLogin/releases/tag/1.21.11-Fabric) · [`UniLogin-1.0.0-1.21.11-Fabric.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.21.11-Fabric/UniLogin-1.0.0-1.21.11-Fabric.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.21.11-Fabric/SHA256SUMS.txt)

Avant l’installation, comparez la somme SHA-256 du fichier JAR à celle du fichier joint `SHA256SUMS.txt`. Avant toute mise à jour, arrêtez le serveur et sauvegardez ensemble le monde, la configuration et la base de données.

Sur les serveurs dédiés avec `online-mode=true`, UniLogin ignore par défaut sa propre étape de connexion. Conservez ce réglage dans `server.properties`. Pour exiger un mot de passe supplémentaire, après le premier démarrage, réglez `auth.enableInOnlineMode` sur `true` dans `config/unilogin/config.json`. Remplacez aussi la valeur par défaut `"PREMIUM_AUTO_PASS"` de `premium.policy` par `"REQUIRE_ALL"`.

## Utilisation

### Installation

1. Installez Minecraft 1.21.11 avec Fabric 0.20.1. Installez également une version compatible de Fabric API partout où vous installez UniLogin.
2. Placez `UniLogin-1.0.0-1.21.11-Fabric.jar` dans le répertoire `mods/` du serveur.
3. Pour utiliser l'interface de connexion facultative, placez également le même jar dans le répertoire `mods/` du client.
4. Démarrez le serveur. Au premier démarrage, UniLogin crée sa configuration et sa base de données sous `config/unilogin/`.

Si l'add-on client est installé, l'écran de connexion s'affiche lorsque le serveur le demande ; sans l'add-on client, les commandes de chat restent entièrement utilisables.

> L’option **Mémoriser le mot de passe** enregistre le mot de passe dans `config/unilogin/client.json` avec une obfuscation réversible. Toute personne pouvant lire ce fichier peut retrouver le mot de passe. Laissez cette option désactivée sur un ordinateur partagé.

### Première connexion

Le mode d'isolation par défaut est `void` : le joueur est déplacé dans la dimension de data pack `unilogin:void` en mode SPECTATOR et ne peut ni se déplacer ni interagir avant son authentification. `lockdown` est disponible comme solution de rechange explicite.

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
| `/unregister <password>` | Supprimer son propre compte si cette option est activée. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | Commandes d'administration (niveau de permission 4 par défaut). |

- Les mots de passe font de 6 à 64 caractères et peuvent contenir des lettres, des chiffres et `_ . - ! @ # % ^ & * + = ?`. Un mot de passe ne peut pas être identique au nom d'utilisateur ni figurer sur la liste intégrée des mots de passe courants.
- Configuration : `config/unilogin/config.json`. Elle couvre le délai et le nombre de tentatives d'authentification, le mode d'isolation, l'affichage et l'intervalle des rappels, le stockage, les bannissements, les sessions, la localisation et les options associées. Redémarrez le serveur ou exécutez `/unilogin reload` pour appliquer les modifications prises en charge.
- Stockage : SQLite est utilisé par défaut sous `config/unilogin/` ; H2, MySQL/MariaDB et PostgreSQL sont pris en charge par configuration.
- Pour une connexion directe, réglez `proxy.mode` sur `NONE`. UniLogin ne prend pas encore en charge la transmission des adresses IP par `BUNGEE` ou `VELOCITY`. Dans ces deux modes, le serveur ne considère pas l’adresse du proxy comme celle du joueur et désactive les sessions, les bannissements et les limites d’inscription par IP.
- Cette version inclut **H2 2.2.224**. Avant toute mise à niveau ou tout changement de chargeur de mods, arrêtez le serveur et sauvegardez la base de données. Vérifiez la compatibilité de la version du moteur H2, du format de fichier et des noms de classes du JAR. Ces noms peuvent varier même si la version de H2 reste la même. En cas d’incompatibilité, utilisez la version et le JAR d’origine pour exporter en SQL les données d’une copie de la base. Importez le SQL dans une nouvelle base avec la version cible. N’écrasez pas les fichiers d’origine.

## Fonctionnement

- **Autorité du serveur.** L'état des comptes, les challenges, les échéances, les compteurs de tentatives et les bannissements sont conservés sur le serveur. L'interface client n'est qu'une vue ; le serveur ne fait jamais confiance à un indicateur « authentifié » fourni par le client.
- Les clients compatibles avec le protocole 1 protègent les requêtes d’authentification sur `unilogin:auth` avec RSA-2048 OAEP-SHA-256 et AES-128-GCM. Les commandes de chat ne bénéficient pas de ce chiffrement.
- **Isolation.** Les joueurs non authentifiés sont verrouillés avant le début du jeu normal. En mode `void`, le mod utilise une dimension de data pack pure (`unilogin:void` ; sans enregistrement de dimension Java), place le joueur en SPECTATOR à un point d'ancrage privé et fige ses déplacements et interactions. En mode `lockdown`, le joueur reste à sa position et dans son mode de jeu d'origine, tout déplacement, toute interaction et tout accès aux conteneurs étant bloqués. Le regard à la souris est autorisé ; tout écart de position est immédiatement corrigé.
- **Confidentialité et récupération en état verrouillé.** UniLogin écarte les messages publics et privés destinés au joueur pendant le verrouillage. Après l’authentification, le joueur ne reçoit que les nouveaux messages. Pendant le verrouillage, le joueur ne voit ni les entrées des autres joueurs dans la liste accessible avec Tab, ni leurs données de tableau des scores, d’équipe ou de barre de boss. Les rappels restent visibles dans les titres, les sous-titres et la barre d’action. Après l'authentification, la position, le mode de jeu et les métadonnées d'origine sont restaurés ; `/logout` les masque de nouveau. La récupération à la reconnexion ramène à un endroit sûr les joueurs bloqués dans le vide.
- **Chat et GUI.** Le serveur pilote le même parcours via des commandes de chat et des messages vanilla localisés de titre/barre d'action. Si l'add-on client est installé, `/login gui` ouvre l'écran de connexion ; sinon, le parcours par chat reste entièrement utilisable.
- Pour chaque version de Minecraft, les chargeurs de mods pris en charge partagent le protocole 1, le schéma 1 et l’API 1.0.0. Avant de réutiliser des données, vérifiez le moteur de base de données, le schéma et le format des fichiers. Si vous installez l’extension cliente, choisissez la même version de Minecraft et le même chargeur que sur le serveur.

## Compilation

- Exécutez le wrapper Gradle 9.9.4 fourni avec le **JDK 25**. La première compilation nécessite un accès réseau pour télécharger les dépendances.
- Utilisez le **JDK 21** pour la compilation.
- Compiler l'Universal Jar :

```bash
./gradlew clean build
```

Sous Windows, utilisez `gradlew.bat clean build`.

- Installez uniquement `build/libs/UniLogin-1.0.0-1.21.11-Fabric.jar`. Les fichiers portant la mention `dev` ou `dev-shadow` sont destinés au développement.
- Exécutez les tests avec `./gradlew test`.

## Licence

MITNC-1.0 — voir [LICENSE](LICENSE).

Les composants tiers intégrés au jar et leurs licences sont répertoriés dans [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
