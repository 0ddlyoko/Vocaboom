# Vocaboom

Mod Fabric pour Minecraft 1.21.1 : dis le nom d'un bloc, d'un objet ou d'une créature, il disparaît.
La reconnaissance vocale tourne sur chaque PC (Vosk, packs de langue téléchargés depuis le menu VOCABOOM).

## Compiler

Prérequis : un JDK **25 ou plus** pour lancer Gradle (le mod est compilé pour Java 21).

```bash
./gradlew build
```

Le jar sort dans `build/libs/vocaboom-<version>.jar`. Il va dans `mods/` **du serveur et de chaque joueur**, avec
Fabric API et Simple Voice Chat. Fabric Language Kotlin est inclus dans le jar.

## Publier une version

GitHub Actions compile et teste à chaque push et pull request (le jar est téléchargeable dans l'onglet *Actions*).
Sur `master`, si la version `mod_version` de `gradle.properties` n'a pas encore de release, le workflow crée la release
`v<version>` avec le jar. Pour publier : augmenter `mod_version`, commiter, pousser.

## Organisation

- `src/main/kotlin` : code commun (serveur + client).
- `src/client/kotlin` : code client uniquement (écrans, micro, reconnaissance Vosk).
- `src/main/resources` : assets, data et `fabric.mod.json` (la version vient de `gradle.properties`).
- Versions (Minecraft, Fabric, Kotlin, Simple Voice Chat, Vosk) : `gradle.properties`.

## Mots et familles

Les noms officiels du jeu (dans la langue du pack) sont reconnus automatiquement. Les mots en plus se rangent ici :

- **Raccourcis** (« fer », « or », « diamant »…) : `src/main/resources/assets/vocaboom/dictionaries/<langue>.json`,
  une entrée `{"words": [...], "type": "block|item|entity|potion|family", "target": "<id>"}`.
- **Familles** (« arbre », « minerai », « neige », « terre », « verre », « fleur ») : une famille `vocaboom:<nom>` est le
  tag de blocs `data/vocaboom/tags/block/<nom>.json` (et, en option, le tag d'objets `data/vocaboom/tags/item/<nom>.json`).
  Pour en ajouter une : créer le tag, puis une entrée `"type": "family", "target": "vocaboom:<nom>"` dans le dictionnaire.
  Un datapack sur le serveur peut aussi modifier ces tags sans recompiler.
- **En jeu** (opérateurs, menu VOCABOOM) : l'onglet **Dico** ajoute, modifie ou masque n'importe quel mot (cible choisie
  dans une liste : bloc, objet, entité, potion ou famille) ; l'onglet **Familles** crée, modifie, désactive ou supprime
  une famille. Tout est stocké sur le serveur (`config/vocaboom/custom-dictionary.json`, `config/vocaboom/families.json`)
  et synchronisé vers tous les joueurs. Une famille du serveur remplace la famille du mod du même nom.

Ordre de priorité (le dernier gagne) : noms du jeu → dictionnaire du mod → dictionnaire du pack de langue → Dico serveur.

Chaque mot reconnu dans une phrase agit : « pomme de terre » déclenche aussi « pomme » et « terre ».

## Tests

```bash
./gradlew test
```

## Licence

MIT, voir `LICENSE`.
