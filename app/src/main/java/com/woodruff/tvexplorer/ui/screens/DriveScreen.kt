package com.woodruff.tvexplorer.ui.screens

import com.woodruff.tvexplorer.ui.icons.Sym
import android.content.Context
import androidx.compose.foundation.layout.height
import com.woodruff.tvexplorer.ui.theme.ambientBackdrop
import com.woodruff.tvexplorer.ui.theme.Shapes
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.LinearEasing
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.painter.BrushPainter
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.woodruff.tvexplorer.cloud.DriveApi
import com.woodruff.tvexplorer.cloud.DriveFile
import com.woodruff.tvexplorer.cloud.DrivePlace
import com.woodruff.tvexplorer.cloud.DriveState
import com.woodruff.tvexplorer.cloud.DriveViewModel
import com.woodruff.tvexplorer.notify.AppVisibility
import com.woodruff.tvexplorer.cloud.EpisodeShows
import com.woodruff.tvexplorer.cloud.FamilySync
import com.woodruff.tvexplorer.cloud.FolderCache
import com.woodruff.tvexplorer.cloud.Library
import com.woodruff.tvexplorer.cloud.LibrarySort
import com.woodruff.tvexplorer.cloud.NewEpisodes
import com.woodruff.tvexplorer.cloud.matchKeyOf
import com.woodruff.tvexplorer.ui.components.TextInputDialog
import com.woodruff.tvexplorer.cloud.SignInStep
import com.woodruff.tvexplorer.data.FileKind
import com.woodruff.tvexplorer.player.ImageViewerActivity
import com.woodruff.tvexplorer.player.MediaRef
import com.woodruff.tvexplorer.player.PlayerActivity
import com.woodruff.tvexplorer.player.RecentItem
import com.woodruff.tvexplorer.player.RecentStore
import com.woodruff.tvexplorer.player.Watched
import com.woodruff.tvexplorer.ui.MainViewModel
import com.woodruff.tvexplorer.ui.Screen
import com.woodruff.tvexplorer.ui.components.ActionMenu
import com.woodruff.tvexplorer.ui.components.ConfirmDialog
import com.woodruff.tvexplorer.ui.components.MenuAction
import com.woodruff.tvexplorer.ui.components.ToolButton
import com.woodruff.tvexplorer.R
import com.woodruff.tvexplorer.ui.components.FileGlyph
import com.woodruff.tvexplorer.ui.components.TvIcon
import com.woodruff.tvexplorer.ui.components.icon
import com.woodruff.tvexplorer.ui.motion.FocusMotionState
import com.woodruff.tvexplorer.ui.motion.Pivot
import com.woodruff.tvexplorer.ui.motion.PivotScroll
import com.woodruff.tvexplorer.ui.motion.TvCard
import com.woodruff.tvexplorer.ui.motion.TvMotion
import com.woodruff.tvexplorer.ui.motion.DialogWindowMotion
import com.woodruff.tvexplorer.ui.motion.WindowMotion
import com.woodruff.tvexplorer.ui.motion.dpadGate
import com.woodruff.tvexplorer.ui.motion.rememberFocusMotionState
import com.woodruff.tvexplorer.ui.motion.tvFocusMotion
import com.woodruff.tvexplorer.ui.theme.Palette
import com.woodruff.tvexplorer.util.Format

