package io.github.burnout293.news.feed

import io.github.burnout293.news.data.Theme

/** Finds the theme of an article of a general medium, from its sections and its address. */
object Themes {
    private val WORDS = listOf(
        Theme.GAMES to "jeux-video jeu-video gaming esport e-sport",
        Theme.SPORT to "sport football foot rugby tennis cyclisme basket nba jo-2028 formule-1 f1 handball ligue-1",
        Theme.HEALTH to "sante health medecine bien-etre maladie",
        Theme.SCIENCE to "science espace planete environnement climat astronomie archeologie",
        Theme.TECH to "tech technologie high-tech internet pixels numerique smartphone intelligence-artificielle",
        Theme.ECONOMY to "economie eco conjoncture entreprise argent emploi immobilier bourse eco-tech consommation",
        Theme.CULTURE to "culture cinema musique livre serie television media theatre exposition art people",
        Theme.WORLD to "monde international europe afrique ameriques amerique asie asie-pacifique moyen-orient proche-orient ukraine etats-unis",
        Theme.FRANCE to "france politique societe fait-divers faits-divers justice education police",
    ).flatMap { (theme, words) -> words.split(' ').map { Tags.key(it) to theme } }.toMap()

    fun guess(categories: List<String>, link: String, usual: Theme): Theme {
        for (category in categories) {
            val key = Tags.key(category)
            (WORDS[key] ?: key.split(' ').firstNotNullOfOrNull(WORDS::get))?.let { return it }
        }
        // The first parts of the address are the sections; the last one is the title.
        val parts = link.substringAfter("://").substringAfter('/', "").substringBefore('?').split('/').dropLast(1)
        for (part in parts.take(3)) WORDS[Tags.key(decode(part))]?.let { return it }
        return usual
    }

    private fun decode(part: String) = try {
        java.net.URLDecoder.decode(part, "UTF-8")
    } catch (_: IllegalArgumentException) {
        part
    }
}
