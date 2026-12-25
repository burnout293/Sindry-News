package io.github.burnout293.news.feed

import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.Theme

/** [theme]: what this feed is about, when it is about one thing. */
data class Feed(val url: String, val theme: Theme? = null)

data class Source(
    val id: String,
    val name: String,
    /** The site itself, where the feed is looked for again when its address no longer answers. */
    val site: String,
    /** Null for a general medium, whose articles each keep their own theme. */
    val category: Theme?,
    val feeds: List<Feed>,
    val on: Boolean = true,
    /** Theme of the articles of a general medium when nothing tells it. */
    val usual: Theme = Theme.FRANCE,
)

/** The media offered from the start. */
object Catalog {
    private fun of(id: String, name: String, site: String, category: Theme?, vararg feeds: Feed, on: Boolean = true, usual: Theme = Theme.FRANCE) =
        Source(id, name, site, category, feeds.toList(), on, usual)

    private const val F24 = "https://www.france24.com/fr"
    private const val INFO = "https://www.francetvinfo.fr"
    private const val MONDE = "https://www.lemonde.fr"

    val sources = listOf(
        // The narrow feeds come first: an article found in several keeps the most precise theme.
        of(
            "france24", "France 24", F24, null,
            Feed("$F24/france/rss", Theme.FRANCE), Feed("$F24/sports/rss", Theme.SPORT), Feed("$F24/culture/rss", Theme.CULTURE),
            Feed("$F24/eco-tech/rss", Theme.ECONOMY), Feed("$F24/rss"), usual = Theme.WORLD,
        ),
        of(
            "franceinfo", "Franceinfo", INFO, null,
            Feed("$INFO/monde.rss", Theme.WORLD), Feed("$INFO/sports.rss", Theme.SPORT), Feed("$INFO/culture.rss", Theme.CULTURE),
            Feed("$INFO/economie.rss", Theme.ECONOMY), Feed("$INFO/sante.rss", Theme.HEALTH), Feed("$INFO/titres.rss"),
        ),
        of(
            "lemonde", "Le Monde", MONDE, null,
            Feed("$MONDE/international/rss_full.xml", Theme.WORLD), Feed("$MONDE/economie/rss_full.xml", Theme.ECONOMY),
            Feed("$MONDE/culture/rss_full.xml", Theme.CULTURE), Feed("$MONDE/sciences/rss_full.xml", Theme.SCIENCE),
            Feed("$MONDE/sante/rss_full.xml", Theme.HEALTH), Feed("$MONDE/rss/une.xml"),
        ),
        of("lefigaro", "Le Figaro", "https://www.lefigaro.fr", null, Feed("https://www.lefigaro.fr/rss/figaro_actualites.xml")),
        of("ouestfrance", "Ouest-France", "https://www.ouest-france.fr", null, Feed("https://www.ouest-france.fr/rss/une"), on = false),
        of("frandroid", "Frandroid", "https://www.frandroid.com", Theme.TECH, Feed("https://www.frandroid.com/feed")),
        of("numerama", "Numerama", "https://www.numerama.com", Theme.TECH, Feed("https://www.numerama.com/feed/"), on = false),
        of("gamekult", "Gamekult", "https://www.gamekult.com", Theme.GAMES, Feed("https://www.gamekult.com/feed.xml")),
        of("lequipe", "L’Équipe", "https://www.lequipe.fr", Theme.SPORT, Feed("https://dwh.lequipe.fr/api/edito/rss?path=/")),
        of("rmcsport", "RMC Sport", "https://rmcsport.bfmtv.com", Theme.SPORT, Feed("https://rmcsport.bfmtv.com/rss/fil-sport/")),
        of("futura", "Futura", "https://www.futura-sciences.com", Theme.SCIENCE, Feed("https://www.futura-sciences.com/rss/actualites.xml")),
        of("sciencesavenir", "Sciences et Avenir", "https://www.sciencesetavenir.fr", Theme.SCIENCE, Feed("https://www.sciencesetavenir.fr/rss.xml")),
    )

    val regions = listOf(
        "Auvergne-Rhône-Alpes", "Bourgogne-Franche-Comté", "Bretagne", "Centre-Val de Loire", "Corse", "Grand Est", "Guadeloupe", "Guyane",
        "Hauts-de-France", "Île-de-France", "La Réunion", "Martinique", "Mayotte", "Normandie", "Nouvelle-Aquitaine", "Occitanie",
        "Pays de la Loire", "Provence-Alpes-Côte d’Azur",
    )

    const val LOCAL = "local"

    private fun local(region: String): Source {
        val part = Tags.plain(region).replace(Regex("[^a-z]+"), "-")
        return Source(LOCAL, "Franceinfo $region", "$INFO/france/$part", Theme.LOCAL, listOf(Feed("$INFO/france/$part.rss", Theme.LOCAL)))
    }

    /** Every source the user can switch, their own first. */
    fun all(config: Config): List<Source> = config.own.map { Source(it.id, it.name, it.feed, null, listOf(Feed(it.feed))) } + sources

    fun category(source: Source, config: Config): Theme? = if (source.id in config.moved) config.moved[source.id] else source.category

    fun isOn(source: Source, config: Config): Boolean = config.switches[source.id] ?: source.on

    /** The sources to read now. */
    fun chosen(config: Config): List<Source> = all(config).filter { isOn(it, config) } + listOfNotNull(config.region?.let(::local))
}