@Composable
fun DriveScreen(vm: MainViewModel, drive: DriveViewModel) {
    // Without the download progress and messages (AppRoot shows those): a download's progress,
    // every 150 ms, no longer recomposes this screen and its posters.
    val state by drive.screen.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var menuFor by remember { mutableStateOf<DriveFile?>(null) }
    // Back goes up a folder; at a library's top it brings up the sidebar, as on Apple TV. On the sign-in page
    // too: the folder it took over is kept for after signing in, not gone up through unseen.
    val openSidebar = com.woodruff.tvexplorer.ui.LocalOpenSidebar.current
    BackHandler { if (!state.connected || !drive.back()) openSidebar() }

    // Load files, or start the phone sign-in server; stop that server when leaving the screen.
    DisposableEffect(Unit) {
        drive.start()
        onDispose { drive.stop() }
    }
    // An offline listing retries only while it's on show: not behind the player or another app.
    androidx.lifecycle.compose.LifecycleStartEffect(Unit) {
        drive.showing(true)
        onStopOrDispose { drive.showing(false) }
    }
    // Google's access tokens last an hour: keep the screen's current (its art, a show's episodes),
    // on coming back from the player and while the screen stays open. And what the other TVs
    // watched, as Home does: a TV woken into Movies or TV Shows used to offer last week's spot.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { drive.refreshToken(); FamilySync.pullSoon(context) }
    // Only while it's on show: not behind the player or another app, nor all night with Woodruff
    // kept in the background (Back at Home keeps it, on Android 9–11 too).
    val screenLife = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(screenLife) {
        screenLife.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                kotlinx.coroutines.delay(5 * 60_000L)
                drive.refreshToken()
            }
        }
    }
    // What the other TVs watch shows here while the screen stays up, not only when it opens.
    PullWhileShown()

    if (!state.connected) {
        // Asked first, as Settings asks before it removes the keys: the focus comes into this page on its one button,
        // and a single OK there removed the keys and every Google sign-in on this TV. Kept with the page: it goes
        // when the page does (signed in from the phone meanwhile).
        var resetting by remember { mutableStateOf(false) }
        ConnectPanel(state, onReset = { resetting = true }, onKeys = { openSettingsAt(vm, SettingsAt.KEYS) })
        if (resetting) ConfirmDialog(
            "Use a different Google Cloud client?", "Signs out and deletes the saved Client ID and secret from this TV.", "Remove",
            onConfirm = { drive.resetSetup() }, onDismiss = { resetting = false },
        )
        return
    }

    // Offline over a saved library: said at the search field's end; with nothing saved (or keys
    // Google refuses), a calm page in place of the posters.
    val hasFiles = state.files.isNotEmpty()
    val page = libraryPage(state.status, hasFiles)
    // A page appearing takes the focus from the header the screen started on, before anyone pressed a
    // key, or when what had the focus under the header has just gone with the posters; never from the
    // side menu, or from someone choosing in the header.
    val enteredAt = remember { System.currentTimeMillis() }
    val screenFocused = remember { mutableStateOf(false) }
    val contentFocus = remember { ContentFocus() }

    val filter = state.filter
    // Read once here and handed down: the tiles don't read the screen's state themselves, so a
    // change to it recomposes them only when what they show changed.
    val token = state.token
    val library = state.library
    val filterable = state.filterable
    // Movies, where a folder is a film kept in it (in TV Shows, a show or a season).
    val films = state.stack.firstOrNull() == DrivePlace.Movies
    // Mark as watched / unwatched (Watched can't be observed) and another TV's ✓s and progress
    // merged in: either way the posters' ✓s and progress bars are read again — by the tiles, which
    // read this count as they compose, so a ✓ redraws them and not the grid or the rows around them.
    val marks = remember { mutableIntStateOf(0) }
    val synced = FamilySync.updates.collectAsStateWithLifecycle()
    // A title page closing: ✓s may have been marked on it, or a film found in its folder there.
    val pagesClosed = TitlePages.closed.collectAsStateWithLifecycle()
    // Continue watching changing on this TV: above all the player saving where it stopped, or finishing a film (its
    // ✓), which it does as it closes, a moment after this screen is back on show; and the phone's Watch tab.
    val recentChanged = RecentChanges.of(context).collectAsStateWithLifecycle()
    val marked = remember { derivedStateOf { marks.intValue + synced.value + pagesClosed.value + recentChanged.value } }
    // The TV shows with new episodes: their posters say so ("New · S3 E2"), Recently added puts them
    // first, and OK opens their page at the first new one.
    val newShows by drive.newEpisodes.collectAsStateWithLifecycle()
    val latestNews by rememberUpdatedState(newShows)
    // ✓s marked here (or on a page, or on another TV) can make an episode no longer new.
    LaunchedEffect(Unit) { snapshotFlow { marked.value }.drop(1).collect { drive.recheckNew() } }
    // Reads [marked] as well: a tile asking while it composes is composed again when a ✓ changes.
    val seen: (DriveFile) -> Boolean = remember(films) { { f: DriveFile -> marked.value; posterWatched(context, f, films) } }
    // Movies / TV Shows top level: filtered and sorted, on a background thread; everywhere else (and
    // the Overview, whose rows are worked out on their own) as Drive lists it. Null only while a
    // listing's first sort is worked out. A show with new episodes counts as added when its newest
    // new episode was (Recently added).
    val news = newShows
    // What Unwatched leaves out, kept as each title was first asked while this list stays up (by its id). The
    // list is sorted again when the new episodes change or the listing is refreshed: asked afresh then, a title
    // started meanwhile went from under the focus. Chosen again, or opened again, it starts empty.
    val leftOut = remember(state.place, filter) { java.util.concurrent.ConcurrentHashMap<String, Boolean>() }
    val shown = rememberShown(state.files, state.place.toString(), sorting = filterable && !filter.overview, inputs = Triple(filter, films, news), fresh = filter.unwatched) { files ->
        // As watched when it was chosen: a ✓ marked meanwhile doesn't pull a title (and the focus) away.
        if (filter.unwatched) Library.apply(files, filter, asFirstAsked(leftOut, watchedFor(context, files, films))) { NewEpisodes.addedAt(it, news) }
        else Library.apply(files, filter) { NewEpisodes.addedAt(it, news) }
    }
    // For the handlers below, which read it when they run: they stay the same lambdas when it
    // changes, so the tiles holding them aren't recomposed for it.
    val latestShown by rememberUpdatedState(shown.orEmpty())
    // A film in Movies / TV Shows plays on its own: no rolling on into the next title (and the
    // queue is never cut short of the one chosen). In a folder, the media around it queue up after it.
    val openNow: (DriveFile) -> Unit = { f ->
        // An episode opened inside a show's folders: remember the show for the ones queued with it.
        val showFolder = (state.stack.getOrNull(1) as? DrivePlace.Folder)?.takeIf { state.stack.firstOrNull() == DrivePlace.TvShows }
        if (showFolder != null && f.kind == FileKind.VIDEO) {
            com.woodruff.tvexplorer.cloud.EpisodeShows.remember(context, latestShown.filter { it.kind == FileKind.VIDEO }.associate { MediaRef.Drive(it.id).key to showFolder.id })
        }
        openDriveFile(context, f, if (state.filterable) listOf(f) else latestShown, drive::open, onOther = { menuFor = it })
    }
    // Videos and music start where anyone in the family last stopped (see rememberResume); folders
    // and pictures open at once.
    val resume = rememberResume()
    val onOpen: (DriveFile) -> Unit = { f -> if (f.kind == FileKind.VIDEO || f.kind == FileKind.AUDIO) resume { openNow(f) } else openNow(f) }

    var moreOpen by remember { mutableStateOf(false) }
    // In the Filter panel at a library's top; the More menu in a show's folders. Made once: a new
    // list on every recomposition recomposed the header with it.
    val driveActions = remember(drive) {
        listOf(
            MenuAction("Refresh", Sym.Refresh, run = drive::refresh),
            MenuAction("My Drive", Sym.AddToDrive) { drive.openRoot(DrivePlace.MyDrive) },
            MenuAction("All videos", Sym.Movie) { drive.openRoot(DrivePlace.Videos()) },
            MenuAction("Shared with me", Sym.FolderShared) { drive.openRoot(DrivePlace.SharedWithMe) },
            MenuAction("Sign out of Google Drive", Sym.Logout, destructive = true, run = drive::signOut),
        )
    }
    // A title's page (Movies / TV Shows top level): choosing a poster opens it first, as on Apple TV. A
    // show with new episodes opens at the first of them.
    val choose: (DriveFile) -> Unit = { f ->
        if (state.filterable) TitlePages.open(state.stack.first(), f, latestNews[f.id]?.takeIf { it.announced }?.first?.id) else onOpen(f)
    }
    // A title's menu (hold OK or Menu on a poster, the banner, a Continue watching tile), the same as anywhere
    // else; its first row is what Play/Pause on the title does. Raw Drive folders keep the file menu below.
    var titleMenu by remember { mutableStateOf<MenuFor?>(null) }
    // Continue watching tiles taken off from their menu while the Overview is up (a new set per library).
    val removals = remember(state.place) { RowRemovals() }
    val run = rememberTitleRun(
        drive, changed = { marks.intValue++ },
        removing = { _, entry -> entry?.let { removals.remove(it.id) } },
    )
    val menuOf: (DriveFile, RecentItem?) -> MenuFor = { f, tile ->
        MenuFor(state.stack.first(), f, if (tile != null) MenuPlace.CONTINUE_ROW else MenuPlace.LIBRARY, tile)
    }
    // The focused poster's art, for the backdrop.
    // Held as a State and read only inside the backdrop: moving between posters then redraws the
    // backdrop alone, not the whole screen and grid.
    val focusedArt = remember(state.place) { mutableStateOf<String?>(null) }
    // Whether the focus is in the header (choosing a category): the posters or rows that the choice
    // brings up then don't take it. Read only when they open, so no redraws when it changes.
    val headerFocused = remember { mutableStateOf(false) }
    // The folder (a show, a film kept in its own folder) the focus rests on at a library's top: after
    // half a second its listing is fetched — just the listing — so its title page, or the banner's
    // Play, has it at once. Moving on cancels it.
    val restingOn = remember(state.place) { mutableStateOf<DriveFile?>(null) }
    val rest: (DriveFile, Boolean) -> Unit = { f, focused ->
        if (focused) restingOn.value = f.takeIf { it.isFolder }
        else if (restingOn.value?.id == f.id) restingOn.value = null
    }
    LaunchedEffect(state.place) {
        androidx.compose.runtime.snapshotFlow { restingOn.value }.collectLatest { f ->
            if (f == null || FolderCache.inMemory(f.id) != null) return@collectLatest
            kotlinx.coroutines.delay(500)
            // Listed before (saved on disk): that copy will do, the title page refreshes it.
            val listed = withContext(Dispatchers.IO) { FolderCache.peek(context, f.id) }
                ?: FolderCache.list(context, state.token, f) ?: return@collectLatest
            // A film watched before: now that it's known, its folder's poster shows the ✓.
            val film = if (films) folderFilm(listed) else null
            if (film != null && Watched.isWatched(context, MediaRef.Drive(film.id).key)) marks.intValue++
        }
    }
    // Mark as watched (as finishing it does: the ✓, and off Continue watching), or unwatched again.
    // Both reach the family's other TVs too. Written off the main thread (a few thousand ✓s and Continue watching
    // are rewritten as JSON), done even if the screen closes meanwhile; then the tiles read them again.
    val marking = androidx.compose.runtime.rememberCoroutineScope()
    val markWatched: (String, Boolean) -> Unit = { key, watched ->
        marking.launch {
            withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                if (watched) { RecentStore(context).remove(key); Watched.mark(context, key) } else Watched.unmark(context, key)
            }
            marks.intValue++
        }
    }
    // A page in place of the posters sits on the calm backdrop: no poster behind its words.
    LaunchedEffect(page != null) { if (page != null) focusedArt.value = null }
    if (library) PosterBackdrop(focusedArt, token)
    Column(Modifier.fillMaxSize().onFocusChanged { screenFocused.value = it.hasFocus }.padding(start = 40.dp, end = 40.dp, top = if (library) 18.dp else 32.dp)) {
        if (library) {
            // Movies / TV Shows: title, filters and the Drive buttons share one short row, so the
            // posters start near the top of the screen.
            if (filterable) {
                // The library's top level: Movies / TV Shows, the search field and Filter (with everything else).
                Box(Modifier.onFocusChanged { headerFocused.value = it.hasFocus }) {
                    LibraryHeader(
                        // Search for both libraries, this one's titles first among equals; Back from it returns here.
                        state.place.title, state.files, filter, drive::setFilter,
                        onSearch = { SearchPages.open(SearchFrom.STREAMING, prefer = state.stack.first()) }, more = driveActions,
                        // Streaming: Movies / TV Shows across the top, Netflix style.
                        switcher = {
                            com.woodruff.tvexplorer.ui.components.TopTabs(
                                listOf("Movies", "TV Shows"), selected = if (state.stack.firstOrNull() == DrivePlace.TvShows) 1 else 0,
                                onSelect = { i -> drive.openRoot(if (i == 0) DrivePlace.Movies else DrivePlace.TvShows) },
                            )
                        },
                        hint = librarySearchHint(state.place.title, state.status, hasFiles),
                        status = libraryFieldStatus(state.status, hasFiles),
                        cutAt = state.cutAt,
                    )
                }
            } else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                // A show's folder (seasons, episodes): back, its name, More.
                if (state.stack.size > 1) ToolButton(Sym.ArrowBack, null, { drive.back() }, modifier = Modifier.padding(end = 14.dp))
                Text(
                    state.place.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 18.dp).weight(1f),
                )
                // Inside a show's folders a saved listing shows without words: the library's field says it.
                ToolButton(Sym.MoreHoriz, null, { moreOpen = true }, modifier = Modifier.padding(start = 10.dp))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvIcon(Sym.AddToDrive, size = 32.dp) // a plain symbol, not the colored logo
                Text(
                    state.place.title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 14.dp, end = 18.dp).weight(1f),
                )
            }
            Text(
                // Cut short by the listing limit: says so ("All videos · newest 2,000 shown").
                state.stack.joinToString("  ›  ") { it.title } + (cutWords(state.place, state.cutAt)?.let { " · $it" } ?: ""),
                color = Palette.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
            // The scroll clips at its ends, so the buttons get room inside it (shifted back into line),
            // or the focused first or last one's outline is cut off.
            Row(
                Modifier.padding(top = 18.dp, bottom = 18.dp).offset(x = (-12).dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.stack.size > 1) ToolButton(Sym.ArrowBack, null, { drive.back() })
                ToolButton(Sym.AddToDrive, "My Drive", { drive.openRoot(DrivePlace.MyDrive) })
                ToolButton(Sym.Movie, "All videos", { drive.openRoot(DrivePlace.Videos()) })
                ToolButton(Sym.FolderShared, "Shared with me", { drive.openRoot(DrivePlace.SharedWithMe) })
                ToolButton(Sym.Refresh, null, drive::refresh)
                ToolButton(Sym.Logout, null, drive::signOut)
            }
        }
        Box(Modifier.fillMaxSize().onFocusChanged { contentFocus.changed(it.hasFocus) }) {
            when {
                // Nothing saved to show while Google can't be reached (it loads by itself once Google
                // answers), or keys Google won't take (signing in again wouldn't help; new keys will).
                page != null -> LibraryPagePanel(
                    page, libraryPageSubject(state.place, top = filterable),
                    onTryAgain = drive::refresh,
                    onOpenKeys = { openSettingsAt(vm, SettingsAt.KEYS) },
                    takeFocus = {
                        contentFocus.justLost() ||
                            (screenFocused.value && (!headerFocused.value || AppVisibility.lastInput < enteredAt))
                    },
                )
                state.busy -> EmptyState("Loading from Google Drive…")
                state.error != null -> EmptyState(state.error!!)
                state.files.isEmpty() -> EmptyState("Nothing here")
                // A listing's first sort, a moment's work off the main thread: nothing rather than a flash of words.
                shown == null -> Unit
                shown.isEmpty() -> EmptyState("No matches")
                // The Overview tab: a featured title and rows. ("All" is the whole library A–Z.)
                filterable && filter.overview -> key(state.place) {
                    // One per library: Movies and TV Shows each open at their own place, with their own focus.
                    LibraryRows(
                        state.files, token, placeKey = state.place.toString(),
                        isShows = state.stack.firstOrNull() == DrivePlace.TvShows,
                        canTakeFocus = { !headerFocused.value },
                        onChoose = choose, onPlay = onOpen,
                        onMenu = { f, tile -> titleMenu = menuOf(f, tile) }, onPlayTitle = { f, tile -> run.playNow(menuOf(f, tile)) },
                        removals = removals,
                        // A title without art leaves the last picture behind (no fade to nothing).
                        onFocusArt = { art -> if (art != null) focusedArt.value = art },
                        seen = seen, marks = marked, onRest = rest,
                        newShows = if (state.stack.firstOrNull() == DrivePlace.TvShows) newShows else emptyMap(),
                    )
                }
                else -> {
                    // Back to a list you've been in: the item you left from is focused again (and the
                    // grid opens where it is), instead of the first one.
                    val placeKey = state.place.toString()
                    val target = remember(state.place) { driveFocus[placeKey]?.takeIf { id -> shown.any { it.id == id } } ?: shown.first().id }
                    val first = remember(state.place) { FocusRequester() }
                    // Made at the item to come back to: its row opens where the pivot puts a focused
                    // row, so taking the focus there scrolls nothing (scrolling there after the first
                    // frame was a visible jump).
                    val grid = remember(state.place) { LazyGridState(firstVisibleItemIndex = shown.indexOfFirst { it.id == target }.coerceAtLeast(0)) }
                    // How far through each title is: read off the main thread once per visit, on coming
                    // back from the player and when a ✓ changes; read by the tiles alone.
                    val progressOf = rememberProgress(marked, state.place)
                    // Load the posters a couple of rows past the focus into the image cache, so they're
                    // already there when the grid scrolls to them instead of popping in.
                    // Only once the focus rests: on every press of a held key, a dozen poster loads
                    // competed with the scrolling for the TV's processor.
                    val positions = remember(shown) { shown.withIndex().associate { (i, f) -> f.id to i } }
                    val prefetchFrom = remember(state.place) { androidx.compose.runtime.mutableIntStateOf(-1) }
                    LaunchedEffect(shown) {
                        androidx.compose.runtime.snapshotFlow { prefetchFrom.intValue }.collectLatest { at ->
                            if (at < 0) return@collectLatest
                            kotlinx.coroutines.delay(250)
                            prefetchPosters(context, shown, at + 1, 10, state.token)
                        }
                    }
                    val prefetch: (String) -> Unit = { id -> positions[id]?.let { prefetchFrom.intValue = it } }
                    // A library's grid: Back from far down it goes to its top first, its first poster
                    // taking the focus (browsing-motion §3.3). Not in a show's folders: Back goes up a folder there.
                    val gridHeld = remember(state.place) { mutableStateOf(false) }
                    val top = remember(state.place) { FocusRequester() }
                    val firstId = shown.first().id
                    if (filterable) GridBackToTop(grid, top, gridHeld)
                    // A season's episodes: wide picture cards (each episode's picture), as streaming
                    // apps show them, instead of tall poster tiles.
                    val episodeGrid = remember(shown, library, state.stack) {
                        library && state.stack.firstOrNull() == DrivePlace.TvShows && state.stack.size >= 2 &&
                            shown.count { it.kind == FileKind.VIDEO } * 2 > shown.size
                    }
                    // How long each episode runs as the player measured it, for its length when TMDB doesn't say.
                    val measured = rememberDurations(marked, state.place)
                    // The focused row comes to rest at the top, where the first row sits (Apple TV
                    // style): every move down glides the grid by one row.
                    PivotScroll(grid, if (library) Pivot(offset = 30.dp) else Pivot(offset = 8.dp)) {
                        LazyVerticalGrid(
                            state = grid,
                            modifier = Modifier.onFocusChanged { gridHeld.value = it.hasFocus },
                            // Movies / TV Shows: tall poster tiles, more per row.
                            columns = GridCells.Adaptive(if (episodeGrid) 260.dp else if (library) 150.dp else 230.dp),
                            // Posters lift and grow when focused (about 17 dp up for the first row): leave them
                            // room so the top of the outline isn't cut off.
                            contentPadding = if (library) PaddingValues(top = 30.dp, bottom = 56.dp, start = 18.dp, end = 18.dp)
                            else PaddingValues(top = 8.dp, bottom = 48.dp, start = 6.dp, end = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (library) 30.dp else 22.dp),
                            verticalArrangement = Arrangement.spacedBy(if (library) 30.dp else 22.dp),
                        ) {
                            items(shown, key = { it.id }) { f ->
                                // animateItem: changing the sort or category glides the posters to their new
                                // places instead of jumping. No fades (each fading tile was drawn offscreen):
                                // titles coming and going just appear and go.
                                val mod = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                                    .then(if (f.id == target) Modifier.focusRequester(first) else Modifier)
                                    .then(if (f.id == firstId) Modifier.focusRequester(top) else Modifier)
                                    .onFocusChanged {
                                        if (it.hasFocus) {
                                            driveFocus[placeKey] = f.id
                                            // A title without art leaves the last picture behind (no fade to nothing).
                                            if (library) { posterArt(f)?.let { focusedArt.value = it }; if (!episodeGrid) prefetch(f.id) }
                                        }
                                        if (filterable) rest(f, it.hasFocus)
                                    }
                                if (episodeGrid && f.kind == FileKind.VIDEO) {
                                    val key = MediaRef.Drive(f.id).key
                                    val progress = progressOf.value?.get(key)
                                    val watched = seen(f)
                                    EpisodeCard(
                                        f, token,
                                        progress = progress,
                                        watched = watched,
                                        modifier = mod,
                                        // Over Streaming's backdrop: the theme's text, and that at 85 % (muted wouldn't read).
                                        fg = Palette.text, secondary = Palette.text.copy(alpha = 0.85f),
                                        isNew = NewEpisodes.isNew(f.created, System.currentTimeMillis(), watched, progress),
                                        measuredMs = measured.value[key],
                                        // Its menu: Play, Mark as watched / unwatched, Download.
                                        onLongClick = { menuFor = f },
                                        onClick = { choose(f) },
                                    )
                                }
                                else if (library) PosterTile(
                                    // A title (a library's top level): the title menu, and Play/Pause plays it; in a
                                    // show's folders (seasons, files), the file menu.
                                    f, token, onClick = { choose(f) },
                                    onLongClick = { if (filterable) titleMenu = menuOf(f, null) else menuFor = f }, modifier = mod,
                                    label = if (filterable) Library.label(f) else null,
                                    progress = progressOf.value?.get(MediaRef.Drive(f.id).key),
                                    watched = seen(f),
                                    // A show with new episodes says what's new, in blue.
                                    caption = if (filterable) newShows[f.id]?.takeIf { it.announced }?.caption else null,
                                    captionColor = ArtAccent,
                                    onPlay = if (filterable) ({ run.playNow(menuOf(f, null)) }) else null,
                                )
                                else DriveTile(f, token, onClick = { onOpen(f) }, onLongClick = { menuFor = f }, modifier = mod)
                            }
                        }
                    }
                    LaunchedEffect(state.place) {
                        withFrameNanos {}
                        // Not while choosing a category in the header: the focus stays on the tabs. (The
                        // header having it with no key pressed since the screen opened is only where the
                        // screen put it while the list was being sorted: the poster takes it then.)
                        if (!headerFocused.value || AppVisibility.lastInput < enteredAt) runCatching { first.requestFocus() }
                    }
                }
            }
        }
    }

    if (moreOpen) {
        ActionMenu(title = "Google Drive", subtitle = null, onDismiss = { moreOpen = false }, actions = driveActions)
    }
    TitleMenu(titleMenu, run) { titleMenu = null }

    // Searching used to narrow the grid itself; it has its own page now (Search), so an old search left in
    // the saved filter would hide titles with nothing on screen saying why.
    LaunchedEffect(state.place, filter.query) { if (state.filterable && filter.query.isNotBlank()) drive.setFilter(filter.copy(query = "")) }

    menuFor?.let { f ->
        // What Mark as watched acts on: the video, or the film kept in this folder — its folder listed
        // now if it hasn't been (the line appears once the film is known).
        val watchKey by produceState(if (library) posterWatchKey(f, films) else null, f) {
            if (value == null && library && films && f.isFolder) {
                val inside = withContext(Dispatchers.IO) { FolderCache.peek(context, f.id) } ?: FolderCache.list(context, token, f)
                value = inside?.let(::folderFilm)?.let { MediaRef.Drive(it.id).key }
            }
        }
        ActionMenu(
            title = f.name,
            subtitle = if (f.isFolder) "Folder" else "${Format.bytes(f.size)} · ${Format.date(f.modified)}",
            onDismiss = { menuFor = null },
            actions = buildList {
                if (f.isFolder) add(MenuAction("Open", Sym.AddToDrive) { drive.open(DrivePlace.Folder(f.id, f.name)) })
                if (f.kind == FileKind.VIDEO || f.kind == FileKind.AUDIO) add(MenuAction("Play", Sym.PlayArrow) { onOpen(f) })
                if (f.kind == FileKind.IMAGE) add(MenuAction("View", Sym.Visibility) { onOpen(f) })
                // One line: whichever of the two it isn't.
                watchKey?.takeIf { f.isFolder || f.kind == FileKind.VIDEO }?.let { key ->
                    val watched = Watched.isWatched(context, key)
                    add(
                        if (watched) MenuAction("Mark as unwatched", Sym.RadioButtonUnchecked) { markWatched(key, false) }
                        else MenuAction("Mark as watched", Sym.CheckCircle) { markWatched(key, true) },
                    )
                }
                if (!f.isFolder && !f.isGoogleDoc) add(MenuAction("Download to this TV", Sym.Download) { drive.download(f) })
                if (f.isGoogleDoc) add(MenuAction("Google Docs files can’t be opened on TV", Sym.Visibility) {})
            },
        )
    }
}

