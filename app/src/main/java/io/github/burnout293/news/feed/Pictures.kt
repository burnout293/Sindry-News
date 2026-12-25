package io.github.burnout293.news.feed

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** A short name for a file made from an address. */
fun fileName(address: String): String =
    MessageDigest.getInstance("SHA-256").digest(address.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

/** Pictures of the articles: in memory, in the cache folder, and for good for the articles read without a connection. */
class Pictures(context: Context) {
    private val passing = File(context.cacheDir, "pictures").apply { mkdirs() }
    private val keptFolder = File(context.filesDir, "offline/pictures").apply { mkdirs() }
    private val memory = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val gate = Semaphore(4)

    /** [edge] is the size wanted, in pixels: the same picture can be a thumbnail and a headline. */
    fun cached(url: String, edge: Int): ImageBitmap? = memory.get("$edge $url")

    suspend fun load(url: String, edge: Int): ImageBitmap? = cached(url, edge) ?: withContext(Dispatchers.IO) {
        gate.withPermit {
            val name = fileName(url)
            var file = File(keptFolder, name)
            if (!file.exists()) {
                file = File(passing, name)
                if (!file.exists() && !download(url, file)) return@withPermit null
                file.setLastModified(System.currentTimeMillis())
            }
            decode(file, edge)?.also { memory.put("$edge $url", it) }
        }
    }

    /** Downloads a picture for reading without a connection. */
    fun keep(url: String) {
        val target = File(keptFolder, fileName(url))
        if (target.exists()) return
        val seen = File(passing, target.name)
        try {
            if (seen.exists()) seen.copyTo(target, overwrite = true) else download(url, target)
        } catch (_: IOException) {
            target.delete() // A picture missing offline is no reason to lose the article.
        }
    }

    /** Forgets the kept pictures that no article uses any more. */
    fun forgetAllBut(urls: Set<String>) {
        val names = urls.map(::fileName).toSet()
        keptFolder.listFiles().orEmpty().filter { it.name !in names }.forEach { it.delete() }
    }

    private fun download(url: String, target: File): Boolean {
        prune()
        var part: File? = null
        return try {
            val answer = Http.get(url, accept = "image/webp, image/*", limit = MAX_BYTES)
            // Its own temporary file: two articles may ask for the same picture at once.
            part = File.createTempFile("picture", ".part", passing)
            part.writeBytes(answer.bytes)
            part.renameTo(target)
        } catch (_: IOException) {
            false
        } finally {
            part?.delete() // Nothing left to delete once renamed.
        }
    }

    private fun prune() {
        val files = passing.listFiles().orEmpty()
        if (files.size > 300) files.sortedBy { it.lastModified() }.take(120).forEach { it.delete() }
    }

    private fun decode(file: File, edge: Int): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= edge) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }

    private companion object {
        const val MAX_BYTES = 8 * 1024 * 1024
    }
}
