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