/** Asks the image loader for [count] posters from [from] on, at the tiles' size (so they land in the memory cache). */
internal fun prefetchPosters(context: Context, files: List<DriveFile>, from: Int, count: Int, token: String?) {
    val loader = coil.Coil.imageLoader(context)
    for (i in from until minOf(files.size, from + count)) {
        val art = posterArt(files[i]) ?: continue
        if (isGoogle(art) && token == null) continue
        loader.enqueue(
            ImageRequest.Builder(context).data(art)
                .apply { if (isGoogle(art) && token != null) addHeader("Authorization", "Bearer $token") }
                .size(320, 480).build(),
        )
    }
}

/**
 * Up to 300 of [items] around [f], always including it. (The first 300 of a long folder left out
 * anything further down, and the player then started the first item instead of the one chosen.)
 */
private fun around(f: DriveFile, items: List<DriveFile>): List<DriveFile> {
    val at = items.indexOfFirst { it.id == f.id }
    return if (at < 0) listOf(f) else items.subList(maxOf(0, at - 150), minOf(items.size, at + 150))
}

/** Folders navigate, media streams in the built-in player/viewer, anything else offers its menu. */
private fun openDriveFile(context: Context, f: DriveFile, all: List<DriveFile>, openFolder: (DrivePlace) -> Unit, onOther: (DriveFile) -> Unit) {
    when (f.kind) {
        FileKind.FOLDER -> openFolder(DrivePlace.Folder(f.id, f.name))
        FileKind.VIDEO, FileKind.AUDIO -> {
            val queue = around(f, all.filter { it.kind == FileKind.VIDEO || it.kind == FileKind.AUDIO })
            context.startActivity(PlayerActivity.intent(context, queue.map { MediaRef.Drive(it.id).key }, queue.map { it.name }, MediaRef.Drive(f.id).key))
        }
        FileKind.IMAGE -> {
            val images = around(f, all.filter { it.kind == FileKind.IMAGE })
            context.startActivity(ImageViewerActivity.intent(context, images.map { MediaRef.Drive(it.id).key }, MediaRef.Drive(f.id).key, images.map { it.name }))
        }
        else -> onOther(f)
    }
}

