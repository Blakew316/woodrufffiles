package com.woodruff.tvexplorer.ui.screens

import com.woodruff.tvexplorer.ui.motion.TintIcon
import com.woodruff.tvexplorer.ui.components.RowText
import com.woodruff.tvexplorer.ui.components.FocusButton
import com.woodruff.tvexplorer.ui.icons.Sym
import android.content.Context
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.woodruff.tvexplorer.cloud.DriveFile
import com.woodruff.tvexplorer.cloud.EpisodeShows
import com.woodruff.tvexplorer.cloud.FolderCache
import com.woodruff.tvexplorer.cloud.Library
import com.woodruff.tvexplorer.cloud.NewEpisodes
import com.woodruff.tvexplorer.cloud.NewShow
import com.woodruff.tvexplorer.cloud.matchKeyOf
import com.woodruff.tvexplorer.player.MediaRef
import com.woodruff.tvexplorer.player.RecentItem
import com.woodruff.tvexplorer.player.RecentStore
import com.woodruff.tvexplorer.ui.motion.Pivot
import com.woodruff.tvexplorer.ui.motion.PivotScroll
import com.woodruff.tvexplorer.ui.motion.TvMotion
import com.woodruff.tvexplorer.ui.motion.bringWholeIntoView
import com.woodruff.tvexplorer.ui.motion.posterRowState
import com.woodruff.tvexplorer.ui.motion.tryFocus
import com.woodruff.tvexplorer.notify.AppVisibility
import com.woodruff.tvexplorer.ui.theme.Shapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the focus was in each library's rows (row name to title id), to put it back on return. */
private val rowsFocus = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()

