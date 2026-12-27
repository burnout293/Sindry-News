package io.github.burnout293.news

import io.github.burnout293.news.feed.Catalog
import io.github.burnout293.news.link.AppLink
import io.github.burnout293.news.system.Channel
import io.github.burnout293.news.system.Notices
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** What Sindry Core can ask: see link/README.md. Never the name of a source nor of a subject: the report is made to be copied. */
class CoreLink : AppLink() {
    private val app get() = context!!.applicationContext as NewsApp

    override fun busy() = if (app.visible) "Sindry News est ouverte." else app.doing()

    override fun lines(): List<String> {
        val config = app.store.config.value
        val news = runBlocking {
            withTimeoutOrNull(2_000) { app.news.awaitLoaded() }
            app.news.state.value
        }
        val chosen = Catalog.chosen(config)
        val silent = chosen.count { it.id in news.silent }
        val offline = app.offline.state.value
        val notices = Channel.on(config).size
        return listOf(
            "Sources actives : ${chosen.size}" + if (silent > 0) ", dont $silent sans réponse la dernière fois" else "",
            "Fil relu : " + if (news.at > 0) SimpleDateFormat("dd/MM 'à' HH:mm", Locale.FRANCE).format(Date(news.at)) else "jamais",
            "Lecture hors connexion : " + if (config.offline) "articles prêts : ${offline.ready.size}" else "coupée",
            "Notifications actives : $notices" + if (notices > 0 && !Notices.allowed(app)) ", bloquées par Android" else "",
        )
    }

    override fun export() = app.store.export()

    override fun restore(text: String) = app.restore(text)
}