/** The artwork a poster tile shows (and the backdrop behind the grid uses): its poster, else the Drive preview frame. */
internal fun posterArt(f: DriveFile): String? = f.posterUrl ?: f.thumbnailLink?.takeIf { f.kind == FileKind.VIDEO }?.let(DriveApi::big)

/**
 * The media key whose ✓ a library poster shows, and that Mark as watched sets: a file's own, or for
 * a film kept in its own folder ([films]: in Movies) that film's — only once the folder's listing is
 * in memory ([FolderCache.inMemory]): nothing is fetched or read from disk while drawing.
 */
internal fun posterWatchKey(f: DriveFile, films: Boolean): String? = when {
    !f.isFolder -> MediaRef.Drive(f.id).key
    films -> FolderCache.inMemory(f.id)?.let(::folderFilm)?.let { MediaRef.Drive(it.id).key }
    else -> null
}

/** Whether a library poster gets its ✓ (see [posterWatchKey]). */
internal fun posterWatched(context: Context, f: DriveFile, films: Boolean): Boolean =
    posterWatchKey(f, films)?.let { Watched.isWatched(context, it) } == true

/**
 * How far through each title is (see [progressByKey]), read on a background thread: on opening, on
 * coming back from the player, when [marks] changes (a ✓, another TV's progress), whenever Continue
 * watching changes on this TV ([RecentChanges]: the player saves where it stopped as it closes, after
 * the screen is back on show) and when [key] does (a new place). Until it's read, the last read (null
 * the very first time), so a screen coming back shows its bars at once. Hand the State itself to the
 * tiles and read it there: a change then redraws the tiles, not the grid or the rows around them.
 */
