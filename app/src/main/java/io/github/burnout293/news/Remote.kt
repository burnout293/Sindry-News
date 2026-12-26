package io.github.burnout293.news

import android.os.Bundle
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.data.blocking
import io.github.burnout293.news.data.less
import io.github.burnout293.news.data.more
import io.github.burnout293.news.data.showing
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Tags
import kotlinx.coroutines.withTimeoutOrNull

/** What the launcher can ask besides the articles: see docs/LAUNCHER.md. The caller was already checked. */
class Remote(private val app: NewsApp) {
    /** The settings around the last change made from the launcher. */
    private var last: Pair<Config, Config>? = null

    suspend fun answer(method: String, arg: String?, extras: Bundle?): Bundle {
        app.news.awaitLoaded()
        return when (method) {
            "options" -> options()
            "tags" -> article(arg)?.let { done { putStringArray("tags", Tags.of(it).toTypedArray()) } } ?: refused(NO_ARTICLE)
            "more", "less" -> {
                val tags = extras?.getStringArray("tags").orEmpty().filterNotNull().map(String::trim).filter { Tags.key(it).isNotEmpty() }
                when {
                    article(arg) == null -> refused(NO_ARTICLE)
                    tags.isEmpty() -> refused("Choisis au moins un tag.")
                    else -> change { if (method == "more") it.more(tags) else it.less(tags) }
                }
            }
            "hide_source" -> when {
                app.news.state.value.articles.none { it.source == arg } -> refused("Ce média n’est pas dans tes sources.")
                else -> change { it.blocking(arg!!) }
            }
            "set_theme" -> {
                val theme = Theme.entries.find { it.name == arg }
                when {
                    theme == null -> refused("Ce thème n’existe pas.")
                    extras == null || !extras.containsKey("on") -> refused("Demande incomplète.")
                    else -> {
                        val on = extras.getBoolean("on")
                        app.store.edit { it.showing(theme, on) }
                        done()
                    }
                }
            }
            "undo" -> undo()
            "refresh" -> if (withTimeoutOrNull(20_000) { app.news.refresh(force = true) } == true) done() else refused("Aucune source ne répond. Vérifie ta connexion.")
            else -> refused("Sindry News ne connaît pas cette demande. Mets-le à jour.")
        }
    }

    private fun options(): Bundle {
        val hidden = app.store.config.value.hiddenThemes
        return done {
            putInt("version", 1)
            putStringArray("methods", arrayOf("options", "tags", "more", "less", "hide_source", "set_theme", "undo", "refresh"))
            putStringArray("theme_ids", Theme.entries.map { it.name }.toTypedArray())
            putStringArray("theme_names", Theme.entries.map { it.label }.toTypedArray())
            putBooleanArray("theme_on", Theme.entries.map { it !in hidden }.toBooleanArray())
        }
    }

    private fun article(link: String?): Article? = app.news.state.value.articles.find { it.link == link }

    @Synchronized
    private fun change(how: (Config) -> Config): Bundle {
        // The edit can run again when the settings change meanwhile: the last run is the one that counts.
        app.store.edit { was -> how(was).also { last = was to it } }
        return done()
    }

    @Synchronized
    private fun undo(): Bundle {
        val (was, made) = last ?: return refused("Rien à annuler.")
        last = null
        var undone = false
        app.store.edit { now ->
            undone = now == made
            if (undone) was else now
        }
        return if (undone) done() else refused("Tes réglages ont changé depuis : rien n’est annulé.")
    }

    companion object {
        private const val NO_ARTICLE = "Cet article n’est plus dans le fil."

        fun done(fill: Bundle.() -> Unit = {}) = Bundle().apply {
            putBoolean("ok", true)
            fill()
        }

        fun refused(why: String) = Bundle().apply {
            putBoolean("ok", false)
            putString("message", why)
        }
    }
}
