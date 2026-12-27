package io.github.burnout293.news.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Entry
import io.github.burnout293.news.feed.Scope
import io.github.burnout293.news.feed.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Whole pages, on top of each other. */
sealed interface Screen {
    data object Feed : Screen
    data object Search : Screen
    data object Saved : Screen
    data object Settings : Screen

    /** One page of the settings. */
    data class Part(val rubric: Rubric) : Screen

    /** Looks for a setting. */
    data object Find : Screen
    data object Sources : Screen
    data object MyAi : Screen
    data object Notices : Screen
    data object Digest : Screen

    /** [clean]: the text alone, rather than the page of the medium. */
    data class Read(val article: Article, val clean: Boolean = false) : Screen
}

enum class TagUse { MORE, LESS, FOLLOW }

/** Panels that rise from the bottom of the screen; they stack. */
sealed interface Sheet {
    data class Menu(val article: Article) : Sheet
    data class Tags(val article: Article, val use: TagUse) : Sheet
    data class Also(val entry: Entry) : Sheet
    data class Short(val article: Article) : Sheet
    data class Move(val source: Source) : Sheet
    data object Region : Sheet
    data class Pick(val title: String, val options: List<String>, val chosen: String, val pick: (String) -> Unit) : Sheet
    data class Hour(val title: String, val minutes: Int, val pick: (Int) -> Unit) : Sheet

    /** Keeps its choices here, since choosing an hour opens another sheet over it. */
    @Stable
    class NewCalm : Sheet {
        var theme by mutableStateOf<Theme?>(null)
        val days = emptyList<Int>().toMutableStateList()
        var from by mutableStateOf(9 * 60)
        var to by mutableStateOf(18 * 60)
    }
}

/** Android builds the screen again when it changes the colours of the system, after a new wallpaper for instance: the open page must stay. */
class Place : ViewModel() {
    val shell = Shell(viewModelScope)
}

/** Where one is in the app, and what it says. */
@Stable
class Shell(private val scope: CoroutineScope) {
    val screens = mutableStateListOf<Screen>(Screen.Feed)
    val screen: Screen get() = screens.last()
    val sheets = mutableStateListOf<Sheet>()
    var part by mutableStateOf<Scope>(Scope.All)

    /** The feed of [part]; null until it is ready. */
    var entries by mutableStateOf<List<Entry>?>(null)

    /** Moves on each minute, for "il y a 5 min" and the quiet hours. */
    var now by mutableStateOf(System.currentTimeMillis())

    /** The section of the settings to bring on screen. */
    var spot by mutableStateOf<String?>(null)

    var summarizing by mutableStateOf(false)

    data class Message(val text: String, val undo: (() -> Unit)?)

    var message by mutableStateOf<Message?>(null)
        private set
    private var messageJob: Job? = null

    fun go(next: Screen) {
        sheets.clear()
        hush()
        if (screen == next) return
        // Asked for from outside, a page may already be open further down.
        screens.remove(next)
        screens.add(next)
    }

    /** Opens a page of the settings over their list, at [section]; [inside] is a page that this one opens. */
    fun settings(rubric: Rubric, section: String? = null, inside: Screen? = null) {
        sheets.clear()
        hush()
        val pages = listOfNotNull(Screen.Settings, Screen.Part(rubric), inside)
        screens.removeAll { it == Screen.Settings || it == Screen.Find || it is Screen.Part || it in pages }
        screens.addAll(pages)
        spot = section
    }

    fun show(sheet: Sheet) {
        hush()
        sheets.add(sheet)
    }

    fun closeSheet() {
        sheets.removeLastOrNull()
    }

    val canGoBack: Boolean get() = sheets.isNotEmpty() || screens.size > 1 || part != Scope.All

    fun back() {
        when {
            sheets.isNotEmpty() -> closeSheet()
            screens.size > 1 -> screens.removeAt(screens.lastIndex)
            else -> part = Scope.All
        }
    }

    /** A short message; [undo] puts back what was just changed. */
    fun say(text: String, undo: (() -> Unit)? = null) {
        messageJob?.cancel()
        message = Message(text, undo)
        messageJob = scope.launch {
            delay(if (undo != null) 5_000 else 3_000)
            message = null
        }
    }

    fun hush() {
        messageJob?.cancel()
        message = null
    }
}