@Composable
internal fun rememberProgress(marks: androidx.compose.runtime.State<Int>, key: Any? = Unit): androidx.compose.runtime.State<Map<String, Float>?> {
    val context = LocalContext.current
    // Bumped on coming back from the player. (The first resume arrives with the first frame, when
    // it was just read: skipped.)
    val resumes = remember { mutableIntStateOf(0) }
    val resumedOnce = remember { BooleanArray(1) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        if (resumedOnce[0]) resumes.intValue++ else resumedOnce[0] = true
    }
    val changes = remember(context) { RecentChanges.of(context) }
    return produceState(remember { lastProgress }, key) {
        kotlinx.coroutines.flow.combine(androidx.compose.runtime.snapshotFlow { resumes.intValue to marks.value }, changes) { a, b -> a to b }.collectLatest {
            value = withContext(Dispatchers.Default) { progressByKey(RecentStore(context).all()).also { lastProgress = it } }
        }
    }
}

/** The progress last read (see [rememberProgress]). */
@Volatile private var lastProgress: Map<String, Float>? = null

/**
 * How long each started title runs, as the player measured it, by media key: read off the main thread
 * on opening [key] and when [marks] changes (back from the player, another TV's progress merged in).
 */
@Composable
private fun rememberDurations(marks: androidx.compose.runtime.State<Int>, key: Any?): androidx.compose.runtime.State<Map<String, Long>> {
    val context = LocalContext.current
    return produceState(emptyMap(), key) {
        androidx.compose.runtime.snapshotFlow { marks.value }.collectLatest {
            value = withContext(Dispatchers.Default) { RecentStore(context).all().filter { it.durationMs > 0 }.associate { it.key to it.durationMs } }
        }
    }
}

