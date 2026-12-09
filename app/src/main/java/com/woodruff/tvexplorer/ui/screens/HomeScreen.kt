package com.woodruff.tvexplorer.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.woodruff.tvexplorer.calendar.TodayCalendar
import com.woodruff.tvexplorer.cloud.DrivePlace
import com.woodruff.tvexplorer.cloud.DriveViewModel
import com.woodruff.tvexplorer.cloud.FamilySync
import com.woodruff.tvexplorer.cloud.GoogleAuth
import com.woodruff.tvexplorer.cloud.matchKeyOf
import com.woodruff.tvexplorer.nest.CameraStills
import com.woodruff.tvexplorer.nest.CameraStreams
import com.woodruff.tvexplorer.nest.Nest
import com.woodruff.tvexplorer.nest.NestStep
import com.woodruff.tvexplorer.notes.Notes
import com.woodruff.tvexplorer.notify.AppVisibility
import com.woodruff.tvexplorer.notify.Board
import com.woodruff.tvexplorer.notify.NoticeSource
import com.woodruff.tvexplorer.notify.Notices
import com.woodruff.tvexplorer.photos.Memories
import com.woodruff.tvexplorer.player.MediaRef
import com.woodruff.tvexplorer.player.PlayerActivity
import com.woodruff.tvexplorer.player.RecentItem
import com.woodruff.tvexplorer.player.RecentStore
import com.woodruff.tvexplorer.player.Watched
import com.woodruff.tvexplorer.screensaver.Appearance
import com.woodruff.tvexplorer.tvs.TvLinks
import com.woodruff.tvexplorer.tvs.TvStatus
import com.woodruff.tvexplorer.ui.MainViewModel
import com.woodruff.tvexplorer.ui.Screen
import com.woodruff.tvexplorer.ui.components.ActionMenu
import com.woodruff.tvexplorer.ui.components.BadgeKind
import com.woodruff.tvexplorer.ui.components.FilterPill
import com.woodruff.tvexplorer.ui.components.FocusButton
import com.woodruff.tvexplorer.ui.components.MenuAction
import com.woodruff.tvexplorer.ui.components.RowText
import com.woodruff.tvexplorer.ui.components.StatusBadge
import com.woodruff.tvexplorer.ui.components.TvIcon
import com.woodruff.tvexplorer.ui.components.rememberOfflineShown
import com.woodruff.tvexplorer.ui.motion.tryFocus
import com.woodruff.tvexplorer.ui.components.UsageBar
import com.woodruff.tvexplorer.ui.components.icon
import com.woodruff.tvexplorer.ui.icons.Sym
import com.woodruff.tvexplorer.ui.motion.FocusPlatter
import com.woodruff.tvexplorer.ui.motion.Pivot
import com.woodruff.tvexplorer.ui.motion.PivotScroll
import com.woodruff.tvexplorer.ui.motion.TintIcon
import com.woodruff.tvexplorer.ui.motion.TvCard
import com.woodruff.tvexplorer.ui.motion.TvMotion
import com.woodruff.tvexplorer.ui.motion.focusPlatterHost
import com.woodruff.tvexplorer.ui.motion.posterRowState
import com.woodruff.tvexplorer.ui.motion.rememberFocusPlatter
import com.woodruff.tvexplorer.ui.theme.Palette
import com.woodruff.tvexplorer.ui.theme.Shapes
import com.woodruff.tvexplorer.ui.theme.glassPanel
import com.woodruff.tvexplorer.util.Format
import com.woodruff.tvexplorer.weather.Weather
import java.io.File
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Sample TVs, cameras and calendar for the UI gallery, which has no network or cameras. Never set in the app. */
internal object DashboardSamples {
    var tvs: List<TvStatus>? = null
    var cameras: List<String>? = null
    /** The sample cameras can't be reached (their last pictures are in [CameraStills], by name). */
    var camerasOffline = false
    var calendar: com.woodruff.tvexplorer.calendar.CalendarState? = null
    /** The Command Center's cameras, in place of [Nest]'s. */
    var nest: com.woodruff.tvexplorer.nest.NestState? = null
    /** Recently added, in place of the libraries' (the gallery has no Drive). */
    var added: List<Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>>? = null
    /** The shows with new episodes, in place of the libraries'. */
    var newShows: Map<String, com.woodruff.tvexplorer.cloud.NewShow>? = null
}

/**
 * Home: a one-screen dashboard. Each panel is a glance with the most useful action right there:
 * resume what was playing, see and switch between the family's TVs, peek at the cameras, and the
 * latest notifications, notes and today's calendar. Setup lives in Settings.
 */
