# Zsound Android

Client musical Android natif en **Kotlin + Jetpack Compose (Material 3)**, architecture MVVM + Coroutines/Flow.

## Fonctionnalités
- **Thèmes AMOLED (`#000000`) & Zsound Bleu (`#060B19`)** avec barre de navigation et mini-lecteur flottants translucides (verre fumé `#0D0E11` avec flou du contenu par `RenderEffect` sur Android 12L+, surface sombre plus opaque en dessous).
- **Audio Media3 / ExoPlayer** : lecture en arrière-plan (`MediaSessionService`), contrôles notification et écran verrouillé, crossfade fluide, normalisation du volume, vitesse de lecture et paroles synchronisées.
- **ZS Audio Engine** : cache disque LRU (`SimpleCache`, 1 / 2 / 5 Go), préchargement des 1 à 2 titres suivants à 25 % de lecture, reprise silencieuse après une coupure réseau, sortie PCM 32-bit float.
- **ZS Quality Enhancement** (Réglages) : limiteur à -1 dBFS, EQ de clarté subtil et normalisation LUFS. Les flux FLAC / Hi-Res sont lus sans traitement.
- **Ergonomie soignée** : mini-lecteur ouvrant uniquement le lecteur plein écran, sélecteur multi-artistes façon Spotify dans le lecteur plein écran, auto-focus + clavier sur re-clic de l'onglet Recherche, cartes éditoriales avec badge `Z`.
- **Recommandations locales persistantes** (`RecommendationEngine` dans `library.json` + `DataStore`) : pondération récence (`+3` like, `+2` écoute complète, `-2` skip `< 30 s`) et Mix intelligents 60/40 sans répétition.

## Build & Releases
Le workflow [android.yml](.github/workflows/android.yml) exécute `testDebugUnitTest` puis compile `Zsound-android.apk`. Il le publie sur GitHub Releases à chaque tag `v*` ou lancement manuel sur `main`.