/**
 * Movies / TV Shows as a streaming service shows them: a featured title across the top, then rows
 * — Continue watching, Recently added, Top rated, and one per genre. Shown when nothing is filtered;
 * picking a category or a sort switches to the full grid.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryRows(
    files: List<DriveFile>,
    token: String?,
    /** Which library this is, for putting the focus back where it was. */
    placeKey: String,
    /** TV Shows (its folders are shows) rather than Movies. */
    isShows: Boolean,
    /** Whether to take the focus on opening: not while it's in the header (choosing a category). */
    canTakeFocus: () -> Boolean,
    onChoose: (DriveFile) -> Unit,
    /** Play a film straight away (the featured title's Play). */
    onPlay: (DriveFile) -> Unit,
    /**
     * Hold OK (or Menu) on a title: its menu. With the Continue watching item a tile stands for, when it's in
     * that row (its menu can take it off Continue watching).
     */
    onMenu: (DriveFile, RecentItem?) -> Unit = { _, _ -> },
    /** Play/Pause on a title: play it as its menu's first row would (with its Continue watching item, as [onMenu]). */
    onPlayTitle: (DriveFile, RecentItem?) -> Unit = { _, _ -> },
    /** Continue watching tiles being taken off while here (see [RowRemovals]); null: none are. */
    removals: RowRemovals? = null,
    /** The focused title's art, for the backdrop behind the screen. */
    onFocusArt: (String?) -> Unit,
    /**
     * Whether a title has its ✓ (a film kept in its own folder: that film's, once known). Asked by
     * each tile as it composes, so a ✓ changing redraws the tiles (see DriveScreen), not the rows.
     */
    seen: (DriveFile) -> Boolean = { false },
    /**
     * Changes when ✓s or progress may have changed while here (marked from a menu, another TV's, or Continue
     * watching changing on this TV): the bars and ✓s are read again, and Continue watching's row follows.
     */
    marks: State<Int>,
    /** A title taking (true) or losing the focus, banner included: a folder's listing is fetched ahead. */
    onRest: (DriveFile, Boolean) -> Unit = { _, _ -> },
    /**
     * TV shows with new episodes ([com.woodruff.tvexplorer.cloud.DriveViewModel.newEpisodes]): Recently
     * added puts them by when their newest episode came, and their posters say what's new, in blue.
     */
    newShows: Map<String, NewShow> = emptyMap(),
) {
    val context = LocalContext.current
    // Whether to take the focus once the rows are in: decided as the Overview opens. The rows can
    // arrive a few frames later, and by then the window may have put the focus in the header itself
    // (a screen chosen in the side menu gets it after two frames). Read without observing it.
    val takeFocus = remember { Snapshot.withoutReadObservation { canTakeFocus() } }
    // The last key press as it opens: one after it is someone putting the focus where they want it
    // themselves, and the rows arriving after that don't take it from them.
    val keyAtOpen = remember { AppVisibility.lastInput }
    // Every change to Continue watching on this TV since the app started: the rows worked out last time are
    // shown again at once only when nothing's changed since.
    val changes = remember(context) { RecentChanges.of(context) }
    // The progress bars refresh on coming back from the player and when ✓s or Continue watching change.
    // Read by the tiles alone: a change redraws them, not the rows.
    val progress = rememberProgress(marks)
    // The rows, what each Continue watching tile stands for, and the featured titles, worked out on a
    // background thread (sorting a big library into rows held the main thread for frames on opening),
    // what's being watched read there too; again when the listing changes (TMDB's details arriving), the
    // rows shown meanwhile staying put. Coming back to the same listing (from a show's folders, say) with
    // nothing watched since, the rows worked out last time for it show at once, with nothing worked out again.
    val page by produceState(remember { lastOverview[placeKey]?.takeIf { it.isFor(files, changes.value, newShows) }?.page }, files, newShows) {
        if (value != null && lastOverview[placeKey]?.isFor(files, changes.value, newShows) == true) return@produceState
        val day = Library.today()
        value = withContext(Dispatchers.Default) {
            // Counted before it's read: a change while it's read makes the next visit work it out again.
            val seen = changes.value
            // In progress or up next, one per show. Rows below Continue watching keep their titles as worked out
            // here while you're on them; Continue watching itself follows what's being watched (below).
            val recent = RecentStore(context).continueWatching()
            // An episode whose name doesn't say its show ("S01E013_Pilot"): the show it's known to sit
            // under. Names are matched by keys worked out ahead, off the main thread (matchKeyOf).
            EpisodeShows.load(context)
            val shows = EpisodeShows.map.value
            overviewPage(files, recent, shows, ::matchKeyOf, day) { NewEpisodes.addedAt(it, newShows) }
                .also { lastOverview[placeKey] = WorkedOut(files, seen, shows, day, newShows, it) }
        }
    }
    // Shown once both are in, a frame or two after opening, so the tiles come with their bars. The
    // place to restore and the list's position are worked out from these first rows.
    val progressRead by remember { derivedStateOf { progress.value != null } }
    // The title with the focus in a row under Continue watching (the row's name and its id; null: none has it),
    // and the page on show. A page worked out again that would take that title out of its row (a show's new
    // episode just started: worked out again, the show is in Continue watching alone) waits, the page on show
    // staying up, until the focus has moved off it: a title never goes from under the focus.
    val focusedBelow = remember { mutableStateOf<Pair<String, String>?>(null) }
    val onShow = remember { arrayOfNulls<OverviewPage>(1) }
    val worked = page
    val before = onShow[0]
    val waits = worked != null && before != null && worked !== before &&
        takesFocused(worked.rows, Snapshot.withoutReadObservation { focusedBelow.value })
    // Read here only while a page waits, so the rows are composed again as the focus moves: never otherwise.
    if (waits) focusedBelow.value
    val shown = if (waits) before else worked
    onShow[0] = shown
    if (shown == null || !progressRead) return
    // Continue watching as it is now (null: as the page has it), read again whenever ✓s or progress change
    // ([marks]: a ✓ marked, another TV's progress merged in, the player saving where it stopped, the phone's
    // Watch tab): which titles are in it, newest first, and what each tile stands for (a show's episode in
    // progress or up next now: the one rolled on into, or gone on with on another TV).
    var watching by remember { mutableStateOf<ContinueRow?>(null) }
    val continuing = watching ?: ContinueRow(shown.rows.firstOrNull { it.first == CONTINUE_ROW }?.second.orEmpty(), shown.playing)
    val rows = withContinuing(shown.rows, continuing.titles)
    val playing = continuing.playing
    val featured = shown.featured
    // Coming back (from a show's folders, say): the row and title you left from (by name and id: Continue
    // watching can come or go above the other rows while you're here).
    val restore = remember { restoreAt(rows, rowsFocus[placeKey]) }
    val restoreRow = remember { restore?.let { rows[it.first].first } }
    val restoreId = remember { restore?.let { rows[it.first].second[it.second].id } }
    val heroFocus = remember { FocusRequester() }
    val firstTile = remember { FocusRequester() }
    val restoreTile = remember { FocusRequester() }
    val heroRows = if (featured.isNotEmpty()) 1 else 0
    val list = rememberLazyListState(initialFirstVisibleItemIndex = restore?.let { it.first + heroRows } ?: 0)
    val scope = rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // The Continue watching tile with the focus (its title's id), and each one's handle: a tile about to leave the
    // row moves the focus to the nearest that stays first, on its right, else its left; the last one, to the row
    // below (else the banner above). So a tile never goes from under the focus, leaving it on nothing.
    val focusedTile = remember { arrayOfNulls<String>(1) }
    val tileRequesters = remember { HashMap<String, FocusRequester>() }
    val tileRequester = { id: String -> tileRequesters.getOrPut(id) { FocusRequester() } }
    val moveOff = { ids: List<String>, focused: String, stays: (String) -> Boolean ->
        val to = nearestThatStays(ids, focused, stays)
        if (to == null) {
            val moved = listOf(androidx.compose.ui.focus.FocusDirection.Down, androidx.compose.ui.focus.FocusDirection.Up)
                .any { runCatching { focusManager.moveFocus(it) }.getOrDefault(false) }
            if (!moved) heroFocus.tryFocus()
        } else if (!tileRequester(to).tryFocus()) {
            // Scrolled out of the row (not composed): the row's own move brings it in.
            runCatching {
                focusManager.moveFocus(if (ids.indexOf(to) > ids.indexOf(focused)) androidx.compose.ui.focus.FocusDirection.Right else androidx.compose.ui.focus.FocusDirection.Left)
            }
        }
    }
    val latestContinuing by rememberUpdatedState(continuing)
    LaunchedEffect(files) {
        androidx.compose.runtime.snapshotFlow { marks.value }.collectLatest {
            // On the next frame: what's being written now is all in first (one write after the other), and nothing's
            // read while the screen is off it (behind the player it's read as the screen comes back).
            withFrameNanos {}
            val next = withContext(Dispatchers.Default) {
                EpisodeShows.load(context)
                continueRow(files, RecentStore(context).continueWatching(), EpisodeShows.map.value)
            }
            // On the main thread, where the focus moves (whatever the read came back on).
            withContext(Dispatchers.Main.immediate) {
                val now = latestContinuing
                if (next == now) return@withContext
                val gone = removals?.gone.orEmpty()
                val ids = now.titles.map { it.id }.filter { it !in gone }
                val staying = next.titles.mapTo(HashSet()) { it.id }
                val focused = focusedTile[0]
                if (focused != null && focused in ids && focused !in staying) moveOff(ids, focused) { it in staying }
                watching = next
                // Taken off here and now left out of it: no longer hidden (watched again later, it comes back).
                removals?.gone?.retainAll { it in staying }
            }
        }
    }
    // A Continue watching tile taken off from its menu: the focus moves on to its neighbour (on the right, else
    // the left, else the row below or the banner above) before the tile glides out of the row.
    if (removals != null) LaunchedEffect(removals) {
        androidx.compose.runtime.snapshotFlow { removals.pending.toList() }.collect { pending ->
            if (pending.isEmpty()) return@collect
            withFrameNanos {} // the menu's window gone, the focus back in this one
            val focused = focusedTile[0]
            if (focused != null && focused in pending) {
                moveOff(latestContinuing.titles.map { it.id }.filter { it !in removals.gone }, focused) { it !in pending }
            }
            removals.done(pending)
            // Already left out of Continue watching as read: nothing left to hide.
            val listed = latestContinuing.titles.mapTo(HashSet()) { it.id }
            removals.gone.retainAll { it in listed }
        }
    }
    // A featured folder being looked in for its film: OK pressed again meanwhile doesn't play it twice.
    var findingFilm by remember { mutableStateOf<Job?>(null) }
    // Each row's scroll position, kept while it's off screen.
    val rowStates = remember { HashMap<String, LazyListState>() }
    // Back from far down the rows, or from along a row, goes to the top first (browsing-motion §3.3).
    val rowsBack = rememberRowsBack()
    RowsBackToTop(rowsBack, list, rowStates, rows.firstOrNull()?.first, banner = if (featured.isNotEmpty()) heroFocus else null)
    // The column follows the focus as the app's lists do (keeping it clear of the edges), but only as
    // far as it can scroll: back up on the banner, the one scroll comes to rest at the top rather
    // than aiming past it and stopping dead there. The banner shows whole or not at all (see
    // [bannerWholeOrGone]). The rows set their own (PivotScroll, below).
    val appScroll = LocalBringIntoViewSpec.current
    val columnScroll = remember(appScroll, list, heroRows) { WithinEnds(appScroll, list, banner = heroRows == 1) }
    // Under a banner and a single row (a small library), the list is too short to scroll that row up to
    // the header: a screen's height of room under it lets the banner go wholly out of sight there too.
    val roomBelow = if (heroRows == 1 && rows.size == 1) LocalConfiguration.current.screenHeightDp.dp else 56.dp
    CompositionLocalProvider(LocalBringIntoViewSpec provides columnScroll) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(top = 8.dp, bottom = roomBelow),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize().onFocusChanged { rowsBack.held.value = it.hasFocus },
        ) {
            if (featured.isNotEmpty()) item(key = "hero", contentType = "hero") {
                // Focus on the featured title shows all of it, never half of it tucked under the header:
                // in the one scroll the focus makes (the banner asks to be shown whole), not a second
                // scroll to the top after it.
                Box(Modifier.bringWholeIntoView().onFocusChanged {
                    if (it.hasFocus) { rowsFocus.remove(placeKey); rowsBack.row.value = null }
                    else findingFilm?.cancel() // moved on before its film was found: it doesn't start later
                }) {
                    HeroCarousel(
                        featured, token, isShows, heroFocus, onRest = onRest,
                        onPlay = { f ->
                            if (!f.isFolder) onPlay(f)
                            else if (isShows) onChoose(f)
                            // A film kept in its own folder (Plex style): play it, as its title page
                            // does; that page instead when the folder has no video or can't be listed.
                            else if (findingFilm?.isActive != true) findingFilm = scope.launch {
                                val film = filmIn(context, token, f)
                                if (film != null) onPlay(film) else onChoose(f)
                            }
                        },
                        onDetails = onChoose,
                        // It moves on only while it's wholly on screen: the list at its very top.
                        inView = { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 },
                        onShowing = { f -> onFocusArt(posterArt(f)) },
                        onMenu = { onMenu(it, null) },
                    )
                }
            }
            rows.forEachIndexed { r, (title, all) ->
                // Continue watching less the tiles taken off while here and not yet left out of it as read.
                val items = if (removals == null || title != CONTINUE_ROW) all else all.filter { it.id !in removals.gone }
                if (items.isEmpty()) return@forEachIndexed
                item(key = "row:$title", contentType = "row") {
                    // The row's whole visible width is composed ahead when the column prefetches it. Back
                    // in a row: the title left from shows first, where the focus rests in a row (below),
                    // so it takes the focus without the row moving at all.
                    val rowState = rowStates.getOrPut(title) {
                        posterRowState(firstVisibleItemIndex = if (restore != null && title == restoreRow) restore.second else 0)
                    }
                    // The focused poster rests at the row's leading edge, in line with its title and the
                    // first poster, as in the Apple TV app: each step along glides the whole row instead
                    // of walking the focus to the far edge first (and the row eases into its end).
                    PivotScroll(rowState, Pivot(offset = 18.dp), TvMotion.PosterRowGlide) {
                        Column {
                            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 18.dp, bottom = 2.dp))
                            LazyRow(
                                state = rowState,
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(26.dp),
                            ) {
                                itemsIndexed(items, key = { _, f -> f.id }) { c, f ->
                                    val key = MediaRef.Drive(f.id).key
                                    val continuingTile = title == CONTINUE_ROW
                                    // In Continue watching: what the tile stands for — its progress, or what's next. (A
                                    // title started since the rows were worked out is in another row too: plain there.)
                                    val now = if (continuingTile) playing[f.id] else null
                                    // Elsewhere, a show with new episodes says what's new ("New · S3 E2"), in blue.
                                    val news = if (now == null) newShows[f.id]?.takeIf { it.announced }?.caption else null
                                    val requester = when {
                                        title == restoreRow && f.id == restoreId -> restoreTile
                                        r == 0 && c == 0 -> firstTile
                                        else -> null
                                    }
                                    PosterTile(
                                        f, token, onClick = { onChoose(f) }, onLongClick = { onMenu(f, now) },
                                        // A tile taken off Continue watching glides out, the rest gliding along (no fades).
                                        modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null).width(150.dp)
                                            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                                            // Each row's first poster: where Back along the row puts the focus.
                                            .then(if (c == 0) Modifier.focusRequester(rowsBack.start(title)) else Modifier)
                                            .then(if (continuingTile) Modifier.focusRequester(tileRequester(f.id)) else Modifier)
                                            .onFocusChanged {
                                                if (it.isFocused) {
                                                    rowsFocus[placeKey] = title to f.id
                                                    onFocusArt(posterArt(f))
                                                }
                                                if (continuingTile) {
                                                    if (it.isFocused) focusedTile[0] = f.id else if (focusedTile[0] == f.id) focusedTile[0] = null
                                                } else {
                                                    val at = title to f.id
                                                    if (it.isFocused) focusedBelow.value = at else if (focusedBelow.value == at) focusedBelow.value = null
                                                }
                                                rowsBack.focused(title, it.isFocused)
                                                onRest(f, it.isFocused)
                                            },
                                        label = Library.label(f),
                                        // Both read here, in the tile: a ✓ or a bar changing redraws the tiles alone.
                                        progress = if (now?.upNext == true) null else progress.value?.get(now?.key ?: key),
                                        watched = seen(f),
                                        caption = now?.takeIf { it.upNext }?.let { upNextCaption(it.title) } ?: news,
                                        captionColor = if (news != null) ArtAccent else CaptionWhite,
                                        onPlay = { onPlayTitle(f, now) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        if (!takeFocus) return@LaunchedEffect
        val target = when {
            restore != null -> restoreTile
            featured.isNotEmpty() -> heroFocus
            else -> firstTile
        }
        // Tried on each of the next frames until it's composed and takes it, unless someone has pressed a key
        // since the rows opened: the focus is theirs then, wherever it went.
        repeat(10) {
            withFrameNanos {}
            if (AppVisibility.lastInput != keyAtOpen || target.tryFocus()) return@LaunchedEffect
        }
    }
}

/**
 * [spec] (the app's way of following the focus) for [list], but never past the list's ends: a
 * distance it can't scroll stopped the animation dead where the list ran out (as PivotScroll's
 * lists, it now eases into the end instead). With a [banner] (the list's first item), the banner
 * shows whole or not at all ([bannerWholeOrGone]).
 */
@OptIn(ExperimentalFoundationApi::class)
private class WithinEnds(private val spec: BringIntoViewSpec, private val list: LazyListState, private val banner: Boolean) : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> get() = spec.scrollAnimationSpec

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val info = list.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull()
        val forward = when {
            last == null -> 0f
            last.index < info.totalItemsCount - 1 -> Float.POSITIVE_INFINITY
            else -> (last.offset + last.size + info.afterContentPadding - info.viewportEndOffset).toFloat().coerceAtLeast(0f)
        }
        val backward = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else Float.POSITIVE_INFINITY
        var wanted = spec.calculateScrollDistance(offset, size, containerSize)
        // The first row, while it's laid out (the list is near its top): where it starts in the viewport,
        // and how far the list scrolls to take it to the top, just under the header.
        val rows = if (banner) info.visibleItemsInfo.firstOrNull { it.index == 1 } else null
        if (rows != null) {
            val rowsTop = (rows.offset - info.viewportStartOffset).toFloat()
            wanted = bannerWholeOrGone(wanted, fromBanner = offset + size <= rowsTop, toRows = rows.offset.toFloat())
        }
        return wanted.coerceIn(-backward, forward)
    }
}

/**
 * How far the Overview scrolls for a request that the app's rule answers with [wanted], so that the banner
 * (its first item) shows whole or not at all, never as a strip of buttons under the header: a request from
 * the rows ([fromBanner] false) never leaves the list resting above [toRows], the scroll that takes the first
 * row to the top (a step down from the banner carries on until the banner is gone; a step back up to the first
 * row stops there rather than bringing part of the banner back). The banner's own request (it asks to show
 * all of itself) is left as it is. Pure, so it's unit tested.
 */
internal fun bannerWholeOrGone(wanted: Float, fromBanner: Boolean, toRows: Float): Float =
    if (fromBanner) wanted else maxOf(wanted, toRows)

/** The Overview last worked out for each library (by its place), and what it was worked out from. */
private val lastOverview = java.util.concurrent.ConcurrentHashMap<String, WorkedOut>()

private class WorkedOut(
    val files: List<DriveFile>,
    /** [RecentChanges]' count when what's being watched was read for it. */
    val changes: Int,
    val shows: Map<String, String>, val day: Long,
    val news: Map<String, NewShow>, val page: OverviewPage,
) {
    /**
     * Whether it's what [overviewPage] would give now: the same listing, new episodes and day, with nothing
     * watched since ([changes]: Continue watching hasn't changed on this TV since it was read).
     */
    fun isFor(files: List<DriveFile>, changes: Int, news: Map<String, NewShow>): Boolean =
        this.files === files && this.changes == changes && shows === EpisodeShows.map.value && this.news == news && day == Library.today()
}

/** The Overview's Continue watching row: its [titles], newest first, and what each stands for, by title id ([playing]). */
internal data class ContinueRow(val titles: List<DriveFile>, val playing: Map<String, RecentItem>)

/** Continue watching's row in [files] for [recent] (newest first), found as [overviewPage] finds it ([shows]: media key to entry). */
internal fun continueRow(files: List<DriveFile>, recent: List<RecentItem>, shows: Map<String, String>): ContinueRow {
    val watching = Library.continuing(files, recent, shows, ::matchKeyOf).take(20)
    return ContinueRow(watching.map { it.first }, watching.associate { (f, r) -> f.id to r })
}

/**
 * The Overview's [rows] with Continue watching as [watching] has it now: in place of the one the rows were worked
 * out with, at the top when there wasn't one, gone when nothing's in progress. The other rows keep their titles
 * (a title just started elsewhere isn't taken out of them from under the focus).
 */
internal fun withContinuing(rows: List<Pair<String, List<DriveFile>>>, watching: List<DriveFile>): List<Pair<String, List<DriveFile>>> {
    val rest = rows.filter { it.first != CONTINUE_ROW }
    return if (watching.isEmpty()) rest else listOf(CONTINUE_ROW to watching) + rest
}

/** The Overview as it shows: its rows, what each Continue watching tile stands for, and the featured titles. */
internal class OverviewPage(
    val rows: List<Pair<String, List<DriveFile>>>,
    /** Continue watching's tiles by title id: the film itself, or the show's episode in progress or up next. */
    val playing: Map<String, RecentItem>,
    val featured: List<DriveFile>,
)

/**
 * The Overview of [files]: Continue watching (what's in [recent], newest first, found in the library
 * as [Library.continuing] finds it; up to 20), then Recently added (newest first by [addedAt]: a show
 * with new episodes by its newest one), Top rated and the genres; and the five featured titles of
 * [day]. Pure, so it can run on a background thread (and is unit tested).
 */
internal fun overviewPage(
    files: List<DriveFile>, recent: List<RecentItem>, shows: Map<String, String>, matchKey: (String) -> String, day: Long,
    addedAt: (DriveFile) -> Long = { it.added },
): OverviewPage {
    val watching = Library.continuing(files, recent, shows, matchKey).take(20)
    return OverviewPage(
        Library.overview(files, watching.map { it.first }, addedAt),
        watching.associate { (f, r) -> f.id to r },
        Library.featured(files, day),
    )
}

/**
 * Where the focus goes back to in [rows], as (row, title) indexes: [saved] is the row's name and the
 * title's id as last focused. Null when there's none, or that row or title is gone.
 */
internal fun restoreAt(rows: List<Pair<String, List<DriveFile>>>, saved: Pair<String, String>?): Pair<Int, Int>? {
    val (row, id) = saved ?: return null
    val r = rows.indexOfFirst { it.first == row }
    val c = rows.getOrNull(r)?.second?.indexOfFirst { it.id == id } ?: -1
    return if (r >= 0 && c >= 0) r to c else null
}

/**
 * Whether [rows], worked out again, would take the title with the focus out of its row: [focused] is the row's
 * name and the title's id (null when the focus is on none under Continue watching), and that row or title is
 * gone from them. They wait then, until the focus has moved off it. Pure, so it's unit tested.
 */
internal fun takesFocused(rows: List<Pair<String, List<DriveFile>>>, focused: Pair<String, String>?): Boolean =
    focused != null && restoreAt(rows, focused) == null

/**
 * The film kept in [folder], picked as its title page picks it ([folderFilm]); null for a collection
 * or a film in parts, when there's no video, or when the folder can't be listed. Its listing as
 * last seen when there is one (fetched ahead while the banner had the focus), else listed now.
 */
private suspend fun filmIn(context: Context, token: String?, folder: DriveFile): DriveFile? =
    (FolderCache.inMemory(folder.id) ?: withContext(Dispatchers.IO) { FolderCache.peek(context, folder.id) } ?: FolderCache.list(context, token, folder))
        ?.let(::folderFilm)

/**
 * The banner's picture of [f] — its wide art, else its poster — at the size the banner shows it;
 * null when there's none it may show (Drive-hosted art needs the token, which only Google gets).
 */
private fun heroRequest(context: Context, f: DriveFile, token: String?): ImageRequest? {
    // A Drive poster image comes at a tile's size: the banner asks for it at a wide picture's.
    val art = Library.info(f).backdrop ?: posterArt(f)?.let(com.woodruff.tvexplorer.cloud.DriveApi::wide) ?: return null
    if (token == null && isGoogle(art)) return null
    return ImageRequest.Builder(context).data(art)
        .apply { if (isGoogle(art) && token != null) addHeader("Authorization", "Bearer $token") }
        .size(1280, 720).build()
}

/**
 * The featured titles, Apple TV style: one at a time across the top — its wide art in a rounded
 * frame, name, year and genres, synopsis — gliding to the next after 12 calm seconds, with dots for
 * where it is among them. Only the picture and words cross-fade (each faded as it's drawn, see
 * [FadeBetween]); the shade over the picture stays put, and the Play and Details buttons stay put
 * (and keep the focus) and always act on the title showing.
 */
@Composable
private fun HeroCarousel(
    items: List<DriveFile>, token: String?, isShows: Boolean, focus: FocusRequester,
    /** The title showing taking (true) or losing the focus with the banner: a folder's listing is fetched ahead. */
    onRest: (DriveFile, Boolean) -> Unit,
    onPlay: (DriveFile) -> Unit, onDetails: (DriveFile) -> Unit,
    /** Whether the banner is wholly on screen (the list at its very top). Read as it changes, never while composing. */
    inView: () -> Boolean = { true },
    /** The title showing while the banner has the focus, once its fade is done: the backdrop follows it. */
    onShowing: (DriveFile) -> Unit = {},
    /** Hold OK (or Menu) on either button: the title menu for the title showing. */
    onMenu: (DriveFile) -> Unit = {},
) {
    val context = LocalContext.current
    var index by remember(items) { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    val latestToken by rememberUpdatedState(token)
    val latestInView by rememberUpdatedState(inView)
    // Paused while a title's page, a menu or the filters cover it (they take the window's focus):
    // unseen, it went on loading and cross-fading art behind them.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(items, windowFocused) {
        if (!windowFocused || items.size < 2) return@LaunchedEffect
        // The next title comes 12 s after the latest of: its last move, the last key pressed, and the
        // banner coming back fully into view (browsing-motion §3.2). So it never changes while keys
        // come, never while it's even partly scrolled away, and a press can't land on a title that
        // has just appeared. Starting (or coming back from a page over it) counts as a move.
        val settle = com.woodruff.tvexplorer.ui.motion.BrowseSettle
        val keys = com.woodruff.tvexplorer.ui.motion.KeyClock()
        var moved = settle.uptime()
        // When it last came wholly into view; null while it's even partly scrolled away.
        var inViewSince: Long? = moved
        var fetched = -1
        launch {
            androidx.compose.runtime.snapshotFlow { latestInView() }.collect { whole -> inViewSince = if (whole) settle.uptime() else null }
        }
        while (true) {
            val next = (index + 1) % items.size
            when (val step = settle.bannerStep(settle.uptime(), moved, keys.lastKey(), inViewSince, fetched = fetched == next)) {
                com.woodruff.tvexplorer.ui.motion.BannerStep.Hidden -> {
                    androidx.compose.runtime.snapshotFlow { latestInView() }.first { it }
                    inViewSince = settle.uptime()
                }
                // Each wait ends where a key pressed meanwhile is seen, and the time worked out again.
                is com.woodruff.tvexplorer.ui.motion.BannerStep.Wait -> kotlinx.coroutines.delay(step.ms)
                // The next title's picture, fetched a couple of seconds ahead, so it fades in whole.
                com.woodruff.tvexplorer.ui.motion.BannerStep.Fetch -> {
                    heroRequest(context, items[next], latestToken)?.let { coil.Coil.imageLoader(context).enqueue(it) }
                    fetched = next
                }
                com.woodruff.tvexplorer.ui.motion.BannerStep.Advance -> {
                    index = next
                    moved = settle.uptime()
                }
            }
        }
    }
    val current = items[index.coerceIn(0, items.lastIndex)]
    // The title showing while the banner has the focus: a folder's listing is fetched ahead, so its
    // Play finds the film at once (and its page opens complete).
    DisposableEffect(current, focused) {
        if (focused) onRest(current, true)
        onDispose { if (focused) onRest(current, false) }
    }
    // ...and the backdrop behind the screen follows it, after the banner's own fade (two big fades
    // at once are a lot for a TV's graphics chip). It waits for browsing to settle too.
    LaunchedEffect(current, focused) {
        if (!focused) return@LaunchedEffect
        kotlinx.coroutines.delay(HERO_FADE_MS.toLong())
        onShowing(current)
    }
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(300.dp).clip(RoundedCornerShape(28.dp)).background(Color.Black)
            .onFocusChanged { focused = it.hasFocus },
    ) {
        val fade = remember { androidx.compose.animation.core.tween<Float>(700, easing = androidx.compose.animation.core.FastOutSlowInEasing) }
        FadeBetween(current, fade, label = "featured") { f ->
            val painter = LocalPosterPainter.current
            if (painter != null) {
                // The gallery: its sample art, drawn at once.
                (Library.info(f).backdrop ?: posterArt(f))?.let(painter)?.let {
                    androidx.compose.foundation.Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            } else {
                // The same request as the one fetched ahead, so it's a memory-cache hit.
                val request = remember(f, token) { heroRequest(context, f, token) }
                if (request != null) {
                    AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }
        // The same shade under every title's words: drawn once, outside the fades.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.85f), 0.6f to Color.Black.copy(alpha = 0.25f), 1f to Color.Transparent)))
        FadeBetween(current, fade, label = "featured words") { f ->
            val info = remember(f) { Library.info(f) }
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(0.55f).padding(start = 36.dp, bottom = 92.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(info.title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = listOfNotNull(info.year?.toString(), info.genres.take(2).joinToString(", ").ifBlank { null }, info.rating?.let { "★ %.1f".format(it) })
                    if (meta.isNotEmpty()) Text(meta.joinToString("  ·  "), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyLarge)
                    info.overview?.let { Text(it, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomStart).padding(start = 36.dp, bottom = 28.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            // Play/Pause on either is the banner's Play.
            HeroButton(
                Sym.PlayArrow, if (current.isFolder && isShows) "Episodes" else "Play",
                Modifier.focusRequester(focus).playPauseKey { onPlay(current) }, onLongClick = { onMenu(current) },
            ) { onPlay(current) }
            HeroButton(Sym.Info, "Details", Modifier.playPauseKey { onPlay(current) }, onLongClick = { onMenu(current) }) { onDetails(current) }
        }
        if (items.size > 1) Row(
            Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.indices.forEach { i ->
                Box(
                    Modifier.size(if (i == index) 10.dp else 8.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(Color.White.copy(alpha = if (i == index) 1f else 0.35f)),
                )
            }
        }
    }
}

/** How long the banner's picture and words cross-fade (its `fade`, DESIGN.md §4.2). */
private const val HERO_FADE_MS = 700

@Composable
private fun HeroButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    FocusButton(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = Shapes.pill,
        color = Color.White.copy(alpha = 0.22f), focusedColor = Color.White,
        content = Color.White, focusedContent = Color(0xFF0B1220),
        modifier = modifier,
        focusedScale = 1.06f,
    ) { tint ->
        Row(Modifier.padding(horizontal = 22.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            TintIcon(icon, tint.color, size = 22.dp)
            RowText(label, tint.color, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The Overview's first row's name, which [RowRemovals] can take tiles off. */
internal const val CONTINUE_ROW = "Continue watching"

/**
 * Continue watching tiles taken off from their menu while the Overview is up: a tile removed on purpose glides
 * out at once, before it's written, the focus moving to its neighbour first (title-access §4.2), and stays
 * hidden until Continue watching is read again without it. One per library visit, made by the screen.
 */
@androidx.compose.runtime.Stable
internal class RowRemovals {
    /** Titles (their ids) waiting for the focus to move off them before they go. */
    internal val pending = androidx.compose.runtime.mutableStateListOf<String>()

    /** Titles taken off Continue watching. */
    val gone = androidx.compose.runtime.mutableStateListOf<String>()

    /** Takes [id]'s tile off the row (once the focus has moved off it, if it was on it). */
    fun remove(id: String) {
        if (id !in gone && id !in pending) pending += id
    }

    internal fun done(ids: List<String>) {
        pending.removeAll(ids)
        gone.addAll(ids.filter { it !in gone })
    }
}