@Composable
fun HomeScreen(vm: MainViewModel, drive: DriveViewModel) {
    val context = LocalContext.current
    val store = remember { RecentStore(context) }
    // The list as last read, at once (read here only the first time in a run of the app), then read
    // again in the background: the saved list is JSON, and telling episodes apart runs regexes.
    var recent by remember { mutableStateOf(RecentCache.last ?: readRecent(store)) }
    // Continue watching taken off from a tile's menu: gone at once (the focus moving to its neighbour), until the
    // list is read again without it. The panel also moves the focus off a tile a fresh read is about to take away.
    val removing = remember { RemovedTiles() }
    // Each ask reads it again off the main thread (below); asks that come during a read make one more after it.
    val reloads = remember { Channel<Unit>(Channel.CONFLATED) }
    // Whenever Continue watching changes on this TV, read again at once: the player saving where it stopped (which
    // it does as it closes, a moment after Home is back on screen, so the read on coming back is too early for it),
    // a ✓ marked on a title's page, the phone's Watch tab, the other TVs' progress merged in.
    LaunchedEffect(Unit) { RecentChanges.of(context).collect { reloads.trySend(Unit) } }
    val scope = rememberCoroutineScope()
    // Coming back from the player: pick up the position it just saved (and a fresh token for the
    // Google-hosted posters: the one from start-up lasts an hour), and what the other TVs watched.
    // And today's calendar, if it's been a while (the TV woken in the morning: today's, not last night's).
    // And Recently added: what's new is worked out again (an episode just watched isn't), and libraries
    // last listed a while ago are listed again behind the screen.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        reloads.trySend(Unit); drive.refreshToken(); FamilySync.pullSoon(context); TodayCalendar.refreshSoon()
        drive.recheckNew(); drive.homeShown()
    }
    // A TV left on Home for hours: Recently added still catches up now and then (only while Home is up).
    LifecycleStartEffect(Unit) {
        val checking = scope.launch { while (true) { delay(com.woodruff.tvexplorer.cloud.HOME_RECHECK_MS); drive.homeShown() } }
        onStopOrDispose { checking.cancel() }
    }
    // What the other TVs watch shows here while Home stays up, not only when it opens.
    PullWhileShown()
    // Another TV's progress merged in while Home is up: show it.
    val syncSeen = remember { FamilySync.updates.value }
    LaunchedEffect(Unit) { FamilySync.updates.collect { if (it != syncSeen) reloads.trySend(Unit) } }
    // Resumed where anyone in the family last stopped: the other TVs' latest is fetched first (half
    // a second at most, usually already in), and a show another TV went on with plays its next episode.
    val resume = rememberResume()
    val play = { r: RecentItem ->
        resume {
            val now = latestOf(r, store.continueWatching())
            context.startActivity(PlayerActivity.intent(context, listOf(now.key), listOf(now.title), now.key))
        }
    }
    // Recently added movies and shows, after what's in progress; shows with new episodes among them
    // by when the newest came, with the NEW badge.
    val liveAdded by drive.recentlyAdded.collectAsStateWithLifecycle()
    val liveNews by drive.newEpisodes.collectAsStateWithLifecycle()
    val added = DashboardSamples.added ?: liveAdded
    val newShows = DashboardSamples.newShows ?: liveNews
    // Posters for what's in progress, from the Movies / TV Shows entries they belong to.
    val artwork by drive.artwork.collectAsStateWithLifecycle()
    // Read from disk once per run of the app, off the main thread (the posters follow when it's in).
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { com.woodruff.tvexplorer.cloud.EpisodeShows.load(context) } }
    val shows by com.woodruff.tvexplorer.cloud.EpisodeShows.map.collectAsStateWithLifecycle()
    // What the row would show of a fresh read is worked out with the latest of these (the loop stays the same coroutine).
    val latestAdded by rememberUpdatedState(added)
    val latestShows by rememberUpdatedState(shows)
    LaunchedEffect(Unit) {
        while (true) {
            reloads.receive()
            // On the next frame: what's being written now is all in first (the player takes a finished episode off
            // and puts the next one up next, one write after the other), and nothing's read while Home is off screen
            // (behind the player it's read as Home comes back).
            withFrameNanos {}
            val next = withContext(Dispatchers.Default) { readRecent(store) }
            // On the main thread, where the focus moves (whatever the read came back on).
            withContext(Dispatchers.Main.immediate) {
                // A tile about to go from under the focus (a film finished, a show taken off on another TV or the
                // phone, an added title now in progress): the focus moves on to the nearest tile that stays first,
                // before the row changes, so it's never left on nothing.
                removing.goingTo(rowKeys(next, removing.hidden, latestAdded, latestShows))
                recent = next
            }
        }
    }
    val arts = remember(recent, artwork, shows) { recent.items.associate { it.key to com.woodruff.tvexplorer.cloud.artworkFor(artwork, it.key, it.title, shows) } }
    // Which show (or film folder) each one sits under, looked up once on Drive.
    LaunchedEffect(recent, artwork) { if (artwork.isNotEmpty()) drive.resolveShows(recent.items.map { it.key }) }
    val driveToken by remember(drive) { drive.state.map { it.token }.distinctUntilChanged() }.collectAsStateWithLifecycle(drive.state.value.token)
    // What's added, less what already has a resume tile here (its tile leads to the same title): ten at most.
    val addedShown = remember(recent, added, shows) { addedBesides(recent, added, shows) }
    // A title's page, over Home (Back comes back to its poster); a show with new episodes opens at the first of them.
    val latestNews by rememberUpdatedState(newShows)
    val openAdded = { (place, f): Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile> ->
        TitlePages.open(place, f, latestNews[f.id]?.takeIf { it.announced }?.first?.id)
    }
    // Hold OK (or Menu) on a tile or a poster: the title menu, as anywhere else (a resume tile's offers its page,
    // Episodes / Details, since OK there plays). Play/Pause plays the title.
    var titleMenu by remember { mutableStateOf<MenuFor?>(null) }
    val run = rememberTitleRun(
        drive, changed = { reloads.trySend(Unit) }, removing = { tile, _ -> removing.start(tile) },
        playTile = { play(it) },
    )
    val shownRecent = remember(recent, removing.hidden.toList()) { recent.items.filter { RecentStore.showOf(it) !in removing.hidden } }
    // What was taken off is hidden only until a fresh read leaves it out (then it may come back, watched again).
    LaunchedEffect(recent) { removing.hidden.retainAll { show -> recent.items.any { RecentStore.showOf(it) == show } } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 28.dp, end = 28.dp, top = 14.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Header()
        PinnedMessage()
        Row(Modifier.fillMaxWidth().height(196.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ContinuePanel(
                shownRecent, recent::tileOf, arts, play, onMenu = { titleMenu = MenuFor(null, null, MenuPlace.HOME_RESUME, it) },
                added = addedShown, newShows = newShows, token = driveToken, openAdded = openAdded,
                onAddedMenu = { (place, f) -> titleMenu = MenuFor(place, f, MenuPlace.HOME_ADDED) },
                onAddedPlay = { (place, f) -> run.playNow(MenuFor(place, f, MenuPlace.HOME_ADDED)) },
                removing = removing,
                onMovies = { drive.openRoot(DrivePlace.Movies); vm.show(Screen.DRIVE) },
                onShows = { drive.openRoot(DrivePlace.TvShows); vm.show(Screen.DRIVE) },
                modifier = Modifier.weight(1.5f).fillMaxHeight(),
            )
            TvsPanel(vm, Modifier.weight(1f).fillMaxHeight())
        }
        Row(Modifier.fillMaxWidth().height(232.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CamerasPanel(vm, Modifier.weight(1.5f).fillMaxHeight())
            GlancePanel(vm, Modifier.weight(1f).fillMaxHeight())
        }
    }

    TitleMenu(titleMenu, run) { titleMenu = null }
}

/** An up-next tile's caption, in place of the progress bar: "Next · S2 E5" ("Up next" without an episode number). */
internal fun upNextCaption(title: String): String = episodeCode(title)?.let { "Next · $it" } ?: "Up next"

/** Resume tiles Home's Continue watching panel shows, at most. */
private const val RESUME_TILES = 9

/**
 * [added], less the titles already in Continue watching ([resuming]: the panel's resume tiles), found
 * as the Overview's Continue watching finds them ([Library.continuing], [shows]: media key to entry):
 * a show you're watching isn't repeated among the added posters, new episodes or not.
 */
internal fun notResuming(
    added: List<Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>>, resuming: List<RecentItem>, shows: Map<String, String>,
): List<Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>> {
    if (resuming.isEmpty() || added.isEmpty()) return added
    val watching = com.woodruff.tvexplorer.cloud.Library.continuing(added.map { it.second }, resuming, shows, ::matchKeyOf).mapTo(HashSet()) { it.first.id }
    return added.filter { it.second.id !in watching }
}

/**
 * Home's Continue watching as last read, kept while the app runs: coming back to Home shows it at
 * once while it's read again in the background.
 */
internal object RecentCache {
    @Volatile var last: HomeRecent? = null
}

/**
 * Home's Continue watching as read: its [items], newest first, and each one's tile ([tileOf]): its show, so a
 * show's tile stays the same tile, with the focus on it, as the show moves on to its next episode (finished here
 * and rolled on into it, or gone on with on another TV). Two reads of the same list are equal: nothing on screen
 * changes for a read that found nothing new.
 */
@androidx.compose.runtime.Immutable
internal data class HomeRecent(val items: List<RecentItem>, private val tiles: Map<String, String> = emptyMap()) {
    /** [item]'s tile key in Continue watching's row. */
    fun tileOf(item: RecentItem): String = tiles[item.key] ?: item.key
}

/**
 * Continue watching as saved now, kept for the next visit ([RecentCache]). The titles' show names
 * are worked out here too, so matching them to posters on screen is only a lookup.
 */
private fun readRecent(store: RecentStore): HomeRecent {
    val all = store.all()
    val list = store.continueWatching()
    list.forEach { matchKeyOf(it.title) }
    return HomeRecent(list, tileKeys(list, all)).also { RecentCache.last = it }
}

/**
 * Each of [watching]'s tile keys, by media key: its show as Continue watching groups the whole saved list ([all],
 * [RecentStore.showsOf]: an episode not known to sit under its show's entry yet still goes with one that is), so
 * it's the same whichever of the show's episodes the tile stands for. Never the same for two tiles.
 */
internal fun tileKeys(watching: List<RecentItem>, all: List<RecentItem>): Map<String, String> {
    val groups = RecentStore.showsOf(all)
    val showOf = HashMap<String, String>()
    all.forEachIndexed { i, r -> showOf.putIfAbsent(r.key, groups[i]) }
    val used = HashSet<String>()
    val out = HashMap<String, String>()
    for (r in watching) {
        var key = showOf[r.key] ?: RecentStore.showOf(r)
        // Two of one show (saved between the two reads): the second keeps its own key.
        if (!used.add(key)) { key = r.key; while (!used.add(key)) key += "'" }
        out[r.key] = key
    }
    return out
}

/** What's added, less what already has a resume tile in [recent] (its tile leads to the same title): ten at most. */
private fun addedBesides(
    recent: HomeRecent, added: List<Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>>, shows: Map<String, String>,
): List<Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>> = notResuming(added, recent.items.take(RESUME_TILES), shows).take(10)

/** Continue watching's row as it shows [recent] (less the shows [hidden] as taken off) and [added]: its tiles' keys, in order. */
private fun rowKeys(
    recent: HomeRecent, hidden: List<String>, added: List<Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>>, shows: Map<String, String>,
): List<String> =
    recent.items.filter { RecentStore.showOf(it) !in hidden }.take(RESUME_TILES).map(recent::tileOf) + addedBesides(recent, added, shows).map(::addedKey)

/**
 * Every change to this TV's Continue watching, counted while the app runs: the player saving where it stopped or
 * finishing something, a ✓ marked anywhere, the phone's Watch tab, the other TVs' progress merged in. The screens
 * that show it read it again when the count moves, whatever changed it. One listener on the store for the run.
 */
internal object RecentChanges {
    private val count = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** The store listened to, and the listening (held here: the store holds its listeners only weakly). */
    private var listening: Pair<android.content.Context, AutoCloseable>? = null

    /** The count, listened for from now on (once per run of the app). */
    @Synchronized
    fun of(context: android.content.Context): kotlinx.coroutines.flow.StateFlow<Int> {
        val app = context.applicationContext
        if (listening?.first !== app) {
            listening?.second?.close()
            // Called on the main thread, after the write.
            listening = app to RecentStore(app).onChange { count.value = count.value + 1 }
        }
        return count
    }
}

/**
 * While the screen is on show (Home, Streaming): the other TVs' progress fetched as often as [FamilySync.pullSoon]
 * lets it (every couple of minutes), so Continue watching follows what's watched on the family's other TVs and
 * devices with the screen left up, not only as it opens. Asked every half minute; only a pull that's due goes to
 * Google, and none without the network.
 */
@Composable
internal fun PullWhileShown() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(Unit) {
        val pulling = scope.launch { while (true) { delay(PULL_LOOK_MS); FamilySync.pullSoon(context) } }
        onStopOrDispose { pulling.cancel() }
    }
}

