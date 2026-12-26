# Le lien avec Sindry Launcher

Sindry News choisit **quoi** afficher, Sindry Launcher l'affiche dans sa page d'actualités.
Le contrat est défini par le launcher (`docs/SINDRY-NEWS.md` dans son dépôt) : il ne change
jamais d'un seul côté.

| | |
|---|---|
| Fournisseur de contenu | `io.github.burnout293.news.feed` |
| Adresse lue | `content://io.github.burnout293.news.feed/articles` |
| Permission | `io.github.burnout293.news.READ`, niveau `signature` |
| Colonnes | `title`, `source`, `link`, `time`, `image`, `theme` |

- 60 articles au plus, triés et filtrés comme dans « Tout », horaires calmes compris.
- `image` vaut `null` quand l'article n'en a pas.
- Si les articles ont plus de 15 minutes, ils sont relus avant de répondre, pendant 6 secondes
  au plus (15 la toute première fois).
- Le launcher est prévenu (`notifyChange`) quand le fil ou les réglages changent.
- La version d'essai (`.debug`) a ses propres noms : elle ne parle pas au launcher.

## Options, version 1

Le launcher règle le fil depuis sa page d'actualités, avec `ContentResolver.call()` sur
`content://io.github.burnout293.news.feed`. La réponse est un `Bundle` : `ok` (booléen) et, si
`ok` est faux, `message` (phrase courte à afficher).

| Méthode | `arg` | Extras | Effet ou réponse |
|---|---|---|---|
| `options` | | | `version` (int 1), `methods`, `theme_ids`, `theme_names` (`String[]`), `theme_on` (`boolean[]`, même ordre) |
| `tags` | lien de l'article | | `tags` (`String[]`) : les tags proposés |
| `more`, `less` | lien de l'article | `tags` (`String[]`, au moins un) | met en avant ou masque ces tags |
| `hide_source` | nom de la source | | bloque ce média |
| `set_theme` | identifiant du thème | `on` (booléen) | affiche ou masque le thème |
| `undo` | | | annule le dernier `more`, `less` ou `hide_source`, si aucun réglage n'a changé depuis |
| `refresh` | | | relit toutes les sources, en 20 secondes au plus |

- Android ne vérifie pas `readPermission` pour `call()` : le fournisseur vérifie lui-même
  `io.github.burnout293.news.READ` avant toute chose, et lève `SecurityException` sinon.
- Un lien, un thème ou une méthode inconnus donnent `ok` faux, jamais une exception.
- `call()` peut attendre le réseau : jamais depuis le fil principal du launcher.
- L'annulation ne survit pas à l'arrêt de Sindry News : `undo` répond alors `ok` faux.
- Après un changement, relire `/articles` dès la réponse : Android peut retarder `notifyChange`
  d'une dizaine de secondes quand il ne tient pas le launcher pour au premier plan.