/** Each title part-way through, by media key, to its progress (0..1); finished ones (97% on) get no bar. */
internal fun progressByKey(recent: List<RecentItem>): Map<String, Float> =
    recent.filter { it.progress < 0.97f }.associate { it.key to it.progress }

/**
 * What a list of Drive titles shows: when [sorting] (a library's grid: All, Unwatched, a genre, a
 * decade), [files] as [sort] narrows and sorts them, worked out on a background thread — a big
 * library's sort held the main thread, and the focus, for frames at every filter change and every
 * refresh. Otherwise [files] as Drive listed them. [inputs] is everything [sort] goes by besides
 * [files] (the filter): a change sorts again.
 *
 * While a new filter's list (or a refreshed listing's) is worked out, the last one for this [place]
 * stays up, and the posters glide to their new places once it's in; another place's list is never
 * shown, so it's null only until a place's first list is ready. The last list is kept
 * ([lastSorted]), so coming back to it (from the side menu, say) shows at once, nothing worked out
 * again, unless it must be worked out [fresh] each time the screen opens (Unwatched: as watched now).
 */
@Composable
internal fun rememberShown(
    files: List<DriveFile>, place: String, sorting: Boolean, inputs: Any, fresh: Boolean = false, sort: (List<DriveFile>) -> List<DriveFile>,
): List<DriveFile>? {
    if (!sorting) return files
    val latestSort by rememberUpdatedState(sort)
    val sorted by produceState(lastSorted?.takeIf { !fresh && it.isFor(place, files, inputs) }, files, inputs) {
        if (value?.isFor(place, files, inputs) == true) return@produceState
        val list = withContext(Dispatchers.Default) { latestSort(files) }
        value = Sorted(place, files, inputs, list).also { lastSorted = it }
    }
    return sorted?.takeIf { it.place == place }?.list
}

/** A library grid's list ([list]) and what it was worked out from. */
internal class Sorted(val place: String, val files: List<DriveFile>, val inputs: Any, val list: List<DriveFile>) {
    fun isFor(place: String, files: List<DriveFile>, inputs: Any): Boolean = this.place == place && this.files === files && this.inputs == inputs
}

/**
 * The last grid list worked out, for coming back to it at once (see [rememberShown]). Only the one: a
 * library's whole listing is a lot to keep a second copy of.
 */
@Volatile internal var lastSorted: Sorted? = null

/**
 * What the Unwatched filter leaves out. Movies: a film with its ✓ (a film in its own folder: that
 * film's, once known). TV Shows: a show already started — an episode known to sit under it has a ✓,
 * or something of it is in progress or up next.
 */
private fun watchedFor(context: Context, files: List<DriveFile>, films: Boolean): (DriveFile) -> Boolean {
    if (films) return { f -> posterWatched(context, f, films = true) }
    EpisodeShows.load(context)
    val started = Library.startedShows(files, RecentStore(context).all(), EpisodeShows.map.value, { Watched.isWatched(context, it) }, ::matchKeyOf)
    return { f -> f.id in started }
}

/**
 * [watched], each title answered as it was the first time it was asked ([asked]: the answers so far, by title
 * id): Unwatched's list sorted again while it's up leaves out what it left out before and no more, so a title
 * started meanwhile stays where the focus is. A title new to the listing is asked as it comes. Kept apart from
 * the screen, so it's unit tested.
 */
internal fun asFirstAsked(asked: java.util.concurrent.ConcurrentMap<String, Boolean>, watched: (DriveFile) -> Boolean): (DriveFile) -> Boolean =
    { f -> asked.getOrPut(f.id) { watched(f) } }

/**
 * The blue of art: progress bars and *new* captions on posters and episode cards, the same in both
 * themes (artwork is always dark; the theme's own accent turns darker in light mode).
 */
internal val ArtAccent = Color(0xFF6FB3E6)

/** A caption's colour when it isn't news ("Next · S2 E5"): white 85 %. New ones are [ArtAccent]. */
internal val CaptionWhite = Color.White.copy(alpha = 0.85f)

/**
 * The stand-in for a picture that's missing or still loading (an episode with no still): a fixed dark
 * gradient in both themes, as artwork is always dark. Made once.
 */
internal val TitleCardBrush = Brush.verticalGradient(listOf(Color(0xFF383B41), Color(0xFF060A12)))

/**
 * The scrim under words on a poster (its name, a caption): clear, then black 85 % from 45 % of the
 * way down, 90 % at the bottom, so the words read even over a title printed on the art. Made once.
 */
private val PosterLabelScrim = Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.85f), 1f to Color.Black.copy(alpha = 0.9f))

/**
 * Movie / show poster, Apple TV style: 2:3 artwork that, when focused, lifts off the page: a
 * little bigger, raised, with a soft shadow beneath. No tilting or moving art. A [TvCard]: the lift
 * is a layer transform and the rest follows the focus while drawing, so focusing it recomposes
 * nothing and nothing is drawn offscreen. Without artwork, a title card in the brand colors.
 */
