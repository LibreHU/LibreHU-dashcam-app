# Architecture de LibreHU Dashcam (v2)

## Enregistrement

`DashcamService` (service au premier plan, types caméra / localisation / micro) crée un enregistreur par caméra
activée et leur donne un **segment commun** (`yyyyMMdd_HHmmss`) : chaque caméra écrit `<segment>_<caméra>.<ts|avi>`
dans `Loop/` ; à la fin d'un segment (1 à 10 min) tous passent au suivant à leur prochaine image clé.

| Classe | Rôle |
|---|---|
| `record/CameraRecorder` | boucle commune : session, nouvel essai toutes les 1 à 10 s si la caméra disparaît (débranchée, prise par la vue de recul), état (`CamStatus`, `CamProblem`) |
| `record/CopyRecorder` | caméra USB en **copie MJPEG** : V4L2 (`dashcam_uvc.c`), JPEG copiés dans `AviWriter` (+ PCM), aperçu décodé ~8 images/s seulement s'il est affiché |
| `record/EncodeRecorder` | **H.264** : source Camera2 (SurfaceTexture) ou USB (JPEG décodé par `BitmapFactory` dans des Bitmaps réutilisés, YUYV converti en natif) → thread GL (`gl/EglCore`, `gl/FrameRenderer` : retournement / miroir, texte, aperçu) → surface d'entrée de l'encodeur matériel → thread de vidange → `TsFile` |
| `record/TsMuxer` | écriture MPEG-TS : PAT / PMT avant chaque image clé, PES vidéo avec PCR, AUD et SPS / PPS, PES audio ADTS, CRC-32/MPEG-2 |
| `record/TsFile` | un fichier TS : horodatage relatif à sa première image (pas de bouclage du PTS 33 bits), écriture tamponnée, `fsync` toutes les 2 s |
| `record/AudioHub` | un seul micro pour toutes les caméras (USB d'abord, ou celui choisi, sinon intégré), PCM 48 kHz mono, AAC-LC 96 kbit/s par l'encodeur matériel, seulement si une caméra le demande |
| `record/AviWriter`, `MjpegAviReader` | AVI 1.0 MJPEG + flux PCM `01wb`, lisible même sans index (coupure) |

Horloges : vidéo et son sur `System.nanoTime` (l'horodatage Camera2, parfois sur `CLOCK_BOOTTIME`, est recalé une fois
par session).

## Texte, voiture, mouvement

- `overlay/Overlay.kt` : `OverlayData` assemble les valeurs (GPS, LibreHU-service, accéléromètre) une fois par seconde
  pour les sous-titres `.srt` et à 2–4 Hz pour l'image ; `OverlayRenderer` dessine dans un Bitmap transparent de la
  taille de la vidéo (contour sombre pour la lisibilité), envoyé au GPU.
- `car/CarLink` : broadcasts de LibreHU-service `CAR_DATA` (CAN + OBD combinés, rôles `vehicle.speed`,
  `engine.rpm`…), `OBD` (PID ELM327), `ACC`, `VEHICLE_STATE`, `REVERSE`, acceptés seulement d'un détenteur de
  `org.librehu.permission.VEHICLE`. Le service les envoie nommément aux applis signées avec la clé 2026
  (`NewKeyApps.kt` de LibreHU-service).
- `motion/LocationHub` : un seul abonnement GPS (1 Hz), adresse par `Geocoder` au plus toutes les 30 s / 150 m.
- `motion/GForce` + `GMath` : accéléromètre (gravité mesurée à la calibration = « haut », axe X de l'écran = latéral,
  axe Z = longitudinal, écran face au conducteur ; `GMath.toScreen` passe des axes du capteur, fixes dans l'orientation
  d'origine de l'appareil, à ceux de l'écran selon `Display.rotation`), ou calcul : Δv/Δt et v·ω (cap GPS au-dessus de 3 m/s).

## Démarrage et maintien

- `AccReceiver` (manifeste, permission VEHICLE) : contact mis → `ACTION_ACC_ON`. `BootReceiver` : démarrage et mise à
  jour de l'appli.
- `KeepAlive` : alarme de garde (3 min, `setAndAllowWhileIdle`) qui relance si `Settings.wanted` ; root : `deviceidle
  whitelist`, `appops RUN_IN_BACKGROUND / RUN_ANY_IN_BACKGROUND / WAKE_LOCK`, `set-standby-bucket active` ; détection
  de `/vendor/etc/qb_list.xml` (ROM stock).
- `Notify` : toasts limités à un par texte toutes les 8 s.

## Stockage

`storage/SegmentStore` : `Loop/`, `Protected/` ; protection = renommage de tous les fichiers du segment (un fichier en
cours d'écriture continue dans son nouveau dossier) ; rotation par segments entiers. `StorageEstimate` : (libre +
boucle − espace gardé) / débit de toutes les caméras (débit mesuré sur la dernière séquence de plus de 20 s, sinon
estimé).

## Interface

Compose, `ui/Theme.kt` suit `content://org.librehu.launcher.theme/theme` (palette complète, style), `ui/Components.kt`
(cibles 76 dp, texte 24 sp, anneau de focus pour les touches). Pages : Direct (grille de N caméras, aperçu par
SurfaceView), Vidéos, Racing, Réglages (Caméras, Ajouter, Caméra, Texte, Enregistrement, Son, Démarrage, Racing).
Traductions : 20 langues, générées et vérifiées (arguments de format, pluriels) par le script de la session.
