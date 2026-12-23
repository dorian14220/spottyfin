#!/bin/bash
# Exécuté par GitHub après "cap add android" : installe le code natif (Android Auto, pochettes).
set -e
D=android/app/src/main/java/com/spottyfin/app
M=android/app/src/main/AndroidManifest.xml
mkdir -p "$D" android/app/src/main/res/xml
cp native/*.java "$D/"
cp native/automotive_app_desc.xml android/app/src/main/res/xml/
sed -i 's#</application>#    <meta-data android:name="com.google.android.gms.car.application" android:resource="@xml/automotive_app_desc" />\n    <service android:name=".AutoService" android:exported="true" android:foregroundServiceType="mediaPlayback">\n      <intent-filter>\n        <action android:name="android.media.browse.MediaBrowserService" />\n      </intent-filter>\n    </service>\n    <provider android:name=".ArtProvider" android:authorities="com.spottyfin.app.art" android:exported="true" />\n  </application>#' "$M"
sed -i 's#<application#<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />\n    <uses-permission android:name="android.permission.WAKE_LOCK" />\n    <application#' "$M"
sed -i '/^dependencies {/a\    implementation "androidx.media:media:1.7.0"' android/app/build.gradle
grep -n "AutoService\|ArtProvider\|androidx.media" "$M" android/app/build.gradle

# --- Signature fixe et numéro de version croissant (sinon Android refuse la mise à jour : « package en conflit ») ---
G=android/app/build.gradle
V="${GITHUB_RUN_NUMBER:-1}"
sed -i -E "s/versionCode [0-9]+/versionCode $V/; s/versionName \"[^\"]*\"/versionName \"1.$V\"/" "$G"
cat >> "$G" <<'GRADLE'

android {
    signingConfigs {
        spottyfin {
            storeFile file("../../ci/debug.keystore")
            storePassword "android"
            keyAlias "androiddebugkey"
            keyPassword "android"
            storeType "pkcs12"
        }
    }
    buildTypes {
        debug {
            signingConfig signingConfigs.spottyfin
        }
    }
}
GRADLE
echo "--- version et signature configurées :"
grep -nE "versionCode|versionName|storeFile|signingConfig" "$G"
echo "--- empreinte de la clé de signature (doit être identique à chaque compilation) :"
keytool -list -v -keystore ci/debug.keystore -storepass android 2>/dev/null | grep -E "SHA-?256" | head -1
