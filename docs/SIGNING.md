# Signature

Cette appli est la première signée avec la **nouvelle clé des applis LibreHU (2026)** :

| | |
|---|---|
| Certificat | `CN=LibreHU Apps, O=LibreHU`, RSA 4096, SHA384withRSA, valable jusqu'en 2056 |
| SHA-256 du certificat | `D0:E0:9F:48:FD:F3:75:C3:6D:F5:D8:21:85:B2:99:A1:D0:BD:F4:F7:58:E0:B2:CB:21:35:28:37:CF:6D:E6:40` |
| Alias | `librehu-apps` |

La clé privée n'est **pas** dans ce dépôt (`.gitignore` refuse tout `.jks`). La CI la reçoit par ses secrets :

- `LIBREHU_APPS_KEYSTORE_B64` : le keystore PKCS12 en base64 ;
- `LIBREHU_APPS_KEYSTORE_PASSWORD` : son mot de passe (même mot de passe pour la clé).

Sans ces secrets, l'APK est signé avec la clé de debug et **n'est pas publié** (pour ne jamais publier une appli
signée avec une autre clé, qui bloquerait les mises à jour). La CI vérifie l'empreinte du certificat avant de
publier.

Les anciennes applis LibreHU gardent pour l'instant l'ancienne clé publique (`keystore/librehu.jks`). Leur passage à
la nouvelle clé se fera plus tard par **rotation de clé APK Signature Scheme v3** (Android 9 et plus, donc toutes les
unités) : `apksigner rotate` crée la lignée ancienne clé → nouvelle clé, puis l'APK signé avec cette lignée se met à
jour par-dessus l'ancien sans désinstallation.
