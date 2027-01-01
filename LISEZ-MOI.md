# Déclic

Des raccourcis et des automatisations pour Android, sur le modèle de l'app Raccourcis d'Apple.
Android 12 ou plus récent. Ni compte, ni services Google, ni statistiques.

## Installer

1. Copiez l'APK sur le téléphone et ouvrez-le. Android demande d'autoriser l'app qui l'ouvre (Fichiers, navigateur) à installer des applications.
2. Sur GrapheneOS, laissez l'accès « Réseau » si vous utilisez la météo, le web ou un modèle d'IA. Le reste fonctionne sans.
3. Ouvrez un raccourci : un encadré jaune liste seulement les autorisations dont il a besoin.
4. Si Android grise un réglage (accessibilité, notifications, superposition) : Paramètres > Applications > Déclic > menu ⋮ > « Autoriser les paramètres restreints », puis recommencez.

Une app installée dans un profil GrapheneOS ne voit que les apps de ce profil : installez Déclic dans celui où vous vous en servez.

## Les trois usages de départ

**Mode réunion.** Ouvrez le raccourci et touchez « SIM » pour choisir la SIM pro. Dans « Fin de réunion », choisissez la SIM habituelle. Le silencieux demande l'accès « Ne pas déranger ». Le partage de connexion et le choix de la SIM demandent Shizuku (voir plus bas). Maintenez une tuile appuyée ou ajoutez le widget pour tout lancer depuis l'accueil ; six tuiles sont aussi disponibles dans les Réglages rapides.

**En voiture.** Touchez « Appareil » et choisissez le Bluetooth de la voiture, choisissez l'app à ouvrir, puis activez l'automatisation. Un déclencheur « Android Auto » existe aussi.

**À l'ouverture d'une app.** Choisissez l'app, puis activez l'automatisation. Il faut activer le service d'accessibilité de Déclic.

## Shizuku, pour ce qu'Android réserve au système

Android interdit aux apps ordinaires d'allumer le partage de connexion, de changer la SIM de données, de couper le Wi-Fi, le Bluetooth ou le mode avion. [Shizuku](https://github.com/RikkaApps/Shizuku) (gratuit, sans root) donne à Déclic les mêmes droits qu'un ordinateur branché en mode débogage.

1. Installez Shizuku, puis démarrez-le par « débogage sans fil » en suivant ses instructions.
2. Dans Déclic > Réglages, touchez « Shizuku » et acceptez.
3. Après un redémarrage du téléphone, il faut en général relancer Shizuku.

**À savoir :** laisser le débogage et Shizuku actifs affaiblit la sécurité du téléphone, ce que GrapheneOS cherche justement à éviter. C'est facultatif. Sans Shizuku, le modèle « Partage de connexion sans Shizuku » appuie sur la tuile du système à votre place ; adaptez-y le nom exact de la tuile.

## Particularités de GrapheneOS

- **Redémarrage automatique.** GrapheneOS redémarre un téléphone resté longtemps verrouillé. Shizuku s'arrête alors, et il faut le relancer.
- **Bluetooth coupé après un délai.** Si cette option est activée, la voiture ne sera pas détectée. Désactivez-la ou allongez le délai.
- **Accès « Réseau ».** Il couvre aussi les échanges internes au téléphone : laissez-le à Shizuku, qui en a probablement besoin pour le débogage sans fil.
- **Android Auto** fonctionne avec Google Play isolé, après activation de ses options dédiées dans les paramètres de GrapheneOS.

Source : [guide](https://grapheneos.org/usage) et [fonctions](https://grapheneos.org/features) de GrapheneOS.

## Ce qui a été essayé

Dans un émulateur Android 14 : installation, écrans, automatisations (ouverture d'une app, heure, batterie faible, chargeur débranché, mode avion), silencieux, luminosité, notification, ouverture d'une app en arrière-plan. Le code du partage de connexion y a aussi fonctionné, lancé avec les mêmes droits que Shizuku mais sans Shizuku lui-même.

Pas encore essayé : un vrai téléphone, GrapheneOS, Shizuku, le passage d'une SIM à l'autre, le Bluetooth de la voiture, Android Auto, NFC, les SMS, le widget et les tuiles.

## Limites

- La SIM de données et le partage de connexion passent par des fonctions internes d'Android : une mise à jour du système peut les casser.
- L'écran d'Android Auto ne peut pas afficher Déclic. L'app se contente de réagir à la voiture.
- Sur Android 17, la « Protection avancée » bloque le service d'accessibilité des apps comme celle-ci.
- Pas encore présents : création d'un raccourci par une phrase, import des raccourcis Apple, synchronisation, dictée, traduction, lecture de texte dans une image, santé, vidéo et GIF, SSH.

## Compiler

Ouvrez le dossier dans Android Studio, ou :

    ./gradlew assembleDebug            # APK de test
    ./gradlew testDebugUnitTest        # tests du moteur et des écrans
    ./gradlew assembleRelease          # APK réduit

Compilé et testé avec Gradle 9.7, AGP 9.3.3 et le SDK Android 36. L'APK fourni vient de ce projet.

Pour que vos APK s'installent par-dessus celui-ci, signez-les avec la même clé. Créez `cle.properties` à la racine :

    fichier=/chemin/vers/declic.jks
    motdepasse=…

Ce fichier et la clé sont exclus par `.gitignore`. Ne les publiez jamais, et gardez-en une copie : sans elle, aucune mise à jour ne pourra remplacer l'app installée.

## Organisation du code (`app/src/main/kotlin/app/declic`)

| Dossier | Contenu |
|---|---|
| `core` | Valeurs, calculs, structure d'un raccourci, exécution |
| `actions` | Les actions. En ajouter une = un seul appel à `def(…)` |
| `auto` | Déclencheurs, services d'écoute |
| `sys` | Stockage, autorisations, Shizuku, galerie |
| `ui` | Écrans, widget, tuiles |
