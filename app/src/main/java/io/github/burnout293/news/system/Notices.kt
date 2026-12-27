package io.github.burnout293.news.system

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.R
import io.github.burnout293.news.ai.Summary
import io.github.burnout293.news.data.Alert
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.OfflineState
import io.github.burnout293.news.feed.Told

/** The kinds of notifications, as Android lists them: each has its own sound there. */
enum class Channel(val id: String, val label: String, val quiet: Boolean = false) {
    MORNING("morning", "Résumé du matin"), BIG("big", Alert.BIG.label), SUBJECT("subject", Alert.SUBJECT.label), MEDIA("media", Alert.MEDIA.label),
    DOWNLOAD("download", "Téléchargement", quiet = true), VOICE("voice", "Écoute d’un article", quiet = true);

    companion object {
        /** The kinds the user switched on. */
        fun on(config: Config): List<Channel> = listOfNotNull(
            MORNING.takeIf { config.brief }, *Alert.entries.filter { it in config.alerts }.map(::of).toTypedArray(), DOWNLOAD.takeIf { config.downloadNotice },
        )

        fun of(alert: Alert) = when (alert) { Alert.BIG -> BIG; Alert.SUBJECT -> SUBJECT; Alert.MEDIA -> MEDIA }
    }
}

object Notices {
    private const val MORNING_ID = 1
    private const val DOWNLOAD_ID = 3
    private const val ARTICLE_ID = 4
    private const val ARTICLES_ID = 5
    private const val ARTICLES = "articles"

    fun allowed(context: Context) =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** False when the user blocked this kind in Android. */
    fun allowed(context: Context, channel: Channel): Boolean {
        channels(context)
        return context.getSystemService(NotificationManager::class.java).getNotificationChannel(channel.id)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun channels(context: Context) = context.getSystemService(NotificationManager::class.java).createNotificationChannels(
        Channel.entries.map { NotificationChannel(it.id, it.label, if (it.quiet) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT) },
    )

    fun open(context: Context, page: String? = null): PendingIntent = PendingIntent.getActivity(
        context, page.hashCode(), Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).putExtra(MainActivity.PAGE, page).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun titles(context: Context, articles: List<Article>) {
        if (articles.isEmpty()) return
        show(context, if (articles.size == 5) "Tes 5 titres du matin" else "Tes titres du matin", articles.joinToString("\n") { "•  " + it.title }, articles[0].title, null)
    }

    fun summary(context: Context, summary: Summary) =
        show(context, "Ton résumé du matin", summary.intro + "\n\nÉcrit par ${summary.by}", summary.intro, MainActivity.SUMMARY)

    fun article(context: Context, told: Told) {
        val article = told.article
        val title = when (told.alert) {
            Alert.BIG -> told.why
            Alert.SUBJECT -> "${told.why}, ${article.source}"
            Alert.MEDIA -> article.source
        }
        val notice = notice(context, Channel.of(told.alert), title, article.title, MainActivity.ARTICLE + article.link)
            .setStyle(NotificationCompat.BigTextStyle().bigText(article.title)).setWhen(article.time).setShowWhen(true)
            .setGroup(ARTICLES).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
        send(context, ARTICLE_ID, notice, article.link)
        // Without a line of our own over them, Android makes one that takes all the articles away when touched.
        val over = notice(context, Channel.of(told.alert), "Tes articles signalés", "Déplie pour les voir un par un.", null).setAutoCancel(false)
            .setGroup(ARTICLES).setGroupSummary(true).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
        send(context, ARTICLES_ID, over)
    }

    fun downloading(context: Context, done: Int, total: Int) = send(
        context, DOWNLOAD_ID,
        // Goes away by itself should Android stop the app in the middle.
        notice(context, Channel.DOWNLOAD, "Téléchargement des actus", "$done sur $total", MainActivity.OFFLINE).setProgress(total, done, false).setOnlyAlertOnce(true).setTimeoutAfter(600_000),
    )

    fun downloaded(context: Context, now: OfflineState) {
        val n = now.ready.size
        val title = if (n == 0) "Aucun article téléchargé" else if (n == 1) "1 article prêt" else "$n articles prêts"
        val text = now.problem ?: if (n == 0) "Vérifie ta connexion et tes sources." else "Tu peux lire sans réseau."
        send(context, DOWNLOAD_ID, notice(context, Channel.DOWNLOAD, title, text, if (now.problem == null && n > 0) null else MainActivity.OFFLINE))
    }

    fun forgetDownload(context: Context) = NotificationManagerCompat.from(context).cancel(DOWNLOAD_ID)

    private fun show(context: Context, title: String, whole: String, short: String, page: String?) =
        send(context, MORNING_ID, notice(context, Channel.MORNING, title, short, page).setStyle(NotificationCompat.BigTextStyle().bigText(whole)))

    private fun notice(context: Context, channel: Channel, title: String, text: String, page: String?) =
        NotificationCompat.Builder(context, channel.id).setSmallIcon(R.drawable.ic_notice).setContentTitle(title).setContentText(text)
            .setContentIntent(open(context, page)).setAutoCancel(true)
            // What someone reads is their own business: hidden on a locked screen when Android is set so.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)

    private fun send(context: Context, id: Int, notice: NotificationCompat.Builder, tag: String? = null) {
        if (!allowed(context)) return
        channels(context)
        try {
            NotificationManagerCompat.from(context).notify(tag, id, notice.build())
        } catch (_: SecurityException) {
            // Refused between the check and now.
        }
    }
}
