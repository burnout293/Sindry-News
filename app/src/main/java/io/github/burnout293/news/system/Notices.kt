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
import io.github.burnout293.news.feed.Article

object Notices {
    const val VOICE = "voice"
    private const val MORNING = "morning"
    private const val MORNING_ID = 1

    fun allowed(context: Context) =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(MORNING, "Résumé du matin", NotificationManager.IMPORTANCE_DEFAULT))
        manager.createNotificationChannel(NotificationChannel(VOICE, "Écoute d’un article", NotificationManager.IMPORTANCE_LOW))
    }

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

    private fun show(context: Context, title: String, whole: String, short: String, page: String?) {
        if (!allowed(context)) return
        channels(context)
        val notice = NotificationCompat.Builder(context, MORNING).setSmallIcon(R.drawable.ic_notice).setContentTitle(title).setContentText(short)
            .setStyle(NotificationCompat.BigTextStyle().bigText(whole)).setContentIntent(open(context, page)).setAutoCancel(true)
            // What someone reads is their own business: hidden on a locked screen when Android is set so.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        try {
            NotificationManagerCompat.from(context).notify(MORNING_ID, notice)
        } catch (_: SecurityException) {
            // Refused between the check and now.
        }
    }
}
