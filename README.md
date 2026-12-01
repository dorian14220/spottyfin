# Spottyfin

Client musical Jellyfin pour Android.

## Compiler l'APK (GitHub)
1. Pousse ce dossier sur le dépôt GitHub (y compris `.github`, `src` et `ci`).
2. Onglet **Actions** : le workflow *Build APK* démarre tout seul (environ 5 minutes).
3. À la fin, l'APK est publié dans **Releases** (colonne de droite de la page du dépôt) : `spottyfin.apk`.

## Mises à jour
Chaque envoi sur GitHub crée une nouvelle version dans *Releases*. L'appli la détecte au lancement
et affiche un bandeau « Mise à jour disponible » : touche *Installer*, puis ouvre l'APK téléchargé.
La clé de signature est fixe (`ci/debug.keystore`), l'installation se fait donc par-dessus l'ancienne version.

## Notes
- Modifier l'appli : éditer `www/index.html`, puis pousser sur GitHub.
- `src/native.js` regroupe les extensions Android (notification de lecture, mises à jour, autorisation des notifications).