/** How often a screen on show asks for the other TVs' progress (see [PullWhileShown]). */
private const val PULL_LOOK_MS = 30_000L

// ---- Family message board ------------------------------------------------------------------

/** The message pinned from a phone, on every TV until dismissed here. */
@Composable
private fun PinnedMessage() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Board.load(context) } }
    val pin by Board.pin.collectAsStateWithLifecycle()
    val p = pin ?: return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.text.copy(alpha = 0.08f)).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvIcon(Sym.PushPin, size = 22.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(p.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(p.body.takeIf { it.isNotBlank() }, p.from?.let { "from $it" }).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PanelButton("Dismiss", Sym.Close) { Board.dismiss(context) }
    }
}

// ---- Header: greeting and clock --------------------------------------------------

@Composable
private fun Header() {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val weather by Weather.now.collectAsStateWithLifecycle()
    val cal by TodayCalendar.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { while (true) { Weather.refresh(context); delay(10 * 60_000L) } }
    // The clock moves as the minute turns, and only while Home is on screen: back from a film or the
    // screensaver it's right at once.
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(Unit) {
        val ticking = scope.launch {
            while (true) {
                now = System.currentTimeMillis()
                delay(untilMinuteTurns(now))
            }
        }
        onStopOrDispose { ticking.cancel() }
    }
    // Made once (again if the time zone changes), not on every tick.
    val zone = TimeZone.getDefault().id
    val timeFormat = remember(zone) { DateFormat.getTimeInstance(DateFormat.SHORT) }
    val dateFormat = remember(zone) { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val (hour, day) = remember(now, zone) {
        Calendar.getInstance().apply { timeInMillis = now }.let { it.get(Calendar.HOUR_OF_DAY) to it.get(Calendar.DAY_OF_YEAR) }
    }
    val greeting = when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
    val accent = Palette.accent
    val title = remember(greeting, accent) {
        buildAnnotatedString {
            append("$greeting, ")
            withStyle(SpanStyle(color = accent)) { append("Woodruff Family") }
        }
    }
    // A new line each hour, the same one all hour (no flicker when the clock ticks).
    val lines = when (hour) { in 5..11 -> MORNING; in 12..16 -> AFTERNOON; in 17..23 -> EVENING; else -> LATE }
    // Mornings: a briefing (weather and today's calendar) instead of the playful line.
    // (The playful line when the briefing has nothing to say: no weather yet, and the calendar offline.)
    val line = (if (hour in 4..9) briefing(weather, cal) else "").ifEmpty { lines[(day * 24 + hour) % lines.size] }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, style = MaterialTheme.typography.bodyMedium, color = Palette.muted, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(timeFormat.format(Date(now)), style = MaterialTheme.typography.headlineSmall)
            Text(
                dateFormat.format(Date(now)) + (weather?.let { "  ·  ${it.tempF}° ${it.summary}" } ?: ""),
                style = MaterialTheme.typography.bodySmall, color = Palette.muted,
            )
        }
    }
}

/** How long until the clock next turns a minute (just after, so the new minute shows). */
internal fun untilMinuteTurns(now: Long): Long = 60_000L - now.mod(60_000L) + 20L

/** "Partly cloudy, 64° · high 72°, low 55° · 20% rain · 2 events today, first Dentist 9:30 AM". */
private fun briefing(w: Weather.Now?, cal: com.woodruff.tvexplorer.calendar.CalendarState): String {
    val parts = mutableListOf<String>()
    if (w != null) {
        parts += "${w.summary}, ${w.tempF}°"
        parts += "high ${w.highF}°, low ${w.lowF}°"
        if (w.rainChance >= 20) parts += "${w.rainChance}% chance of rain"
    }
    calendarBriefing(cal)?.let { parts += it }
    return parts.joinToString("  ·  ")
}

