# LibreHU Dashcam

Dashcam pour les autoradios LibreHU (Jancar UJC201 / Autochips AC8257, Android 9) : enregistrement en boucle de la
route, séquences protégées, trace GPS. English: [README.en.md](README.en.md).

## Ce qu'elle fait

- **Caméras USB (UVC)** : lues directement en V4L2 (même code que la vue arrière de LibreHU-service) ; les images
  MJPEG sont copiées telles quelles dans des fichiers **AVI** : aucun décodage, aucun réencodage, le processeur de
  l'autoradio reste libre. Une caméra qui ne donne que du YUYV est convertie en JPEG à 10 images/s.
- **Caméras Android (Camera2)** : caméras intégrées ou AHD / CVBS exposées par le vendor, en **H.264 MP4** avec
  l'encodeur matériel (environ une seconde sans image entre deux séquences).
- **Boucle** : séquences de 1, 3 ou 5 min ; les plus anciennes sont supprimées pour garder l'espace libre choisi
  (1, 2 ou 5 Go). Jamais les séquences protégées.
- **Protéger** : gros bouton, notification, ou l'intent `org.librehu.dashcam.action.PROTECT` (à mettre sur une touche
  au volant avec LibreHU BtnRemap) : la séquence en cours et la précédente partent dans `Protected/`.
- **GPS** : à côté de chaque séquence, `.srt` (date, vitesse, position, une ligne par seconde, lu comme sous-titres
  par la plupart des lecteurs) et `.gpx` (trajet).
- **Lecteur intégré** : AVI MJPEG (Android n'en lit pas) et MP4.
- **Démarrage automatique** au démarrage de l'autoradio, arrêt propre écran éteint / extinction (sauf réglage).
- Écrans pensés pour la voiture : cibles de 76 dp et plus, texte de 24 sp, thème sombre.
- **20 langues** : les 18 d'Open Headunit, plus français et anglais (`app/src/main/res/values-*`).

Les vidéos sont dans `Android/data/org.librehu.dashcam/files/DashCam/` du stockage choisi (interne, carte SD ou
clé USB) : pas de permission de stockage nécessaire.

## Tester

```bash
adb shell am broadcast -a org.librehu.dashcam.action.PROTECT
```

Caméra USB : root nécessaire si `/dev/videoN` n'est pas accessible à l'appli (l'appli fait `chmod` et ajoute une
règle SELinux, comme LibreHU-service).

## État

v1, **pas encore testée sur un autoradio**. Pas d'incrustation de la date dans l'image (sous-titres .srt à la place),
pas d'audio, pas d'aperçu pour les caméras Camera2.

## Construction

APK release avec R8 (code et ressources réduits, sans obfuscation), seulement les 20 langues de l'appli et pas de
bloc de dépendances (comme les autres applis LibreHU). La CI annule le build en cours d'une branche à chaque nouveau
push, garde le cache Gradle (écrit seulement par `main`) et lance tests + APK en un seul appel Gradle.

## Signature

Signée avec la **nouvelle clé des applis LibreHU (2026)**, différente de la clé publique historique : voir
[docs/SIGNING.md](docs/SIGNING.md).

## Licence

GNU AGPL v3 + termes additionnels ([LICENSE](LICENSE), [LICENSE-ADDITIONAL-TERMS.md](LICENSE-ADDITIONAL-TERMS.md)).
Basé sur LibreHU – https://github.com/LibreHU
