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

## Organisation

- `src/main/kotlin` : code commun (serveur + client).
- `src/client/kotlin` : code client uniquement (écrans, micro, reconnaissance Vosk).
- `src/main/resources` : assets, data et `fabric.mod.json` (la version vient de `gradle.properties`).
- Versions (Minecraft, Fabric, Kotlin, Simple Voice Chat, Vosk) : `gradle.properties`.

## Licence

MIT, voir `LICENSE`.
