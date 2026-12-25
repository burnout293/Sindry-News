package io.github.burnout293.news.feed

import java.text.Normalizer

/** What an article is about: the categories of its medium, then the words of its title that matter. */
object Tags {
    private val ACCENTS = Regex("\\p{Mn}+")
    private val OTHER = Regex("[^a-z0-9]+")
    private val WORD = Regex("[\\p{L}\\p{N}]+(?:[-.][\\p{L}\\p{N}]+)*")
    private const val MOST = 8

    /** Words that name no subject. */
    private val EMPTY = """
        a ai alors apres as au aucun aucune aussi autour autre autres aux avait avant avec avoir ayant beaucoup bien bon bonne c ca car ce ceci cela celle celles
        celui ces cet cette ceux chaque chez ci combien comme comment contre d dans de debut deja depuis derniere dernier dernieres derniers des desormais deux dire
        dit doit doivent donc dont du durant elle elles en encore entre es est et etaient etait ete etre eu eux faire fait faut fin font grand grande grandes grands
        gros hier hors ici il ils j jamais jeudi jour jours jusqu l la laquelle le lequel les leur leurs lors lorsque lui lundi ma mais mal mardi me meme memes
        mercredi mes mieux moins mois mon n ne ni non nos notre nous nouveau nouveaux nouvel nouvelle nouvelles on ont ou oui par parce parmi pas pendant petit petite
        peu peut peuvent plus plusieurs pour pourquoi pourrait pourraient premier premiere premieres premiers pres presque prochain prochaine puis qu quand quatre que quel quelle
        quelles quels qui quoi rien s sa samedi sans se sept ses seul seule si six soir son sont sous sur t ta tandis tant te tel telle tes toi ton toujours tous tout toute toutes tres
        trois trop tu un une va vendredi vers veut via vient voici voila voir vont vos votre vous y dimanche annee annees fois selon alerte direct video videos photo photos
        info infos exclusif article articles actu actus actualite actualites news interview reportage podcast heure heures minute minutes semaine semaines matin
        annonce annoncent veulent reste restent passe passent mise mis met mettent prend prennent arrive arrivent cinq huit neuf dix mille million millions milliard milliards
        the of and in to for on with is at by from new
    """.trim().split(Regex("\\s+")).toHashSet()

    /** Categories that repeat the site's own sections. */
    private val SECTIONS = setOf("a la une", "une", "toutes les actualites", "breves", "divers", "general", "accueil", "non classe", "uncategorized", "france 24", "flash")

    /** Lower case, without accents nor signs. */
    fun plain(text: String): String =
        Normalizer.normalize(text.lowercase().replace("œ", "oe").replace("æ", "ae"), Normalizer.Form.NFD).replace(ACCENTS, "").replace(OTHER, " ").trim()

    /** The words of [text], without their plural: "Trains" and "train" are one subject. */
    fun words(text: String): List<String> = plain(text).split(' ').filter { it.isNotEmpty() }.map(::singular)

    private fun singular(word: String) = if (word.length > 3 && (word.endsWith('s') || word.endsWith('x'))) word.dropLast(1) else word

    fun key(tag: String): String = words(tag).joinToString(" ")

    /** Words that tell what a title is about. */
    fun strong(title: String): Set<String> = plain(title).split(' ').filter { it.length > 2 && it !in EMPTY && !it.all(Char::isDigit) }.map(::singular).toSet()

    fun of(article: Article): List<String> {
        val found = LinkedHashMap<String, String>()
        fun add(tag: String) {
            val key = key(tag)
            if (key.isNotEmpty() && found.size < MOST && found.keys.none { " $it ".contains(" $key ") }) found[key] = tag
        }
        val theme = key(article.theme.label)
        article.categories.map { it.trim() }.filter { it.length in 2..32 && plain(it) !in SECTIONS && key(it) != theme && key(it) != key(article.source) }
            .take(5).forEach { add(it.replaceFirstChar(Char::uppercase)) }
        names(article.title).forEach(::add)
        WORD.findAll(article.title).map { it.value }.filter { it.length > 5 && plain(it) !in EMPTY && plain(it).any { c -> c.isLetter() } }
            .sortedByDescending { it.length }.take(4).forEach { add(it.replaceFirstChar(Char::uppercase)) }
        return found.values.toList()
    }

    /** Names in a title: words with a capital, joined when they follow each other. */
    private fun names(title: String): List<String> {
        val names = ArrayList<String>()
        var from = -1
        var to = -1
        fun close() {
            if (from >= 0) names += title.substring(from, to)
            from = -1
        }
        var last = -1
        WORD.findAll(title).forEachIndexed { i, match ->
            val word = match.value
            val capital = word[0].isUpperCase() && word.length > 1
            // The first word always has a capital, so it only counts when it is no common word.
            val name = capital && plain(word) !in EMPTY && (i > 0 || word.drop(1).any(Char::isUpperCase) || word.any(Char::isDigit))
            if (from >= 0 && (!capital || title.substring(last, match.range.first).isNotBlank() || title.substring(last, match.range.first).length != 1)) close()
            if (name || (capital && from >= 0)) {
                if (from < 0) from = match.range.first
                to = match.range.last + 1
            }
            last = match.range.last + 1
        }
        close()
        return names.filter { it.length > 1 }
    }

    /** Everything a tag is looked for in. */
    fun haystack(article: Article): String =
        " " + (listOf(article.title) + article.categories + article.theme.label).joinToString(" | ") { key(it) } + " "

    fun matches(haystack: String, key: String): Boolean = key.isNotEmpty() && haystack.contains(" $key ")
}
