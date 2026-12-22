# LibreHU Dashcam

Dashcam pour les autoradios LibreHU (Jancar UJC201 / Autochips AC8257, Android 9) : enregistrement en boucle de la
route, séquences protégées, trace GPS. English: [README.en.md](README.en.md).

## Captures

Écrans en 1280 × 720 (l'écran de l'autoradio), interface en français, sans caméra branchée : pris par la CI de captures
de [LibreHU-OTA-app](https://github.com/LibreHU/LibreHU-OTA-app) (émulateur Android 11). Toutes les pages :
[galerie du site](https://librehu.github.io/screenshots/dashcam.html).

| | |
|---|---|
| ![Direct](docs/screenshots/live.png) | ![Vidéos](docs/screenshots/videos.png) |
| Direct : aperçu, Enregistrer, durée de la boucle et espace libre | Vidéos : toutes ou protégées |
| ![Racing](docs/screenshots/racing.png) | ![Réglages](docs/screenshots/settings.png) |
| Racing : vitesse, accéléromètre, valeurs moteur (OBD-II / CAN) | Réglages |
| ![Texte dans l'image](docs/screenshots/settings-overlay.png) | ![Enregistrement et stockage](docs/screenshots/settings-recording.png) |
| Texte dans l'image | Enregistrement et stockage |

## Ce qu'elle fait

- **Plusieurs caméras en même temps**, autant que l'autoradio en supporte : l'utilisateur les ajoute dans
  Menu › Caméras (caméras USB UVC et caméras vues par Android : intégrées, AHD / CVBS du vendor). Chaque caméra a
  son nom, sa taille (480p / 720p / 1080p), ses images/s, son mode, son son. Une caméra débranchée ou prise par la vue
  de recul est reprise toute seule.
- **Deux modes par caméra USB** :
  - **Copie MJPEG** : les images de la caméra sont copiées telles quelles dans des **AVI** (son en PCM) : presque aucun
    CPU, gros fichiers, texte seulement en sous-titres `.srt` ;
  - **H.264 + texte** : image passée par le GPU (retournement, miroir, **texte incrusté**, aperçu en direct) puis
    l'encodeur matériel, fichiers **MPEG-TS** (son AAC) 3 à 5 fois plus petits. Les caméras Android sont toujours en
    H.264.
- **MPEG-TS** plutôt que MP4 : un fichier coupé par une perte d'alimentation (accident) se lit jusqu'à sa dernière
  image ; il est écrit et synchronisé sur le disque toutes les 2 s.
- **Texte dans l'image** : date et heure, **vitesse** (GPS, ou voiture : OBD-II ou CAN par LibreHU-service), **position
  GPS** (coordonnées, ou adresse avec internet), nom de la caméra, **texte libre**, valeurs moteur, accéléromètre G ;
  pour chacun : affiché ou non, **emplacement** (6 coins / bords), **couleur**, taille.
- **Son** : micro de la caméra USB s'il y en a un (ou celui choisi), sinon micro de l'autoradio.
- **Boucle** : séquences de 1, 3, 5 ou 10 min, communes à toutes les caméras (`<date>_<caméra>.ts|avi`) ; les plus
  anciennes sont supprimées pour garder l'espace libre choisi ; **estimation** des heures de boucle selon la place
  libre et le débit des caméras (mesuré après la première séquence).
- **Protéger** : gros bouton, notification, ou l'intent `org.librehu.dashcam.action.PROTECT` (touche au volant avec
  LibreHU BtnRemap) : la séquence en cours et la précédente **de toutes les caméras** partent dans `Protected/`.
- **Démarrage** : au **contact** (LibreHU-service), au démarrage de l'autoradio ; à la coupure du contact : arrêt tout
  de suite, après 1, 5 ou 15 min, ou jamais. Continue écran éteint.
- **Jamais arrêtée** : service au premier plan, alarme de garde toutes les 3 min, avec root liste blanche d'économie
  de batterie et droits en arrière-plan ; sur la ROM stock, l'appli signale s'il manque la liste blanche QuickBoot
  (zip « QuickBoot whitelist » des Tweaks de LibreHU Apps, version 2).
- **Messages courts** (toasts) : enregistrement démarré / arrêté, caméra perdue / revenue (désactivables) ; les alertes
  (stockage presque plein, autorisation Caméra manquante) s'affichent toujours.
- **Gestes sûrs** : **Arrêter** demande un 2e appui dans les 4 s (Protéger est le premier bouton, Arrêter vient après) ;
  supprimer une vidéo aussi (« Appuie encore pour supprimer »), et une vidéo protégée doit d'abord être libérée. En
  enregistrement, un changement de caméra, de stockage ou de micro relance les caméras une seule fois, 1,5 s après le
  dernier choix (la page le dit).
- **Autorisations** : demandées depuis l'écran Direct, avec leur raison (caméra pour filmer, position pour la vitesse et
  la trace GPS, micro pour le son) ; refusées pour de bon, le bouton ouvre la page de l'appli dans les réglages
  d'Android.
- **Racing** : grande vitesse (GPS / OBD-II / CAN), jusqu'à 6 valeurs moteur au choix par OBD-II et / ou CAN
  (régime, températures, papillon, charge, pression d'admission, turbo, avance, débit d'air, batterie, consommation,
  carburant, rapport, volant…), **accéléromètre G** (capteur de l'autoradio, capteur externe vu par Android, ou calculé
  avec la vitesse et le cap GPS), trace et pics, calibration.
- **Lecteur intégré** : TS / MP4 avec Media3 (avance rapide), AVI MJPEG avec son ; fichier abîmé : message clair.
- **Même look que LibreHU-service** (bêta, 21/12/2026) : Material 3 Expressive, police Google Sans Flex (SIL OFL 1.1,
  [third_party/GoogleSansFlex-OFL.txt](third_party/GoogleSansFlex-OFL.txt)), couleurs du fond d'écran sur Android 12+,
  sombre la nuit (phares) et couleur d'accent de LibreHU Launcher. Menu à gauche avec la **recherche** et les
  catégories, page à droite ; Direct et Racing en plein écran avec un bouton « Menu » ; sur un téléphone, une seule
  colonne. Cibles de 76 dp et plus, texte de 24 sp (rien sous 20 sp), focus visible et de départ pour les touches du
  volant ; **20 langues**. Toutes les teintes viennent de la couleur choisie dans le launcher (couleur personnalisée
  comprise, contraste des textes d'au moins 4,5:1) ; ses styles (usine, LHU-Link, rétro) ne changent que le launcher.

Les vidéos sont dans `Android/data/org.librehu.dashcam/files/DashCam/` du stockage choisi (interne, carte SD ou
clé USB) : pas de permission de stockage nécessaire.

## Limites connues (à vérifier sur l'autoradio)

- Nombre de caméras simultanées : limité par la bande passante USB 2.0 (plusieurs caméras MJPEG 1080p sur un même
  hub peuvent refuser de démarrer : message « USB saturé », baisser la taille ou les images/s) et par le nombre
  d'encodeurs H.264 du SoC (message « plus d'encodeur H.264 libre » : passer la caméra en copie MJPEG).
- Mode H.264 d'une caméra USB : chaque image MJPEG est décodée par le processeur (environ 15 à 30 ms en 1080p sur
  Cortex-A53) : préférer 720p ou 15–20 images/s pour plusieurs caméras.