/**
 * The calendar's part of the morning briefing; null when there's nothing true to say: not connected,
 * or offline before today's events could be fetched (not "nothing on the calendar").
 */
internal fun calendarBriefing(cal: com.woodruff.tvexplorer.calendar.CalendarState): String? {
    // Not until today's events are in: before the first answer, "nothing on the calendar" isn't known.
    if (!cal.connected || !cal.loaded) return null
    val n = cal.events.size
    return when {
        n > 0 -> "$n event${if (n == 1) "" else "s"} today, first ${cal.events.first().title} ${eventTime(cal.events.first())}"
        cal.offline -> null
        else -> "nothing on the calendar"
    }
}

private val MORNING = listOf(
    "Coffee first, credits later.",
    "Rise and stream.",
    "Cartoons and cereal o’clock.",
    "Early show, best seats in the house.",
    "Morning matinee, anyone?",
)
private val AFTERNOON = listOf(
    "Perfect time for a matinee.",
    "Popcorn pairs well with lunch.",
    "An intermission from the day.",
    "One more episode won’t hurt.",
    "Snack break, then the next episode.",
)
private val EVENING = listOf(
    "What are we watching tonight?",
    "Lights down, phones away.",
    "Prime time at the Woodruffs’.",
    "Grab the blankets and the popcorn.",
    "Just one more episode… probably.",
    "The remote is the real MVP.",
)
private val LATE = listOf(
    "Lights down, volume low.",
    "Still up? Same.",
    "Midnight movie club is in session.",
    "Shh, the house is sleeping.",
)

// ---- Panel frame ----------------------------------------------------------------------------

@Composable
private fun Panel(
    title: String, modifier: Modifier, note: String? = null,
    /** In place of [title]: an eyebrow that changes by itself (Continue watching's follows the focus). */
    eyebrow: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.glassPanel(RoundedCornerShape(26.dp)).padding(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { if (eyebrow != null) eyebrow() else PanelEyebrow(title) }
            if (note != null) Text(note, color = Palette.muted, style = MaterialTheme.typography.labelSmall)
        }
        content()
    }
}

