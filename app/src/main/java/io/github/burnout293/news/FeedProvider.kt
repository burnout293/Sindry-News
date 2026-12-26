package io.github.burnout293.news

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.util.Log
import io.github.burnout293.news.feed.Scope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Gives the feed to Sindry Launcher, already sorted and filtered. Only an app signed with the
 * same key can read it: see the permission in the manifest. See docs/LAUNCHER.md. The contract is docs/SINDRY-NEWS.md
 * of the launcher; it does not change alone.
 */
class FeedProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        if (uri.lastPathSegment != "articles") return null
        val app = context?.applicationContext as? NewsApp ?: return null
        val entries = runBlocking {
            app.news.awaitLoaded()
            // The launcher is waiting, off its main thread: give it fresh articles, but not at any price.
            if (!app.news.isFresh()) withTimeoutOrNull(if (app.news.state.value.articles.isEmpty()) 15_000 else 6_000) { app.news.refresh() }
            app.feed(Scope.All)
        }
        val rows = MatrixCursor(COLUMNS)
        entries.take(MOST).forEach { (article) ->
            rows.addRow(arrayOf<Any?>(article.title, article.source, article.link, article.time, article.image, article.theme.label))
        }
        rows.setNotificationUri(context?.contentResolver, uri)
        return rows
    }

    /** The options of the launcher. Android does not check the permission of the manifest here: this does, first. */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val here = context ?: return null
        here.enforceCallingPermission("${here.packageName}.READ", null)
        val app = here.applicationContext as? NewsApp ?: return null
        return try {
            runBlocking { app.remote.answer(method, arg, extras) }
        } catch (e: RuntimeException) {
            Log.w("FeedProvider", "Request refused: $method", e) // Extras this app cannot read, for one.
            Remote.refused("Sindry News n’a pas compris la demande.")
        }
    }

    override fun getType(uri: Uri) = "vnd.android.cursor.dir/vnd.sindry.article"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        val COLUMNS = arrayOf("title", "source", "link", "time", "image", "theme")
        private const val MOST = 60
        val uri: Uri = Uri.parse("content://${BuildConfig.APPLICATION_ID}.feed/articles")
    }
}
