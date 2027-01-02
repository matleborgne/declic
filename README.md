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

**Mode réunion.** Ouvrez le raccourci et touchez « SIM » pour choisir la SIM pro. Dans « Fin de réunion », choisissez la SIM habituelle. Le silencieux demande l'accès « Ne pas déranger » et s'active tout seul. Pour la SIM et le partage de connexion, Déclic ouvre l'écran voulu et vous faites le geste (voir plus bas). Maintenez une tuile appuyée ou ajoutez le widget pour tout lancer depuis l'accueil ; six tuiles sont aussi disponibles dans les Réglages rapides.

**En voiture.** Touchez « Appareil » et choisissez le Bluetooth de la voiture, choisissez l'app à ouvrir, puis activez l'automatisation. Un déclencheur « Android Auto » existe aussi.

**À l'ouverture d'une app.** Choisissez l'app, puis activez l'automatisation. Déclic demande l'« accès à l'utilisation des apps » : il apprend quelle app s'ouvre, mais ne voit rien de son contenu. La réaction prend une à deux secondes.

## Ce qu'Android réserve au système

Android interdit aux apps ordinaires d'allumer le partage de connexion, de changer la SIM de données, de couper le Wi-Fi ou le mode avion. Déclic ne contourne pas cette règle : ni Shizuku, ni débogage, ni root. Deux façons de faire, au choix.

**Un geste (par défaut).** Le raccourci ouvre directement le bon écran des Paramètres. Vous touchez l'interrupteur, Déclic voit que l'état a changé, referme l'écran et passe à l'action suivante. Comptez un geste par réglage, et deux pour la SIM (ouvrir la liste, choisir). Aucun accès sensible n'est nécessaire.

**Sans geste (facultatif).** Si vous activez le service d'accessibilité de Déclic, il touche l'interrupteur à votre place quand Android le permet. Dans ce cas précis, il n'agit que sur l'écran des Paramètres qu'il vient d'ouvrir. C'est toutefois un accès puissant, qui permet de lire et de toucher tout l'écran : GrapheneOS [déconseille](https://grapheneos.org/usage#accessibility) de l'accorder à une app tierce quand on peut s'en passer.

| Action | Sans accès sensible | Avec le service d'accessibilité |
|---|---|---|
| Silencieux, volume, luminosité, rotation, lampe, apps, musique, SMS, web, fichiers… | automatique | automatique |
| Ouverture d'une app, voiture, lieu, heure, Wi-Fi, batterie (déclencheurs) | automatique | automatique |
| Partage de connexion, données mobiles, localisation, économiseur de batterie | un geste | automatique |
| Wi-Fi, mode avion, choix de la SIM de données (Android 15 et plus) | un geste | un geste |
| Bluetooth, NFC | un geste | automatique en principe, pas encore essayé |
| Apparence sombre, éclairage nocturne, écran toujours actif, réglages d'accessibilité, arrêt forcé d'une app | un geste | automatique en principe, pas encore essayé |
| Verrouiller l'écran, capture, lire ou toucher l'écran, redémarrer, éteindre | impossible | automatique |

Android cache volontairement l'interrupteur du Wi-Fi aux services qui ne sont pas de vrais outils d'accessibilité. Déclic pourrait se déclarer comme tel pour passer outre. Il ne le fait pas : ce serait faux, et cela affaiblirait cette protection.

Si le téléphone est verrouillé, une notification attend votre déverrouillage avant d'ouvrir l'écran.

**Perdu par rapport à la version avec Shizuku :** les commandes shell ont les droits ordinaires de Déclic, et « Réglage Android avancé » se limite aux réglages qu'Android ouvre aux apps.

**Si vous aviez installé Shizuku pour Déclic,** vous pouvez le désinstaller, puis désactiver le débogage sans fil et les options pour développeurs.

## Particularités de GrapheneOS

- **Redémarrage automatique.** GrapheneOS redémarre un téléphone resté longtemps verrouillé. Les automatisations reprennent au premier déverrouillage.
- **Bluetooth coupé après un délai.** Si cette option est activée, la voiture ne sera pas détectée. Désactivez-la ou allongez le délai.
- **Android Auto** fonctionne avec Google Play isolé, après activation de ses options dédiées dans les paramètres de GrapheneOS.

Source : [guide](https://grapheneos.org/usage) et [fonctions](https://grapheneos.org/features) de GrapheneOS.

## Ce qui a été essayé

Dans un émulateur Android 17, avec cette version :

| Essai | Sans accès sensible | Avec le service d'accessibilité |
|---|---|---|
| Mode réunion : silencieux, données mobiles coupées, partage de connexion activé | réussi, deux gestes | réussi, aucun geste |
| Partage de connexion | réussi | réussi |
| Données mobiles | réussi | réussi |
| Localisation, économiseur de batterie (activer) | non essayé seul | réussi |
| Mode avion (activer) | réussi avec un geste | reste à un geste |
| Wi-Fi | l'écran s'ouvre | reste à un geste |
| Automatisation à l'ouverture d'une app, avec l'« accès à l'utilisation des apps » | réussi, puis retour à l'app | non essayé |

Une version précédente avait aussi été essayée dans un émulateur Android 14 : heure, batterie faible, chargeur débranché, luminosité, notification, ouverture d'une app en arrière-plan.

Pas encore essayé : un vrai téléphone, GrapheneOS, deux SIM et le passage de l'une à l'autre, le Bluetooth de la voiture, Android Auto, NFC, les SMS, le widget, les tuiles, et les actions qui exigent le service d'accessibilité (verrouiller, capture, redémarrer).

## Limites

- Les gestes automatiques cherchent l'interrupteur à l'écran : si une mise à jour déplace un réglage, l'écran reste ouvert et vous faites le geste.
- L'écran d'Android Auto ne peut pas afficher Déclic. L'app se contente de réagir à la voiture.
- Sur Android 17, la « Protection avancée » bloque le service d'accessibilité des apps comme celle-ci. Le mode « un geste » n'en dépend pas.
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
| `sys` | Stockage, autorisations, écrans du système (`Panels`), galerie |
| `ui` | Écrans, widget, tuiles |
