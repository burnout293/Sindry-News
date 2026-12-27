package io.github.burnout293.news.data

import io.github.burnout293.news.link.Hub
import java.time.LocalDateTime
import kotlinx.serialization.Serializable

@Serializable
enum class Theme(val label: String) {
    FRANCE("France"), WORLD("Monde"), TECH("Tech"), GAMES("Jeux vidéo"), SPORT("Sport"),
    ECONOMY("Économie"), CULTURE("Culture"), SCIENCE("Sciences"), HEALTH("Santé"), LOCAL("Local"),
}

@Serializable
enum class Order(val label: String) { RECENT("Plus récents"), TASTE("Mes préférences"), SOURCE("Par média") }

@Serializable
enum class ReadStyle(val label: String) { DIM("Estomper"), HIDE("Masquer"), KEEP("Laisser tels quels") }

@Serializable
enum class Opening(val label: String) { INSIDE("Dans Sindry News"), SUMMARY("Résumé d’abord"), BROWSER("Navigateur") }

@Serializable
enum class LookStyle(val label: String) { GLASS("Verre flouté"), INK("Encre"), WALLPAPER("Couleurs du fond") }

/** The look Sindry Core gives to all its apps. [color]: in the place of the colour of the wallpaper. */
data class SharedLook(val style: LookStyle, val color: Int?) {
    companion object {
        /** Null when there is none, or when it is one this version does not know. */
        fun of(common: Hub.Common?) = common?.let { it to LookStyle.entries.find { style -> style.name == it.style } }?.let { (from, style) -> style?.let { SharedLook(it, from.color) } }
    }
}

@Serializable
enum class BriefKind(val label: String) { TITLES("5 titres"), AI("Résumé de l’IA") }

/** What an article can be notified for, the most important first. */
@Serializable
enum class Alert(val label: String) { BIG("Infos importantes"), SUBJECT("Sujets suivis"), MEDIA("Médias choisis") }

@Serializable
enum class TextSize(val label: String, val sp: Int) { SMALL("Petit", 15), MEDIUM("Moyen", 17), LARGE("Grand", 21) }

/** A site added by the user. */
@Serializable
data class OwnSource(val id: String, val name: String, val feed: String)

/** Hours when a theme stays out of the main feed. [days]: 1 is Monday. Times are minutes since midnight. */
@Serializable
data class Calm(val theme: Theme, val days: Set<Int>, val from: Int, val to: Int) {
    /** Past midnight, the hours still belong to the day they started. */
    fun covers(at: LocalDateTime): Boolean {
        val day = at.dayOfWeek.value
        val minute = at.hour * 60 + at.minute
        if (from <= to) return day in days && minute in from until to
        val before = if (day == 1) 7 else day - 1
        return (day in days && minute >= from) || (before in days && minute < to)
    }

    val label: String
        get() {
            val when_ = when (days.sorted()) {
                (1..7).toList() -> "tous les jours"
                (1..5).toList() -> "lun. à ven."
                listOf(6, 7) -> "sam. et dim."
                else -> days.sorted().joinToString(", ") { DAYS[it - 1].take(3) + "." }
            }
            return "${theme.label}, $when_, ${clock(from)} à ${clock(to)}"
        }
}

val DAYS = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")

fun clock(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)

@Serializable
enum class AiKind(val label: String, val address: String) {
    CLAUDE("Claude", "https://api.anthropic.com/v1"),
    CHATGPT("ChatGPT", "https://api.openai.com/v1"),
    MISTRAL("Mistral", "https://api.mistral.ai/v1"),
    OTHER("Autre", ""),
}

/** The user's own AI. Its key is kept apart, encrypted: see ai/Vault.kt. */
@Serializable
data class AiChoice(val kind: AiKind, val model: String, val address: String = "") {
    val label: String get() = if (kind == AiKind.OTHER) "Mon IA" else kind.label
}

@Serializable
data class Config(
    val hiddenThemes: Set<Theme> = emptySet(),
    /** Sources switched by the user, whatever the catalogue says by default. */
    val switches: Map<String, Boolean> = emptyMap(),
    /** Sources moved to another category; null means "Généralistes". */
    val moved: Map<String, Theme?> = emptyMap(),
    val own: List<OwnSource> = emptyList(),
    val region: String? = null,
    val order: Order = Order.RECENT,
    val group: Boolean = true,
    val reads: ReadStyle = ReadStyle.DIM,
    val followed: List<String> = emptyList(),
    val opening: Opening = Opening.INSIDE,
    val offline: Boolean = true,
    val offlineOnMobile: Boolean = false,
    val offlineCount: Int = 50,
    val boosted: List<String> = emptyList(),
    val muted: List<String> = emptyList(),
    val words: List<String> = emptyList(),
    val calm: List<Calm> = emptyList(),
    val brief: Boolean = false,
    val briefAt: Int = 7 * 60 + 30,
    val briefKind: BriefKind = BriefKind.TITLES,
    /** Articles worth a notification. */
    val alerts: Set<Alert> = emptySet(),
    /** Sources whose every article is told, with [Alert.MEDIA]. */
    val alertSources: Set<String> = emptySet(),
    /** Most article notifications in a day; 0 for no limit. */
    val alertMost: Int = 5,
    /** No article notification between these hours. */
    val quiet: Boolean = false,
    val quietFrom: Int = 22 * 60,
    val quietTo: Int = 7 * 60,
    /** Follows a download the user asked for. */
    val downloadNotice: Boolean = false,
    val ai: AiChoice? = null,
    /** Names of blocked media. */
    val blocked: List<String> = emptyList(),
    val style: LookStyle = LookStyle.GLASS,
    val textSize: TextSize = TextSize.MEDIUM,
    /** Tells a backup of this app from any other file. */
    val app: String = "",
) {
    val themes: List<Theme> get() = Theme.entries.filter { it !in hiddenThemes }

    /** What goes in a backup: an AI is useless without its key, which never leaves the phone. */
    fun portable() = copy(ai = null, app = APP)

    /** False for hours or numbers no page of the settings can give: some of them would stop the app at each start. */
    fun sound(): Boolean {
        val day = 0 until 24 * 60
        return listOf(briefAt, quietFrom, quietTo).all { it in day } && calm.all { it.from in day && it.to in day && it.days.all { d -> d in 1..7 } } && offlineCount in 1..1000 && alertMost >= 0
    }

    companion object {
        const val APP = "sindry-news"
    }
}
