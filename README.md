# Sindry News

Un lecteur d'actualités Android qui n'affiche que ce que tu veux lire, et qui remplit la page
d'actualités de Sindry Launcher. Usage personnel, sans compte ni publicité.

## Ce qu'il fait

| | |
|---|---|
| **Fil** | puces de thèmes en haut, la même information regroupée, trois ordres au choix |
| **Sources** | un catalogue par catégorie, plus n'importe quel site : colle son adresse, l'appli cherche son flux |
| **Tri par tags** | *Plus* ou *Moins d'articles comme celui-ci*, suivre un sujet, bloquer un mot ou un média |
| **Lecture** | dans l'appli, résumé d'abord ou navigateur ; mode lecture épuré ; écoute à voix haute |
| **Hors connexion** | les articles se téléchargent en arrière-plan, texte et images |
| **Notifications** | résumé du matin (5 titres ou ton IA), infos importantes, sujets suivis, médias choisis, téléchargement ; chacune se coupe, avec heures calmes et limite par jour |
| **Horaires calmes** | un thème disparaît aux heures choisies |
| **Dans le launcher** | plus ou moins d'articles comme celui-ci, masquer une source, choisir les thèmes, actualiser |
| **Tuile rapide** | *Télécharger les actus*, dans le volet d'Android, pour lire sans réseau |
| **Mises à jour** | depuis les versions publiées ici : automatique, prévenir ou ne rien faire ; données mobiles au choix |
| **Réglages** | dix pages courtes, avec aperçus, et une recherche qui trouve chaque réglage |
| **Avec Sindry Core** | s'il est installé, il peut s'occuper des mises à jour, de la sauvegarde et de l'apparence de tes applis |
| **Et aussi** | articles enregistrés, recherche, sauvegarde dans un fichier, trois styles |

## Ton IA (facultatif)

*Réglages > Mon IA* : Claude, ChatGPT, Mistral ou un service compatible, avec **ta propre clé**.
Le fournisseur peut te facturer chaque résumé : l'appli n'en demande un que quand tu le demandes,
ou chaque matin si tu choisis *Résumé de l'IA*. La clé reste chiffrée sur le téléphone.

Sans clé, *Envoyer mes actus à une appli* partage tes titres avec l'appli d'IA de ton choix.

## Bon à savoir

- Un article réservé aux abonnés s'arrête là où le média l'arrête.
- Pour chercher une nouvelle version, l'appli interroge GitHub une fois par jour, sans rien envoyer sur
  toi ni sur ton téléphone. Une version est refusée si son adresse, sa taille, son empreinte, son nom, son
  numéro ou sa signature ne conviennent pas.
- Le regroupement compare les titres : il peut en manquer.
- Certains téléphones retardent les notifications des applis peu utilisées. Si le résumé du matin
  arrive tard, autorise l'activité en arrière-plan de Sindry News dans les réglages d'Android.
- Les notifications d'articles arrivent avec un peu de retard : l'appli regarde environ une fois par heure,
  et Android peut espacer encore. *Infos importantes* veut dire que 3 de tes médias parlent du même événement.

## Autorisations

| Autorisation | Pour quoi | Demandée |
|---|---|---|
| Internet | lire les médias choisis et, si tu en ajoutes une, ton IA | |
| Notifications | celles que tu choisis | quand tu en actives une |
| Installer des applis | installer les nouvelles versions de Sindry News, et rien d'autre | quand tu choisis *Automatique* ou touches *Installer* |
| Démarrage, service au premier plan | garder le résumé après un redémarrage, écouter écran éteint | |

## Construire

JDK 17 ou plus récent et SDK Android.

```bash
./gradlew assembleDebug        # essai
./gradlew assembleRelease      # version signée, avec keystore.properties
./gradlew testDebugUnitTest lintDebug
./gradlew testDebugUnitTest -Pshots=/un/dossier   # garde une image de chaque écran
```

La clé de signature est **la même** que celle de Sindry Launcher : sans elle, le launcher ne peut
pas lire le fil. Elle n'est jamais dans les sources.

### Publier avec GitHub

Une seule fois : enregistre le secret `SIGNATURE_ZIP` (le fichier de la clé, en base64) dans
*Settings > Secrets and variables > Actions*. Un secret est chiffré et n'est montré à personne ; la clé,
elle, ne va jamais dans les fichiers du dépôt ni dans une version publiée.

Ensuite, à chaque version : onglet *Actions*, *Publier*, *Run workflow*. GitHub teste, signe, contrôle
et publie la version écrite dans `app/build.gradle.kts`, avec le texte de `nouveautes/<version>.md` s'il
existe. Il garde les 3 derniers correctifs, la dernière version de la mineure précédente et celle de la
majeure précédente. Une version déjà publiée n'est jamais remplacée.

## Le code

| Dossier | Rôle |
|---|---|
| `feed/` | catalogue, lecture des flux, tags, tri et regroupement, texte des articles, hors connexion |
| `data/` | toute la configuration, dans un seul fichier JSON |
| `ai/` | résumé par l'IA de l'utilisateur, clé chiffrée |
| `system/` | travail en arrière-plan, notifications, écoute, couleur du fond d'écran |
| `tiles/` | la tuile rapide ; ne jamais renommer sa classe, elle disparaîtrait du volet |
| `update/` | nouvelles versions depuis GitHub, sans lien avec le reste ([reprise dans une autre appli](app/src/main/java/io/github/burnout293/news/update/README.md)) |
| `ui/` | pages, panneaux, style commun avec le launcher |
| `CoreLink.kt`, `link/` | le lien avec Sindry Core, facultatif ([contrat](https://github.com/burnout293/Sindry-Core/blob/main/docs/CONTRAT.md)) |
| `FeedProvider.kt` | le lien avec le launcher ([contrat](docs/LAUNCHER.md)) |

Composants : AndroidX et Kotlin (Apache 2.0), [jsoup](licences/jsoup-MIT.txt) (MIT), icônes
[Lucide](licences/Lucide-ISC.txt) (ISC), police [Archivo](licences/Archivo-OFL.txt) (OFL 1.1).
