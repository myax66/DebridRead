# DebridRead

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)

**DebridRead** est une application Android autonome, sans serveur, conçue pour rechercher, télécharger et lire des livres classiques (**EPUB**, **PDF**, **TXT**) en français et dans d'autres langues.

Inspirée du concept de [DebridBooks](https://github.com/lonode/DebridBooks) et de l'expérience de lecture de [Koodo Reader](https://github.com/koodo-reader/koodo-reader), l'application stocke vos identifiants localement avec chiffrement **Android Keystore** et fonctionne directement depuis votre téléphone.

---

## ✨ Fonctionnalités

### 📚 Bibliothèque locale & gestion des doublons
- Affichage **Grille** ou **Liste**, tri (*Récents*, *Titre*, *Auteur*, *Note*) et filtres (*Tous*, *En cours*, *Téléchargés*, *Terminés*, *Favoris*).
- Carte **Continuer la lecture** avec progression détaillée et reprise rapide.
- Enrichissement des métadonnées et couvertures (Google Books + Open Library) + livres similaires.
- Détection automatique et suppression des **doublons** en un clic (en conservant la copie la plus avancée).
- Actions rapides sur chaque livre via menu **`⋮`** ou **appui long** (*Lire*, *Détails*, *Favori*, *Supprimer*).
- Importation locale via le sélecteur Android (SAF) avec déduplication automatique.
- Sauvegarde / restauration JSON complète (**v3**, compatible v1/v2) : bibliothèque, progressions, marque-pages, surlignages, temps de lecture, paramètres d'apparence/lecteur et (au choix) clés API et indexeurs.

### 🔎 Recherche multi-sources, recommandations & AllDebrid
- **Algorithme de recommandation local** combinant profil de goûts (auteurs, genres, mots-clés, langue), signaux de lecture (notes, favoris, avancement, temps de lecture, fraîcheur, retour négatif sur les notes 1–2★), diversité par auteur et explications en français (*« Pour vous »* dans Bibliothèque et *« Recommandé pour vous »* dans Recherche, avec mode découverte au démarrage à froid).
- **Project Gutenberg (Gutendex)** intégré nativement pour les classiques du domaine public.
- Fournisseurs francophones Torznab préconfigurés : **C411**, **YggReborn (YG)** et **V3X**.
- Prise en charge de vos propres indexeurs **Torznab / Jackett / Prowlarr**.
- Ajout manuel par **lien magnet** ou fichier **`.torrent`**.
- Résolution **AllDebrid v4 / v4.1** côté client (clé API chiffrée via **Android Keystore**), extraction automatique des archives et choix des fichiers lorsqu'un torrent contient plusieurs livres.

### 📖 Lecteur intégré (inspiré de Koodo Reader)
- Formats pris en charge nativement : **EPUB** (WebView isolée sur `https://epub.local/`), **PDF** et **TXT**, plus ouverture dans une autre liseuse externe (*Ouvrir avec*, en excluant DebridRead).
- **Modes de lecture** : **Paginé** (par défaut), **Double page** (tablettes / paysage) et **Défilement**.
- **Navigation fluide** : glissement horizontal (dans tous les modes), zones tactiles gauche/droite (30 % / 70 %), touches volume, sens **droite → gauche (RTL)** et boutons *Chapitre précédent / suivant* en mode défilement.
- **6 thèmes** (*Clair*, *Papier*, *Sépia*, *Sauge*, *Sombre*, *AMOLED*) et **4 polices** (*Serif*, *Livre*, *Sans*, *Mono*).
- **Typographie complète** : taille, graisse, interligne, espacement paragraphes/lettres, marges, alignement (justifié/gauche), retrait de première ligne, césure automatique et réinitialisation en un clic.
- **Luminosité intégrée** (restaurée à la fermeture), en-tête/pied de page discrets et maintien de l'écran allumé.
- **Surlignages & notes** : 4 couleurs (*Jaune*, *Vert*, *Bleu*, *Rose*), 2 styles (*Surligné*, *Souligné*), édition/suppression et **export / partage en Markdown (`.md`)**.
- **Synthèse vocale (TTS)** hors ligne avec barre de contrôle (lecture/pause, vitesse, phrase suivante/précédente), surlignage de la phrase active et passage automatique au chapitre suivant.
- **Dictionnaire intégré** (Wiktionnaire FR avec repli sur Free Dictionary EN, cache mémoire et gestion hors ligne).
- **Navigation unifiée** : *Sommaire* (avec ancres `#fragment`), *Notes* (filtrables par couleur), *Repères*, *Recherche plein texte*, statistiques de lecture et visionneuse d'illustrations zoomable.

---

## 📥 Installation

### Depuis les Releases GitHub
1. Rendez-vous dans l'onglet [**Releases**](https://github.com/myax66/DebridRead/releases).
2. Téléchargez le fichier `app-debug.apk` de la dernière version (`v1.0.0`).
3. Autorisez l'installation depuis des sources inconnues si demandé par Android, puis installez l'APK.

> **Note** : La synthèse vocale (TTS) utilise les voix hors ligne installées sur votre appareil. La recherche dans le dictionnaire, les recommandations et l'enrichissement des couvertures nécessitent une connexion Internet.

---

## 🛠️ Compiler depuis les sources

### Prérequis
- **JDK 21** (compilation configurée pour cible JVM 17)
- **Android SDK** (`compileSdk = 35`, `minSdk = 26`)

### Compilation & APK
```bash
git clone https://github.com/myax66/DebridRead.git
cd DebridRead
./gradlew assembleDebug
```
L'APK est généré dans `app/build/outputs/apk/debug/app-debug.apk`.

### Tests unitaires & analyse Lint
```bash
./gradlew testDebugUnitTest lintDebug --no-daemon
```
Le projet inclut **45 tests unitaires** couvrant le client AllDebrid, les indexeurs Torznab/fournisseurs intégrés, le moteur de recommandation, les parseurs EPUB/archives, les regex compatibles ICU4C, la base Room v2 (migrations, cascade, sauvegarde/restauration, doublons), l'export Markdown, le dictionnaire et le découpage TTS.

---

## 🙏 Crédits & inspirations
- [lonode/DebridBooks](https://github.com/lonode/DebridBooks) — concept d'application Android autonome sans serveur autour d'AllDebrid et Torznab.
- [koodo-reader/koodo-reader](https://github.com/koodo-reader/koodo-reader) — ergonomie du lecteur, thèmes, typographie, surlignages/notes, dictionnaire et TTS.

---

## 📄 Licence
Distribué sous licence [MIT](LICENSE).