- Le contact et la vitesse voiture demandent **LibreHU-service** à jour (envoi aux applis signées avec la clé 2026).
- Android 14 et plus (LOS 21) limite le démarrage caméra / micro depuis l'arrière-plan : non testé.

## Tester

```bash
adb shell am broadcast -a org.librehu.dashcam.action.PROTECT
```

Caméra USB : root nécessaire si `/dev/videoN` n'est pas accessible à l'appli (l'appli fait `chmod` et ajoute une
règle SELinux, comme LibreHU-service).

## Construction

APK release avec R8 (code et ressources réduits, sans obfuscation), seulement les 20 langues de l'appli et pas de
bloc de dépendances (comme les autres applis LibreHU). La CI annule le build en cours d'une branche à chaque nouveau
push, garde le cache Gradle (écrit seulement par `main`) et lance tests + APK en un seul appel Gradle. Tests JVM : écriture
MPEG-TS (paquets, CRC, compteurs, PTS), AVI avec son, maths de l'accéléromètre, estimation de stockage.

## Signature

Signée avec la **nouvelle clé des applis LibreHU (2026)**, différente de la clé publique historique : voir
[docs/SIGNING.md](docs/SIGNING.md).

## Licence

GNU AGPL v3 + termes additionnels ([LICENSE](LICENSE), [LICENSE-ADDITIONAL-TERMS.md](LICENSE-ADDITIONAL-TERMS.md)).
Basé sur LibreHU – https://github.com/LibreHU