/** A panel's eyebrow: its name, UPPERCASE, in the Woodruff blue. */
@Composable
private fun PanelEyebrow(title: String) {
    Text(title.uppercase(), color = Palette.accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

/**
 * Continue watching's eyebrow: "RECENTLY ADDED" while the focus is on an added poster ([onAdded]) or there are
 * no resume tiles ([onlyAdded]), else "CONTINUE WATCHING"; the two words cross-fade in place as the focus
 * crosses between the groups. Only this reads [onAdded], so a focus move recomposes nothing else.
 */
@Composable
private fun ContinueEyebrow(onAdded: androidx.compose.runtime.State<Boolean>, onlyAdded: Boolean) {
    val words = if (onlyAdded || onAdded.value) "Recently added" else "Continue watching"
    FadeBetween(words, remember { androidx.compose.animation.core.tween<Float>(200, easing = TvMotion.GlideEase) }, label = "eyebrow") { PanelEyebrow(it) }
}

/** A small text button inside a panel: white with dark words when focused. */
@Composable
private fun PanelButton(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusButton(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = Palette.surfaceHigh, focusedColor = Palette.text,
        content = Palette.text, focusedContent = Palette.background,
        focusedScale = 1.06f,
    ) { tint ->
        Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            TintIcon(icon, tint.color, size = 18.dp)
            RowText(label, tint.color, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

// ---- Continue watching ----------------------------------------------------------------------

@Composable
private fun ContinuePanel(
    recent: List<RecentItem>, tileOf: (RecentItem) -> String,
    arts: Map<String, com.woodruff.tvexplorer.cloud.DriveFile?>, play: (RecentItem) -> Unit, onMenu: (RecentItem) -> Unit,
    added: List<Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>>,
    newShows: Map<String, com.woodruff.tvexplorer.cloud.NewShow>, token: String?,
    openAdded: (Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>) -> Unit,
    onAddedMenu: (Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>) -> Unit,
    onAddedPlay: (Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>) -> Unit,
    removing: RemovedTiles,
    onMovies: () -> Unit, onShows: () -> Unit, modifier: Modifier,
) {
    // Whether the focus is on an added poster (the eyebrow says RECENTLY ADDED): written by the tiles, read by the eyebrow alone.
    val onAdded = remember { mutableStateOf(false) }
    // Each tile's handle, by key, and the one with the focus: a tile about to go hands the focus to the nearest that
    // stays, on its right first, else on its left, else the panel's first button (title-access §4.2).
    val requesters = remember { HashMap<String, FocusRequester>() }
    val requester = { key: String -> requesters.getOrPut(key) { FocusRequester() } }
    val focusedKey = remember { arrayOfNulls<String>(1) }
    val firstButton = remember { FocusRequester() }
    val latestRecent by rememberUpdatedState(recent)
    val latestAdded by rememberUpdatedState(added)
    val latestTileOf by rememberUpdatedState(tileOf)
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // Where the focus still has to go once the row has changed: its first tile, else the panel's first button, when
    // nothing it was on stays.
    var emptied by remember { mutableIntStateOf(0) }
    // Tiles about to go (taken off from their menu, in this same press; or left out of a fresh read): the focus moves
    // on first, before they go, so it's never left on nothing; then they go.
    DisposableEffect(removing) {
        removing.keyOf = { tile ->
            // The tile on screen for it: the same item, else its show's (the menu's may be a later episode).
            val show = RecentStore.showOf(tile)
            val shown = latestRecent.firstOrNull { it.key == tile.key } ?: latestRecent.firstOrNull { RecentStore.showOf(it) == show }
            latestTileOf(shown ?: tile)
        }
        removing.handOff = handOff@{ stays ->
            val focused = focusedKey[0] ?: return@handOff
            if (stays(focused)) return@handOff
            val keys = latestRecent.take(RESUME_TILES).map(latestTileOf) + latestAdded.map { addedKey(it) }
            val to = nearestThatStays(keys, focused, stays)
            when {
                to == null -> emptied++
                // A neighbour scrolled out of the row isn't composed: the row's own move brings it in.
                !requester(to).tryFocus() -> focusManager.moveFocus(
                    if (keys.indexOf(to) > keys.indexOf(focused)) androidx.compose.ui.focus.FocusDirection.Right else androidx.compose.ui.focus.FocusDirection.Left,
                )
            }
        }
        onDispose { removing.handOff = null; removing.keyOf = { it.key } }
    }
    // Nothing the focus was on stays: the row's first tile once it's there, or the panel's first button.
    LaunchedEffect(emptied) {
        if (emptied == 0) return@LaunchedEffect
        repeat(10) {
            withFrameNanos {}
            val first = latestRecent.firstOrNull()?.let(latestTileOf) ?: latestAdded.firstOrNull()?.let { addedKey(it) }
            if ((first != null && requester(first).tryFocus()) || firstButton.tryFocus()) return@LaunchedEffect
        }
    }
    val title = if (recent.isEmpty() && added.isNotEmpty()) "Recently added" else "Continue watching"
    Panel(title, modifier.onFocusChanged { if (!it.hasFocus) onAdded.value = false }, eyebrow = { ContinueEyebrow(onAdded, onlyAdded = recent.isEmpty() && added.isNotEmpty()) }) {
        if (recent.isEmpty() && added.isEmpty()) {
            Text("Nothing in progress.", style = MaterialTheme.typography.titleMedium)
            Text("Pick something to start; it shows up here to resume.", color = Palette.muted, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PanelButton("Movies", Sym.Movie, Modifier.focusRequester(firstButton), onMovies)
                PanelButton("TV Shows", Sym.Tv, onClick = onShows)
            }
            return@Panel
        }
        // Posters, like the libraries, newest first; a bar shows how far through. Then what's new in Movies and TV
        // Shows. One row whether or not anything's in progress: an added poster keeps the focus as the last resume
        // tile goes, or the first one comes. A row clips at its ends, so it leaves room there for a focused tile's
        // grown edge and outline. The whole row is composed ahead while the TV is idle, not each poster as it
        // slides in. The focused poster rests at the row's leading edge and the row glides along to it, as in the
        // Apple TV app.
        val row = remember { posterRowState() }
        PivotScroll(row, Pivot(offset = 14.dp), TvMotion.PosterRowGlide) {
            LazyRow(
                Modifier.fillMaxWidth().weight(1f), state = row, horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            ) {
                items(recent.take(RESUME_TILES), key = tileOf) { m ->
                    val key = tileOf(m)
                    ResumeTile(
                        m, arts[m.key], token, play, onMenu,
                        // Taken off Continue watching: it glides out, the rest gliding along (no fades).
                        Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null).fillMaxHeight().aspectRatio(2f / 3f)
                            .focusRequester(requester(key))
                            .onFocusChanged {
                                if (it.isFocused) { onAdded.value = false; focusedKey[0] = key } else if (focusedKey[0] == key) focusedKey[0] = null
                            },
                    )
                }
                // A pause between the two groups (24 dp, against 12 between tiles): whitespace, no line.
                if (recent.isNotEmpty() && added.isNotEmpty()) item(key = "pause", contentType = "pause") { Spacer(Modifier.width(12.dp)) }
                // Then what's new in Movies and TV Shows.
                items(added, key = { addedKey(it) }) { a ->
                    AddedPoster(a, newShows, token, openAdded, onAddedMenu, onAddedPlay, requester(addedKey(a)), onAdded, focusedKey)
                }
            }
        }
    }
}

/**
 * Where the focus goes from [focused], a tile of [keys] (the row's keys, in order) that won't stay: the nearest
 * that does ([stays]), on its right first, then on its left; null when none does.
 */
internal fun nearestThatStays(keys: List<String>, focused: String, stays: (String) -> Boolean): String? {
    val at = keys.indexOf(focused)
    if (at < 0) return keys.firstOrNull(stays)
    for (i in at + 1 until keys.size) if (stays(keys[i])) return keys[i]
    for (i in at - 1 downTo 0) if (stays(keys[i])) return keys[i]
    return null
}

/** A Recently added poster's key in Continue watching's row (apart from the resume tiles' keys, their shows'). */
private fun addedKey(a: Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>): String = "new-" + a.second.id

/**
 * A Recently added poster on Home: OK opens its title page, holding OK (or Menu) its title menu ([menu]),
 * Play/Pause plays it ([play]). Home's posters are small, so a show with new episodes gets the NEW badge
 * rather than words over its art (its page and menu say which). Taking the focus tells the panel's eyebrow
 * ([onAdded]) and remembers itself in [focusedKey].
 */
@Composable
private fun LazyItemScope.AddedPoster(
    a: Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>, newShows: Map<String, com.woodruff.tvexplorer.cloud.NewShow>, token: String?,
    open: (Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>) -> Unit,
    menu: (Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>) -> Unit,
    play: (Pair<DrivePlace, com.woodruff.tvexplorer.cloud.DriveFile>) -> Unit,
    requester: FocusRequester,
    onAdded: androidx.compose.runtime.MutableState<Boolean>,
    focusedKey: Array<String?>,
) {
    val key = addedKey(a)
    PosterTile(
        a.second, token, onClick = { open(a) }, onLongClick = { menu(a) },
        modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null).fillMaxHeight().focusRequester(requester).onFocusChanged {
            if (it.isFocused) { onAdded.value = true; focusedKey[0] = key } else if (focusedKey[0] == key) focusedKey[0] = null
        },
        label = com.woodruff.tvexplorer.cloud.Library.label(a.second),
        newBadge = newShows[a.second.id]?.announced == true,
        onPlay = { play(a) },
    )
}

/**
 * Continue watching tiles being taken off from their menu (title-access §4.2): the focus moves to the tile's
 * neighbour first ([handOff], set by the panel while it's on screen), then its show is [hidden] until a fresh
 * read of Continue watching leaves it out. A fresh read about to take tiles away ([goingTo]) moves the focus
 * off them the same way first.
 */
@androidx.compose.runtime.Stable
internal class RemovedTiles {
    val hidden = androidx.compose.runtime.mutableStateListOf<String>()

    /**
     * Moves the focus off a tile that's about to go (one [stays] says won't stay) to the nearest that stays; set
     * by the panel while it's on screen. Main thread.
     */
    internal var handOff: ((stays: (String) -> Boolean) -> Unit)? = null

    /** The key of the tile on screen for a Continue watching item; set by the panel while it's on screen. */
    internal var keyOf: (RecentItem) -> String = { it.key }

    /** [tile] was chosen to come off: in the same press, before anything is written. Main thread. */
    fun start(tile: RecentItem) {
        val key = keyOf(tile)
        handOff?.invoke { it != key }
        hidden += RecentStore.showOf(tile)
    }

    /** The row is about to show [keys] (its tiles', in order): the focus moves off any tile not among them first. Main thread. */
    fun goingTo(keys: List<String>) {
        val staying = keys.toHashSet()
        handOff?.invoke { it in staying }
    }
}

@Composable
private fun ResumeTile(
    r: RecentItem, art: com.woodruff.tvexplorer.cloud.DriveFile?, token: String?,
    play: (RecentItem) -> Unit, onMenu: (RecentItem) -> Unit, modifier: Modifier,
) {
    // The card's glass and lit rim are CardStyle's, the focus ring the card's own; its art covers it all, so
    // there's no fill under it. Menu, like holding OK, is the long click.
    TvCard(
        onClick = { play(r) }, onLongClick = { onMenu(r) },
        shape = Shapes.card,
        // Play/Pause plays it, as OK does.
        modifier = modifier.playPauseKey { play(r) },
        focusedScale = 1.05f,
        borderWidth = 2.dp, focusedBorderColor = Palette.focusRim,
    ) {
        Box(Modifier.fillMaxSize().border(1.dp, Palette.rim, Shapes.card)) {
            val poster = art?.posterUrl?.takeIf { token != null || !isGoogle(it) }
            ResumeArt(r, poster, token)
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp)) {
                // A poster carries its own title; an episode still says which one it is (up next, the caption does).
                // Worked out once, not on every redraw of the tile (finding the episode runs regexes).
                val label = remember(r.title, poster == null, r.upNext) {
                    when {
                        poster == null -> Format.title(r.title)
                        r.upNext -> null
                        else -> episodeCode(r.title)
                    }
                }
                if (label != null) Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                // The next episode hasn't started: which one it is, instead of an empty bar.
                if (r.upNext) Text(
                    remember(r.title) { upNextCaption(r.title) }, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
                )
                // On artwork: the blue of art over a white 20 % track, the same in both themes.
                else UsageBar(r.progress, Modifier.padding(top = 4.dp), fill = ArtAccent, track = Color.White.copy(alpha = 0.2f))
            }
        }
    }
}


/**
 * Artwork for a resume tile: the film's or show's poster when the library has one, else the
 * video's own frame when it's on the TV, else a plain card with a play symbol.
 */
@Composable
private fun ResumeArt(r: RecentItem, poster: String?, token: String?) {
    val context = LocalContext.current
    val ref = MediaRef.parse(r.key)
    // Artwork's stand-in under (or instead of) its picture: dark in both themes.
    Box(Modifier.fillMaxSize().background(TitleCardBrush)) {
        when {
            poster != null -> {
                val request = remember(poster, token) {
                    coil.request.ImageRequest.Builder(context).data(poster)
                        .apply { if (isGoogle(poster) && token != null) addHeader("Authorization", "Bearer $token") }
                        .size(300, 450).crossfade(150).build()
                }
                AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            // Its frame saved on disk, not decoded from the video on every visit.
            ref is MediaRef.Local -> AsyncImage(model = rememberVideoThumb(File(ref.path)), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else -> TvIcon(Sym.PlayArrow, size = 34.dp, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.align(Alignment.Center).offset(y = (-14).dp))
        }
        // Darken only the bottom, under the label and the bar.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
    }
}


// ---- TVs ------------------------------------------------------------------------------------

/** How wide another TV's picture is asked for: the TVs panel shows it 112 dp wide (224 px on a 1080p TV). */
private const val THUMB_PX = 240

/** Every TV in the family: switch between them to see what's on and a live picture. */
@Composable
private fun TvsPanel(vm: MainViewModel, modifier: Modifier) {
    val context = LocalContext.current
    // Starts from what the TVs were doing when last asked (instead of "Looking…"), then refreshes.
    var tvs by remember { mutableStateOf(DashboardSamples.tvs ?: TvLinks.lastStatuses()) }
    var selected by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (DashboardSamples.tvs != null) return@LaunchedEffect
        withContext(Dispatchers.IO) { TvLinks.load(context) }
        while (true) {
            if (AppVisibility.foreground || tvs.isEmpty()) tvs = runCatching { TvLinks.statuses(context) }.getOrDefault(tvs)
            delay(10_000)
        }
    }
    val sel = tvs.firstOrNull { it.id == selected } ?: tvs.firstOrNull()
    Panel("TVs", modifier, note = if (tvs.size > 1) "${tvs.count { it.online }} on" else null) {
        if (sel == null) { Text("Looking…", color = Palette.muted); return@Panel }
        if (tvs.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 10.dp)) {
                items(tvs, key = { it.id }) { t -> FilterPill(t.name, t.id == sel.id, { selected = t.id }) }
            }
        }
        // A live picture of another TV (only while Woodruff is on its screen); this TV needs none.
        val isThis = sel.id == tvs.first().id
        var shot by remember(sel.id) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(sel.id, sel.online) {
            if (isThis || !sel.online || DashboardSamples.tvs != null) return@LaunchedEffect
            val linked = TvLinks.find(sel.id) ?: return@LaunchedEffect
            while (true) {
                if (AppVisibility.foreground) {
                    shot = withContext(Dispatchers.IO) {
                        // A 112dp thumbnail: the other TV copies and sends one this size, not its 960px picture.
                        runCatching { TvLinks.screen(linked, THUMB_PX)?.let { com.woodruff.tvexplorer.remote.TvScreen.thumbnail(it, THUMB_PX)?.asImageBitmap() } }.getOrNull()
                    }
                }
                // Each picture makes the other TV capture its screen, so not too often.
                delay(10_000)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            // Only another TV has a picture worth showing; otherwise a small icon keeps room for the title.
            val s = shot
            if (s != null) {
                Image(
                    s, contentDescription = "${sel.name} screen", contentScale = ContentScale.Crop,
                    modifier = Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Palette.surfaceHigh), contentAlignment = Alignment.Center) {
                    TvIcon(Sym.Tv, size = 24.dp, tint = if (sel.online) Palette.text else Palette.muted)
                }
            }
            Column(Modifier.weight(1f)) {
                val p = sel.playing
                Text(sel.name + if (isThis && tvs.size > 1) " · this TV" else "", style = MaterialTheme.typography.labelMedium, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Off, or (TV health, finding 55) answering but turning down this TV's link: Link again.
                Text(
                    when { sel.refused -> "Link again"; !sel.online -> "Off"; p != null -> Format.title(p.title); else -> "Nothing playing" },
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (sel.refused) Palette.attention else Color.Unspecified,
                )
                if (sel.online && p != null) {
                    Text(
                        (if (p.playing) "Playing" else "Paused") + " · " + p.app,
                        color = if (p.playing) Palette.success else Palette.muted, style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        val p = sel.playing
        if (sel.online && p != null && p.durationMs > 0) {
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                UsageBar(p.positionMs.toFloat() / p.durationMs, Modifier.weight(1f))
                Text(
                    "${Format.duration(p.positionMs)} / ${Format.duration(p.durationMs)}", color = Palette.muted,
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
        if (tvs.size == 1) {
            Spacer(Modifier.weight(1f))
            PanelButton("Link another TV", Sym.Settings) { vm.show(Screen.SETTINGS) }
        }
    }
}

// ---- Cameras ---------------------------------------------------------------------------------

/** Camera tiles; focusing one shows it live (one at a time), selecting opens it full screen. */
@Composable
private fun CamerasPanel(vm: MainViewModel, modifier: Modifier) {
    val state by Nest.state.collectAsStateWithLifecycle()
    // (With Home's live cameras turned off, nothing streams here: WebRTC waits for the Command Center.)
    LaunchedEffect(Unit) { if (DashboardSamples.cameras == null) Nest.warm(streams = Appearance.homeCameras != Appearance.HomeCameras.OFF) }
    val samples = DashboardSamples.cameras
    val cams = state.cameras
    val count = samples?.size ?: cams.size
    // Live only while Woodruff is on screen: a video playing on top, another app or the TV
    // sleeping stops the streams (each one counts against Google's limits).
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val visible = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    // Wait a moment before connecting, so passing through Home (opening straight to the Command
    // center, or a quick switch) doesn't start four streams only to close them again.
    var onScreen by remember { mutableStateOf(false) }
    // Low-memory TVs can't decode four streams and stay responsive: there only the camera you're on plays.
    val context = LocalContext.current
    val lowRam = remember { context.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true }
    var focusedCam by remember { mutableStateOf<String?>(null) }
    // Where the focus is right now; it only becomes the live tile once it rests there, so passing
    // across the tiles doesn't tear down and start a camera stream on every press. Read only here,
    // not while composing, so moving across the tiles recomposes nothing.
    val focusRaw = remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        snapshotFlow { focusRaw.value }.collectLatest { r ->
            // Focus left the tiles: back to rotating (in "one at a time" mode) instead of keeping the last one live.
            if (r == null) { focusedCam = null; return@collectLatest }
            delay(600)
            focusedCam = r
        }
    }
    // "One at a time" (and low-memory TVs): one tile streams, moving on every two minutes; the others
    // show their last frame. The tile you're on always plays. (Each move starts one stream, and Google
    // allows only so many commands a minute: the stream it leaves isn't told to stop, and it moves on
    // before a renewal would be due, so it costs half what four live tiles do.)
    val mode = Appearance.homeCameras
    val rotate = mode == Appearance.HomeCameras.ROTATE || (lowRam && mode == Appearance.HomeCameras.ALL)
    var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(rotate, onScreen) { while (rotate && onScreen) { delay(com.woodruff.tvexplorer.nest.ROTATE_EVERY_MS); turn++ } }
    LaunchedEffect(visible) { onScreen = false; if (visible) { delay(1_500); onScreen = true } }
    val liveTiles = onScreen && mode != Appearance.HomeCameras.OFF
    val shown = cams.take(4)
    val rotating = if (rotate && liveTiles && state.step == NestStep.CONNECTED) rotatingTile(shown.map { it.name }, focusedCam, turn) else null
    // When it moves on, the camera it was showing closes now instead of staying up for another
    // screen, so one at a time really is one (as are any still up from the Command center). Moved on
    // from another tile, Google isn't told to stop the one it leaves: its session ends by itself.
    val rotatedFrom = remember { mutableStateOf<String?>(null) }
    LaunchedEffect(rotating) {
        if (rotating != null) CameraStreams.closeIdle(stop = !com.woodruff.tvexplorer.nest.movedOn(rotatedFrom.value, rotating))
        rotatedFrom.value = rotating
    }
    // Offline (no working network, or Google unreachable listing them) for longer than the grace:
    // the tiles keep their last pictures with OFFLINE, and no stream is started that can't connect.
    val networkUp by com.woodruff.tvexplorer.util.NetworkWatch.online.collectAsStateWithLifecycle()
    val offline = rememberOfflineShown(samples == null && state.step == NestStep.CONNECTED && (state.offline || !networkUp)) || DashboardSamples.camerasOffline
    // Whether Google ended the cameras' sign-in (read off the main thread when it stops being connected).
    val ended by produceState(false, state.step) {
        value = state.step != NestStep.CONNECTED && withContext(Dispatchers.IO) { GoogleAuth.hasEnded(context, GoogleAuth.Grant.NEST) }
    }
    Panel("Cameras", modifier, note = if (count > 0) "$count" else null) {
        when {
            // Four at a glance in a 2×2 grid; the rest are in the Command center.
            samples != null -> CameraGrid4(samples.take(4)) { _, name ->
                // The gallery's sample cameras: streaming as CameraSamples says (there's no WebRTC there),
                // or their last pictures with OFFLINE.
                val sample = CameraSamples.camera(name)
                CameraTile(name, sample, live = sample != null && !offline, offline = offline, onClick = {})
            }
            state.step == NestStep.CONNECTED && cams.isNotEmpty() -> CameraGrid4(shown) { i, cam ->
                // Play live on their own, like the Command center.
                key(cam.name) {
                    CameraTile(
                        cam.label, cam,
                        live = liveTiles && !offline && cam.webRtc && (!rotate || rotating == cam.name),
                        offline = offline,
                        onFocus = { f -> if (f) focusRaw.value = cam.name else if (focusRaw.value == cam.name) focusRaw.value = null },
                        onClick = { openCameraAt = i; vm.show(Screen.CAMERAS) },
                    )
                }
            }
            state.step == NestStep.CONNECTED -> Text(
                when {
                    // Never listed, and offline: they come back by themselves.
                    offline -> "Cameras will show when the TV is back online."
                    state.loading || state.offline -> "Loading cameras…"
                    else -> "No cameras found"
                },
                color = Palette.muted, style = MaterialTheme.typography.bodyMedium,
            )
            // Google ended the cameras' sign-in: where to connect them again.
            ended -> {
                Text("Connect your cameras again.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                PanelButton("Open Command Center", Sym.Videocam) { vm.show(Screen.CAMERAS) }
            }
            else -> {
                Text("Google Home cameras aren’t connected.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                PanelButton("Set up in Settings", Sym.Settings) { vm.show(Screen.SETTINGS) }
            }
        }
    }
}

/**
 * "One at a time": which of Home's camera [tiles] plays live. The one you're on, else the one whose
 * [turn] it is (they take turns in order); null when there are none.
 */
internal fun rotatingTile(tiles: List<String>, focused: String?, turn: Int): String? = when {
    focused != null && focused in tiles -> focused
    tiles.isEmpty() -> null
    else -> tiles[turn.mod(tiles.size)]
}

/**
 * Up to four tiles, two per row. A plain layout on purpose, not a lazy grid: live video is an
 * Android view, and an Android view inside a lazy layout crashed ("release should only be called
 * once") when a tile stopped streaming or Home closed.
 */
@Composable
private fun <T> CameraGrid4(items: List<T>, tile: @Composable (Int, T) -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEachIndexed { row, pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEachIndexed { col, item -> Box(Modifier.weight(1f)) { tile(row * 2 + col, item) } }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * A camera on Home: streaming when [live] (it's meant to), else its last picture (with OFFLINE over
 * it when the cameras can't be reached: [offline]) or its symbol. Its name on a chip; LIVE only while
 * the stream's frames come, never while it connects, reconnects or holds a picture that has stopped.
 */
@Composable
private fun CameraTile(label: String, cam: com.woodruff.tvexplorer.nest.Camera?, live: Boolean, offline: Boolean = false, onFocus: (Boolean) -> Unit = {}, onClick: () -> Unit) {
    // Whether this tile has the focus, read only by its video (the focused tile plays smoothest).
    val focused = remember { mutableStateOf(false) }
    // What its video shows (live frames, a held picture, or none), for the LIVE badge.
    var picture by remember { mutableStateOf(CameraPicture.NONE) }
    LaunchedEffect(live) { if (!live) picture = CameraPicture.NONE }
    TvCard(
        onClick = onClick,
        shape = Shapes.card,
        modifier = Modifier.fillMaxWidth().height(80.dp).onFocusChanged { focused.value = it.isFocused; onFocus(it.isFocused) },
        focusedScale = 1.06f,
        borderWidth = 2.dp, focusedBorderColor = Palette.focusRim,
    ) {
        // Edge to edge, in the tile's own rounded shape (the card's): the picture fills the whole tile, under
        // CardStyle's lit rim.
        Box(Modifier.fillMaxSize().background(Color(0xFF0B0E13)).border(1.dp, Palette.rim, Shapes.card)) {
            val stills by CameraStills.stills.collectAsStateWithLifecycle()
            // The gallery's sample tiles have no camera: their pictures are kept by name.
            val still = stills[cam?.name ?: label]
            val stillImage = remember(still) { still?.bitmap?.asImageBitmap() }
            if (live && cam != null) LiveVideo(cam, audio = false, fill = true, focused = { focused.value }, onPicture = { picture = it })
            else if (stillImage != null) Image(stillImage, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                TvIcon(Sym.Videocam, size = 28.dp, tint = Color.White.copy(alpha = 0.45f))
                when {
                    offline -> Text("Offline", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall)
                    // Older Nest models only stream over RTSP, which Google's API doesn't offer to apps.
                    cam != null && !cam.webRtc -> Text("No live view for this model", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(
                label, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
            when {
                live && picture == CameraPicture.LIVE -> StatusBadge("LIVE", BadgeKind.LIVE, Modifier.align(Alignment.TopEnd).padding(6.dp))
                // Its last picture, as it was: OFFLINE says it isn't live (a tile with no picture says it in its middle).
                offline && stillImage != null -> StatusBadge("OFFLINE", BadgeKind.OFFLINE, Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
        }
    }
}

// ---- At a glance: today, notifications, notes -------------------------------------------------

private data class GlanceItem(val icon: ImageVector, val title: String, val sub: String, val unread: Boolean, val onClick: (() -> Unit)?)

@Composable
private fun GlancePanel(vm: MainViewModel, modifier: Modifier) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Notes.load(context) } }
    val notices by Notices.items.collectAsStateWithLifecycle()
    val notes by Notes.items.collectAsStateWithLifecycle()
    val liveCal by TodayCalendar.state.collectAsStateWithLifecycle()
    val cal = DashboardSamples.calendar ?: liveCal
    // Offline words for the calendar only after the grace (a TV waking reconnects within it).
    val calOffline = rememberOfflineShown(cal.offline) || (DashboardSamples.calendar?.offline == true)
    // The time, moved on as each minute turns while Home is on screen: an event that's over gives way to the next
    // one on the TV left on Home (the calendar row read it only when something else redrew the panel). Only the
    // row's words changing redraws the panel.
    val clock = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val ticks = rememberCoroutineScope()
    LifecycleStartEffect(Unit) {
        val ticking = ticks.launch {
            while (true) {
                clock.longValue = System.currentTimeMillis()
                delay(untilMinuteTurns(clock.longValue))
            }
        }
        onStopOrDispose { ticking.cancel() }
    }
    val calRow by remember(cal, calOffline) { derivedStateOf { calendarGlance(cal, clock.longValue, calOffline) } }
    val memories by produceState(0) {
        value = withContext(Dispatchers.IO) { runCatching { Memories.forToday(context) { Appearance.photos(context) }.size }.getOrDefault(0) }
    }
    val items = buildList {
        if (memories > 0) add(GlanceItem(Sym.PhotoLibrary, "On this day", "$memories photo${if (memories == 1) "" else "s"} from earlier years", false) {
            com.woodruff.tvexplorer.screensaver.SlideshowActivity.start(context, memories = true)
        })
        calRow?.let { row ->
            add(GlanceItem(Sym.Event, row.title, row.sub, false, if (row.opensSettings) ({ openSettingsAt(vm, SettingsAt.ACCOUNTS) }) else null))
        }
        notices.take(2).forEach { n ->
            val icon = when (n.source) { NoticeSource.PHONE -> Sym.PhoneIphone; NoticeSource.MAIL -> Sym.Email; NoticeSource.SYSTEM -> Sym.Notifications }
            // Its time today, its date before; a camera's alert says which camera first (glanceSub).
            val at = if (android.text.format.DateUtils.isToday(n.at)) android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(n.at)) else Format.date(n.at)
            add(GlanceItem(icon, n.title, com.woodruff.tvexplorer.notify.glanceSub(n, at), !n.read) { vm.show(Screen.NOTIFICATIONS) })
        }
        (notes.firstOrNull { it.pinned } ?: notes.firstOrNull())?.let { n ->
            val first = n.body.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
            add(GlanceItem(Sym.EditNote, n.title.ifBlank { first }, if (n.title.isBlank()) "Note" else first, false) { vm.show(Screen.NOTES) })
        }
    }.take(4)
    // One glass highlight gliding from row to row, under them on the panel's glass (not cut at the
    // rows' ends: the panel doesn't clip a grown row either).
    val platter = rememberFocusPlatter()
    Panel("At a glance", modifier) {
        if (items.isEmpty()) Text("All caught up.", color = Palette.muted)
        Column(Modifier.focusPlatterHost(platter, GlanceRowShape, Palette.surfaceHigh, clip = false)) {
            items.forEach { g -> GlanceRow(g, platter) }
        }
    }
}

/** A glance row's corners, and its highlight's. */
private val GlanceRowShape = RoundedCornerShape(10.dp)

/** The calendar's row in At a glance: its two lines, and whether OK opens Settings → Accounts (to connect it again). */
internal data class CalendarGlance(val title: String, val sub: String, val opensSettings: Boolean = false)

/**
 * The calendar's row at [now] (null: not connected, no row). Today's events stay, offline or not;
 * offline before any came in today ([offlineShown]: past the grace) it says so calmly ("Offline",
 * or "Can't reach Google right now" when the network is fine); before the first answer, or within the
 * grace, it claims nothing. Only a sign-in Google ended asks to connect again, and OK goes where.
 */
internal fun calendarGlance(cal: com.woodruff.tvexplorer.calendar.CalendarState, now: Long, offlineShown: Boolean): CalendarGlance? {
    if (cal.ended && !cal.connected) return CalendarGlance("Connect Google Calendar again", "Settings → Accounts", opensSettings = true)
    if (!cal.connected) return null
    val next = cal.events.firstOrNull { (it.end ?: it.start ?: Long.MAX_VALUE) > now }
    return when {
        next != null -> CalendarGlance(next.title, eventTime(next))
        // Today's (all over by now), or loaded and nothing on: as it is, offline or not.
        cal.events.isNotEmpty() || (cal.loaded && !cal.offline) -> CalendarGlance("Nothing else today", "Calendar")
        cal.offline && offlineShown -> CalendarGlance(
            "Calendar", if (cal.noNetwork) "Offline · updates when the TV reconnects" else com.woodruff.tvexplorer.ui.components.OfflineWords.full(google = true),
        )
        // Not known yet: nothing claimed.
        else -> CalendarGlance("Calendar", "Today")
    }
}

@Composable
private fun GlanceRow(g: GlanceItem, platter: FocusPlatter) {
    val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) { TvIcon(g.icon, size = 20.dp) }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(g.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(g.sub, style = MaterialTheme.typography.labelSmall, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (g.unread) Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Palette.accent))
        }
    }
    val click = g.onClick
    if (click == null) Box(Modifier.padding(bottom = 2.dp)) { content() }
    // Its words stay as they are (the theme's text colour) on the glass highlight, the panel's
    // [platter], which glides over from the row the focus left.
    else TvCard(
        onClick = click,
        shape = GlanceRowShape,
        modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
        focusedScale = 1.03f,
        platter = platter,
    ) { content() }
}