@Composable
internal fun PosterTile(
    f: DriveFile, token: String?, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier, label: String? = null,
    /** How far through it is (0..1), for the bar along the bottom; null when not started. */
    progress: Float? = null,
    /** Watched to the end: a ✓ in the corner. */
    watched: Boolean = false,
    /** A short line along the bottom, in place of a progress bar ("Next · S2 E5", "New · S3 E2"). */
    caption: String? = null,
    /** The caption's colour: [CaptionWhite], or [ArtAccent] for news ("New · S3 E2"): blue means new. */
    captionColor: Color = CaptionWhite,
    /** A show with new episodes on a small poster (where a caption would cover its art): NEW at its top left. */
    newBadge: Boolean = false,
    /** Play/Pause on it: plays the title (its menu's first row, title-access §2.3); null where it isn't a title. */
    onPlay: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val title = label ?: f.name.substringBeforeLast('.').takeIf { !f.isFolder } ?: f.name
    // Posters already show their title, so the label only appears on focus; frames and title cards always have it.
    val poster = f.posterUrl != null && (token != null || !isGoogle(f.posterUrl))
    // The picture it can show (Drive-hosted art needs the token, which only Google gets).
    val picture = posterArt(f)?.takeIf { token != null || !isGoogle(it) }
    val motion = rememberFocusMotionState()
    TvCard(
        onClick = onClick,
        shape = Shapes.card,
        modifier = modifier.then(if (onPlay != null) Modifier.playPauseKey(onPlay) else Modifier).aspectRatio(2f / 3f),
        onLongClick = onLongClick,
        motion = motion,
        focusedScale = TvMotion.PosterScale,
        lift = TvMotion.PosterLift,
        shadow = true,
        // Nothing is painted under a picture: it covers the tile, and each fill under it was one more
        // pass over the tile's pixels on every frame (Movies is held up by the graphics chip). A title
        // card is artwork too: its dark gradient (below), the same in both themes; the lift and the
        // brighter rim show the focus.
        // No focus outline or extra zoom: the lift is the focus.
        borderWidth = 1.dp,
        borderColor = Color.White.copy(alpha = 0.08f),
        focusedBorderColor = Color.White.copy(alpha = 0.35f),
    ) {
        if (picture == null) {
            // Title card: a dark gradient in both themes (it stands in for artwork), a large initial and
            // the name, so tiles stay readable without art.
            Box(Modifier.fillMaxSize().background(TitleCardBrush))
            Text(
                title.trim().take(1).uppercase(), style = MaterialTheme.typography.displayLarge,
                color = ArtAccent.copy(alpha = 0.5f), modifier = Modifier.align(Alignment.Center),
            )
        } else if (LocalPosterPainter.current != null) {
            LocalPosterPainter.current!!(picture)?.let {
                androidx.compose.foundation.Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        } else {
            // Built once per tile (not on every recomposition).
            val request = remember(picture, token) {
                ImageRequest.Builder(context).data(picture)
                    // The Google token only ever goes to Google's own image servers, never to TMDB.
                    .apply { if (isGoogle(picture) && token != null) addHeader("Authorization", "Bearer $token") }
                    .size(320, 480).crossfade(150).build() // the tile's real size on a 1080p TV: faster decode, less memory
            }
            // A picture that won't load leaves the title card's gradient (dark in both themes).
            val failed = remember { BrushPainter(TitleCardBrush) }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                error = failed,
                // The card clips to its rounded shape already: no second clip (and layer) per tile.
                clipToBounds = false,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // The name along the bottom: always on a frame or a title card; on a poster, whose art shows
        // its title, it fades in with the focus. Always laid out, so focusing measures nothing, and
        // faded while drawing (ModulateAlpha: no offscreen copy, and nothing drawn when hidden).
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .then(if (poster && caption == null) Modifier.fadeWithFocus(motion) else Modifier)
                .background(PosterLabelScrim)
                .padding(start = 12.dp, end = 12.dp, top = 36.dp, bottom = 12.dp),
        ) {
            Column {
                Text(
                    title, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    // Over a caption (always shown), only the name fades.
                    modifier = if (poster && caption != null) Modifier.fadeWithFocus(motion) else Modifier,
                )
                if (caption != null) Text(
                    caption, color = captionColor, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        // Part-watched: a bar along the bottom edge, Netflix style, in the blue of art (the same in both themes).
        if (progress != null && progress > 0.01f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color.Black.copy(alpha = 0.55f))) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(ArtAccent))
        }
        // Watched: a ✓ badge top right.
        if (watched) Box(
            Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).background(Color.White, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center,
        ) { TvIcon(Sym.Check, size = 18.dp, tint = Color(0xFF0B1220)) }
        // New episodes, on a poster too small for the caption: the NEW badge, top left (never with a ✓).
        else if (newBadge) com.woodruff.tvexplorer.ui.components.StatusBadge(
            "NEW", com.woodruff.tvexplorer.ui.components.BadgeKind.NEW, Modifier.align(Alignment.TopStart).padding(8.dp),
        )
    }
}

/**
 * Shows this as far as [motion] is focused, faded while drawing: the focus animation redraws it
 * without recomposing, and ModulateAlpha fades what it draws in place instead of drawing it into
 * an offscreen buffer first.
 */
private fun Modifier.fadeWithFocus(motion: FocusMotionState): Modifier = graphicsLayer {
    alpha = motion.fraction.coerceIn(0f, 1f)
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

/**
 * Behind Movies / TV Shows: the focused title's art, blown up and dimmed, so the posters float
 * over their own picture. The art is fetched tiny (48×72) and stretched, which makes it soft by
 * itself, without a full-screen blur effect that slow TV graphics chips stutter on. It changes only
 * once browsing settles (BrowseSettle: no key for 750 ms), so moving across posters never starts its
 * full-screen fade under the focus's own motion.
 */
@Composable
internal fun PosterBackdrop(art: androidx.compose.runtime.State<String?>, token: String?) {
    val context = LocalContext.current
    var shown by remember { mutableStateOf<String?>(null) }
    // Keyed by the State: each place has its own (keyed on Unit, it kept watching the first one and
    // the backdrop froze after the first folder). collectLatest: each new title starts the wait again.
    LaunchedEffect(art) {
        // When the fade under way ends: a change never cuts one short or starts it again.
        var fadeEnds = 0L
        androidx.compose.runtime.snapshotFlow { art.value }.collectLatest { next ->
            // No key for 750 ms, and the same title all that time (each decode and cross-fade is a
            // full-screen repaint, on the screen the graphics chip already struggles with); after the
            // fade under way, with a key while it finishes waiting for the next calm.
            com.woodruff.tvexplorer.ui.motion.BrowseSettle.awaitSettledAfter(fadeEnds)
            if (next != shown) {
                shown = next
                fadeEnds = com.woodruff.tvexplorer.ui.motion.BrowseSettle.uptime() + BACKDROP_FADE_MS
            }
        }
    }
    // Faded as each picture draws (FadeBetween): Crossfade drew both full-screen pictures into
    // offscreen buffers on every frame of the fade.
    FadeBetween(shown, remember { tween<Float>(BACKDROP_FADE_MS.toInt(), easing = androidx.compose.animation.core.FastOutSlowInEasing) }, label = "backdrop") { url ->
        if (url != null) {
            val painter = LocalPosterPainter.current
            if (painter != null) painter(url)?.let {
                androidx.compose.foundation.Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else AsyncImage(
                model = ImageRequest.Builder(context).data(url)
                    .apply { if (isGoogle(url) && token != null) addHeader("Authorization", "Bearer $token") }
                    .size(48, 72).build(),
                contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
    // Dim it towards the page color, darker at the top where the header sits. Outside the cross-fade,
    // so only the picture fades, not a second veil.
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Palette.background.copy(alpha = 0.92f), Palette.background.copy(alpha = 0.66f), Palette.background.copy(alpha = 0.88f)))))
}

/** The backdrop's cross-fade, FastOutSlowIn (DESIGN.md §4.2). */
private const val BACKDROP_FADE_MS = 520L

/**
 * Compose's Crossfade, with each side faded as it draws (ModulateAlpha) instead of through an
 * offscreen buffer: Crossfade's plain alpha layer drew each side whole into a buffer first, on every
 * frame of the fade (two full-screen buffers for the backdrop). The same look for content drawn in
 * one piece, like a picture, or without overlaps, like lines of text.
 */
@Composable
internal fun <T> FadeBetween(
    targetState: T,
    animationSpec: FiniteAnimationSpec<Float>,
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    val transition = updateTransition(targetState, label)
    val visible = remember { mutableStateListOf<T>().apply { add(transition.currentState) } }
    if (transition.currentState == transition.targetState) {
        // Settled: only the one showing stays.
        if (visible.size != 1 || visible[0] != transition.targetState) visible.removeAll { it != transition.targetState }
    }
    if (transition.targetState !in visible) visible.add(transition.targetState)
    Box(modifier) {
        visible.forEach { state ->
            key(state) {
                val alpha by transition.animateFloat(transitionSpec = { animationSpec }, label = label) { if (it == state) 1f else 0f }
                Box(Modifier.graphicsLayer { this.alpha = alpha; compositingStrategy = CompositingStrategy.ModulateAlpha }) {
                    content(state)
                }
            }
        }
    }
}

/** Only set by the UI gallery, which renders headless and can't wait on Coil: decodes art synchronously. */
internal val LocalPosterPainter = androidx.compose.runtime.staticCompositionLocalOf<((String) -> androidx.compose.ui.graphics.painter.Painter?)?> { null }

internal fun isGoogle(url: String): Boolean = com.woodruff.tvexplorer.cloud.isGoogleUrl(url)

/**
 * A Drive file outside the libraries: its picture (or symbol), name and size. The card's glass and
 * lit rim are CardStyle's; the rim, a gradient, is drawn with the content and the focus ring by the card.
 */
@Composable
private fun DriveTile(f: DriveFile, token: String?, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    TvCard(
        onClick = onClick,
        shape = Shapes.card,
        modifier = modifier,
        onLongClick = onLongClick,
        focusedScale = TvMotion.CardScale,
        color = Palette.surface,
        focusedColor = Palette.surfaceHigh,
        borderWidth = 2.dp,
        focusedBorderColor = Palette.focusRim,
    ) {
        Column(Modifier.fillMaxWidth().border(1.dp, Palette.rim, Shapes.card)) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Palette.background),
                contentAlignment = Alignment.Center,
            ) {
                FileGlyph(f.name, f.kind, size = 64.dp)
                val thumb = f.thumbnailLink
                if (thumb != null && token != null && isGoogle(thumb)) {
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(thumb).addHeader("Authorization", "Bearer $token").build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (f.kind == FileKind.VIDEO) {
                    Box(
                        Modifier.align(Alignment.Center).size(44.dp).clip(RoundedCornerShape(50)).background(Palette.background.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center,
                    ) { TvIcon(Sym.PlayArrow, size = 28.dp, tint = Palette.text) }
                }
            }
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(if (f.isFolder) f.name else Format.title(f.name), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (f.isFolder) "Folder" else listOfNotNull(Format.bytes(f.size).takeIf { f.size > 0 }, Format.date(f.modified)).joinToString(" · "),
                    maxLines = 1, color = Palette.muted, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/**
 * Phone sign-in screen. TVs give apps only ~960x540dp, so the QR code is laid out first at a
 * fixed size and the text takes whatever width is left (scrolling if needed). Never the reverse,
 * or the QR gets squeezed off-screen. When Google ended the sign-in ([DriveState.ended]) it asks to
 * sign in again, and says the library and progress are kept; never for a network failure.
 */
@Composable
internal fun ConnectPanel(state: DriveState, onReset: () -> Unit, onKeys: (() -> Unit)? = null) {
    val setup = state.step == SignInStep.SETUP
    val again = !setup && state.ended
    Row(
        Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(QR_SIZE).clip(RoundedCornerShape(16.dp)).background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            val url = state.qrUrl
            if (url != null) {
                // Made off the main thread; the white card shows for the moment it takes.
                com.woodruff.tvexplorer.util.rememberQrBitmap(url, 640)?.let { Image(it, contentDescription = "QR code", modifier = Modifier.fillMaxSize()) }
            } else {
                Text(if (state.error != null) "No code yet" else "Preparing…", color = Color.Black)
            }
        }
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvIcon(Sym.AddToDrive, size = 32.dp) // a plain symbol, not the colored logo
                Text(
                    when { setup -> "Set up Google Drive"; again -> "Sign in to Google Drive again"; else -> "Sign in with your phone" },
                    style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 12.dp),
                )
            }
            Text(
                when { setup -> "Step 1 of 2"; again -> "Google ended this TV’s sign-in"; else -> "Step 2 of 2" },
                color = Palette.accent, style = MaterialTheme.typography.labelLarge,
            )
            Text(
                when {
                    setup -> "Scan the QR code with your phone (same Wi-Fi as this TV). It opens Settings, where you paste the Client ID " +
                        "and Client secret of your Google Cloud \"Web application\" OAuth client. You can also type them in Settings on the TV."
                    again -> "Scan the code with your phone and sign in with the same Google account. Your library, Continue watching and ✓s are kept."
                    else -> "Scan the QR code with your phone and sign in to Google. Keep the phone on the same Wi-Fi as this TV."
                },
                color = Palette.muted, style = MaterialTheme.typography.bodyMedium,
            )
            // This TV's phone app can sign it in again too (its sign-in sheet), with no code to scan.
            if (again) Text("You can also do it from the phone app.", color = Palette.muted, style = MaterialTheme.typography.bodyMedium)
            if (setup) state.setupAddress?.let {
                Text("Or open this on a computer:", color = Palette.muted, style = MaterialTheme.typography.bodySmall)
                Text(it, color = Palette.accent, style = MaterialTheme.typography.bodyMedium)
            }
            if (state.busy) Text("Finishing sign-in…", color = Palette.accent)
            state.error?.let { Text(it, color = Palette.danger, style = MaterialTheme.typography.bodyMedium) }
            if (!setup) OutlinedButton(
                onClick = onReset,
                // Grows on focus as a layer (tv-material's own growth recomposed it every frame).
                modifier = Modifier.tvFocusMotion(rememberFocusMotionState(), focusedScale = 1.1f),
                scale = androidx.tv.material3.OutlinedButtonDefaults.scale(focusedScale = 1f, pressedScale = 1f / 1.1f),
            ) { Text("Use a different Google Cloud client") }
            // Step 1: the keys typed on the TV instead. Also something to press on the page: with only the code and
            // its words, the arrows did nothing.
            else if (onKeys != null) OutlinedButton(
                onClick = onKeys,
                modifier = Modifier.tvFocusMotion(rememberFocusMotionState(), focusedScale = 1.1f),
                scale = androidx.tv.material3.OutlinedButtonDefaults.scale(focusedScale = 1f, pressedScale = 1f / 1.1f),
            ) { Text("Open Settings") }
        }
    }
}

private val QR_SIZE = 250.dp

/**
 * Whether the focus was under a screen's header a moment ago: a page replacing the posters it was on
 * takes it over, rather than leaving the focus nowhere.
 */
private class ContentFocus {
    private var had = false
    private var lostAt = 0L

    fun changed(has: Boolean) {
        if (had && !has) lostAt = android.os.SystemClock.uptimeMillis()
        had = has
    }

    /** The focus left in the last half second (with what it was on). */
    fun justLost(): Boolean = !had && android.os.SystemClock.uptimeMillis() - lostAt < 500
}

/** Last focused item per Drive list (by place), for coming back to it with Back. */
private val driveFocus = java.util.concurrent.ConcurrentHashMap<String, String>()
