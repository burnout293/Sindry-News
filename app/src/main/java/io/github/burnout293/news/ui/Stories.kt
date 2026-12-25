package io.github.burnout293.news.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.burnout293.news.R
import io.github.burnout293.news.data.ReadStyle
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Entry

fun ago(time: Long, now: Long): String {
    val minutes = (now - time).coerceAtLeast(0) / 60_000
    return when {
        minutes < 1 -> "à l’instant"
        minutes < 60 -> "il y a $minutes min"
        minutes < 24 * 60 -> "il y a ${minutes / 60} h"
        else -> "il y a ${minutes / (24 * 60)} j"
    }
}

/** Articles in a list; the first can be given more room. */
fun LazyListScope.stories(entries: List<Entry>, runner: Runner, headline: Boolean) = itemsIndexed(entries, key = { _, entry -> entry.article.link }) { i, entry ->
    Story(entry, runner, big = headline && i == 0 && entry.article.image != null, line = i > 0 || !headline)
}

@Composable
private fun Story(entry: Entry, runner: Runner, big: Boolean, line: Boolean) {
    val app = LocalApp.current
    val shell = LocalShell.current
    val article = entry.article
    val online by app.online.collectAsState()
    val offline by app.offline.state.collectAsState()
    val read by app.store.read.collectAsState()
    val missing = !online && !offline.has(article)
    val seen = LocalConfig.current.reads == ReadStyle.DIM && article.link in read
    val open = Modifier.combinedClickable(
        onClickLabel = "Lire", role = Role.Button, onLongClickLabel = "Options", onLongClick = { shell.show(Sheet.Menu(article)) }, onClick = { runner.open(article) },
    )
    val info = "${article.theme.label}, ${article.source}, ${ago(article.time, shell.now)}" + if (missing) ", non téléchargé" else if (seen) ", lu" else ""
    Column(Modifier.graphicsLayer { alpha = if (missing || seen) .6f else 1f }) {
        if (line) HorizontalDivider(color = LocalLook.current.rule)
        if (big) Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp)) {
            Column(open) {
                Picture(article.image!!, 1200, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                Text(article.title, Modifier.padding(top = 11.dp), style = Type.strong.copy(fontSize = 21.sp, lineHeight = 27.sp))
            }
            Details(info, article, Modifier.offset(x = 11.dp))
            More(entry)
        } else Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                Text(article.title, open.fillMaxWidth(), style = Type.strong)
                Details(info, article, if (article.image == null) Modifier.offset(x = 11.dp) else Modifier)
                More(entry)
            }
            article.image?.let { Picture(it, 400, Modifier.padding(bottom = 10.dp).size(96.dp, 78.dp).clip(RoundedCornerShape(10.dp)).then(open)) }
        }
    }
}

@Composable
private fun Details(info: String, article: Article, modifier: Modifier = Modifier) = Row(verticalAlignment = Alignment.CenterVertically) {
    val shell = LocalShell.current
    val dim = LocalLook.current.dim
    Text(info, Modifier.weight(1f), style = Type.small, color = dim)
    Box(modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { shell.show(Sheet.Menu(article)) }, Alignment.Center) {
        Glyph(R.drawable.g_ellipsis_vertical, "Options de l’article", size = 20.dp, tint = dim)
    }
}

@Composable
private fun More(entry: Entry) {
    val shell = LocalShell.current
    val n = entry.also.size
    if (n > 0) Box(Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { shell.show(Sheet.Also(entry)) }, Alignment.CenterStart) {
        Text(if (n > 1) "$n autres médias" else "1 autre média", style = LINK)
    }
}

val LINK = Type.small.copy(fontWeight = FontWeight(600), textDecoration = TextDecoration.Underline)

@Composable
fun Picture(url: String, edge: Int, modifier: Modifier, whole: Boolean = false) {
    val pictures = LocalApp.current.pictures
    val picture by produceState(pictures.cached(url, edge), url) { if (value == null) value = pictures.load(url, edge) }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(LocalLook.current.card)) {
        picture?.let { Image(it, null, if (whole) Modifier.fillMaxWidth() else Modifier.fillMaxSize(), contentScale = if (whole) ContentScale.FillWidth else ContentScale.Crop) }
    }
}
