# Third-party notices

Vocaboom embeds the following third-party components:

- Vosk Java API 0.3.45, Alpha Cephei Inc., Apache License 2.0: https://github.com/alphacep/vosk-api
- Fabric Language Kotlin (Kotlin standard library), FabricMC, Apache License 2.0: https://github.com/FabricMC/fabric-language-kotlin

Speech models are not embedded in the mod JAR. Optional language packs are downloaded on demand and carry
their own Vosk model license and notices:

- `vosk-model-small-fr-0.22`, Apache License 2.0
- `vosk-model-small-en-us-0.15`, Apache License 2.0
- Official model source: https://alphacephei.com/vosk/models

Java Native Access and Gson are supplied by the Minecraft runtime. Fabric API and Simple Voice Chat are
required external mods and are not copied into the Vocaboom JAR.
