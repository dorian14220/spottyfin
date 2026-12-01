# Spottyfin

Client musical Jellyfin pour Android.

## Compiler l'APK

### Option A : GitHub (rien à installer)
1. Crée un dépôt GitHub et pousse ce dossier.
2. Onglet **Actions** → workflow **Build APK** → télécharge l'artefact `spottyfin-apk`.
3. Dézippe, copie `app-debug.apk` sur le téléphone et installe-le (autoriser les sources inconnues).

### Option B : en local (Node 18+, JDK 17, Android Studio)
    npm install
    npx cap add android
    npx capacitor-assets generate --android --iconBackgroundColor '#101010'
    npx cap sync android
    cd android && ./gradlew assembleDebug

L'APK est dans `android/app/build/outputs/apk/debug/app-debug.apk`.

## Notes
- HTTP en clair autorisé (serveur Jellyfin local) et requêtes natives : pas de souci CORS.
- Modifier l'appli : éditer `www/index.html`, puis recompiler.
