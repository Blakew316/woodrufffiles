package com.woodruff.tvexplorer.ui.screens

import com.woodruff.tvexplorer.ui.icons.Sym
import android.content.Intent
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.tv.material3.LocalTextStyle
import com.woodruff.tvexplorer.ui.motion.FocusColor
import com.woodruff.tvexplorer.ui.motion.FocusPlatter
import com.woodruff.tvexplorer.ui.motion.FocusTintIcon
import com.woodruff.tvexplorer.ui.motion.GlideBetween
import com.woodruff.tvexplorer.ui.motion.Pivot
import com.woodruff.tvexplorer.ui.motion.PivotScroll
import com.woodruff.tvexplorer.ui.motion.TvCard
import com.woodruff.tvexplorer.ui.motion.TvMotion
import com.woodruff.tvexplorer.ui.motion.focusPlatterHost
import com.woodruff.tvexplorer.ui.motion.rememberFocusMotionState
import com.woodruff.tvexplorer.ui.motion.rememberFocusPlatter
import com.woodruff.tvexplorer.util.FrameStats
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import com.woodruff.tvexplorer.nest.Nest
import com.woodruff.tvexplorer.tmdb.Tmdb
import com.woodruff.tvexplorer.settings.SharedKey
import com.woodruff.tvexplorer.settings.SharedKeys
import com.woodruff.tvexplorer.tvs.Health
import com.woodruff.tvexplorer.tvs.HealthGrant
import com.woodruff.tvexplorer.tvs.HealthReport
import com.woodruff.tvexplorer.tvs.HealthRow
import com.woodruff.tvexplorer.tvs.LinkedTv
import com.woodruff.tvexplorer.tvs.RowAction
import com.woodruff.tvexplorer.tvs.RowIcon
import com.woodruff.tvexplorer.tvs.TvHealth
import com.woodruff.tvexplorer.tvs.TvHealthKind
import com.woodruff.tvexplorer.tvs.TvHealthView
import com.woodruff.tvexplorer.tvs.TvLinks
import com.woodruff.tvexplorer.tvs.aboutTv
import com.woodruff.tvexplorer.tvs.healthOverview
import com.woodruff.tvexplorer.tvs.insideRows
import com.woodruff.tvexplorer.tvs.listStatus
import com.woodruff.tvexplorer.tvs.reportRows
import com.woodruff.tvexplorer.server.AutoStart
import com.woodruff.tvexplorer.update.Updater
import androidx.compose.runtime.produceState
import com.woodruff.tvexplorer.nest.Doorbell
import com.woodruff.tvexplorer.nowplaying.NowPlaying
import com.woodruff.tvexplorer.calendar.TodayCalendar
import com.woodruff.tvexplorer.util.Handoff
import com.woodruff.tvexplorer.photos.GooglePhotos
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.woodruff.tvexplorer.phones.Phone
import com.woodruff.tvexplorer.phones.Phones
import com.woodruff.tvexplorer.screensaver.Appearance
import com.woodruff.tvexplorer.screensaver.SlideshowActivity
import com.woodruff.tvexplorer.util.Format
import java.io.File
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.woodruff.tvexplorer.data.FileKind
import com.woodruff.tvexplorer.ui.components.icon
import com.woodruff.tvexplorer.ui.Location
import com.woodruff.tvexplorer.ui.components.DialogFrame
import com.woodruff.tvexplorer.ui.components.ButtonRow
import com.woodruff.tvexplorer.ui.components.FadingText
import androidx.tv.material3.OutlinedButton
import com.woodruff.tvexplorer.ui.components.TvButton
import com.woodruff.tvexplorer.BuildConfig
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.woodruff.tvexplorer.cloud.FamilySync
import com.woodruff.tvexplorer.cloud.GoogleAuth
import com.woodruff.tvexplorer.cloud.needsAttention
import com.woodruff.tvexplorer.cloud.signInWords
import com.woodruff.tvexplorer.notify.Chime
import com.woodruff.tvexplorer.player.FrameRateMatch
import kotlinx.coroutines.withTimeoutOrNull
import com.woodruff.tvexplorer.mail.MailAccount
import com.woodruff.tvexplorer.mail.MailAccounts
import com.woodruff.tvexplorer.mail.MailClient
import com.woodruff.tvexplorer.mail.MailProvider
import com.woodruff.tvexplorer.server.CompanionHub
import com.woodruff.tvexplorer.server.PairingKey
import com.woodruff.tvexplorer.server.TransferService
import com.woodruff.tvexplorer.ui.MainViewModel
import com.woodruff.tvexplorer.ui.Screen
import com.woodruff.tvexplorer.ui.components.ActionMenu
import com.woodruff.tvexplorer.ui.components.ConfirmDialog
import com.woodruff.tvexplorer.ui.components.MenuAction
import com.woodruff.tvexplorer.ui.components.TextInputDialog
import com.woodruff.tvexplorer.ui.components.TvIcon
import com.woodruff.tvexplorer.ui.theme.Palette
import com.woodruff.tvexplorer.ui.theme.ThemeSetting
import com.woodruff.tvexplorer.util.OpenResult
import com.woodruff.tvexplorer.util.Opener
import android.os.Build
import androidx.profileinstaller.ProfileVerifier
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every popup the Settings screen can show. */
private sealed interface SettingsDialog {
    data object ClientId : SettingsDialog
    data object ClientSecret : SettingsDialog
    data object RemoveGoogle : SettingsDialog
    data object ResetPairing : SettingsDialog
    data object PickProvider : SettingsDialog
    data class MailEmail(val provider: MailProvider) : SettingsDialog
    data class MailPassword(val provider: MailProvider, val email: String) : SettingsDialog
    data class MailHost(val provider: MailProvider, val email: String, val password: String) : SettingsDialog
    data class RemoveMail(val account: MailAccount) : SettingsDialog
    data object OverlayHelp : SettingsDialog
    data object DreamHelp : SettingsDialog
    data object NestProject : SettingsDialog
    data object TmdbKey : SettingsDialog
    data object TvName : SettingsDialog
    data object LinkCode : SettingsDialog
    data object AddTv : SettingsDialog
    data object MediaAccessHelp : SettingsDialog
    data object UnlinkHubs : SettingsDialog
    data object ICloud : SettingsDialog
    data object BrowseTypes : SettingsDialog
    data class RemoveTv(val tv: LinkedTv) : SettingsDialog
    /** Link again a TV whose link stopped working (health-tv.md §3.5). */
    data class RelinkTv(val tv: LinkedTv) : SettingsDialog
    data class RemovePhone(val phone: Phone) : SettingsDialog
    data object DriveAgain : SettingsDialog
}

/**
 * Settings, the Apple TV way: one short list at a time. The first page is a handful of groups; OK
 * (or Right) opens one in its place, and Back (or Left) returns to the row it came from. The left
 * side only shows where you are. (Every category and all of its settings on screen at once was a
 * lot to take in.) Secrets (Google keys, mail passwords, tokens) are stored encrypted on the TV and
 * survive restarts and updates.
 */
@Composable
fun SettingsScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }
    var showPhotos by remember { mutableStateOf(false) }
    var showCalendar by remember { mutableStateOf(false) }
    val calendar by TodayCalendar.state.collectAsStateWithLifecycle()
    // Bumped whenever something changes (here, from the phone, or after returning from Android settings),
    // and when a sign-in changes by itself (Google ended it, or refused the keys).
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { CompanionHub.changes.collect { version++ } }
    LaunchedEffect(Unit) { GoogleAuth.accountChanges.collect { version++ } }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { version++ }
    val openSidebar = com.woodruff.tvexplorer.ui.LocalOpenSidebar.current

    // Slow frames per screen since counting started (read afresh each time a page opens, and every
    // second while Advanced is open, below). One state for the screen's life, so the Advanced rows kept
    // below always read the current one.
    var smoothness by remember { mutableStateOf(FrameStats.summary()) }
    // The pages opened from the first one, in order: the last is on screen. Opened at a page from
    // elsewhere (Streaming's Open Keys, Home's calendar row), with the pages above it under it, so
    // Back walks up them as usual. With the page, the row on it that takes the focus, when one was asked for
    // (the phone screen's way back: the row that opened it). Both taken once, as Settings comes on screen.
    val openedAt = remember { SettingsRequests.takeWithRow() }
    val askedRow = openedAt?.second
    var path by remember { mutableStateOf(openedAt?.first?.let(::pathTo) ?: emptyList()) }
    // Page changes so far, and the page Back just left (the row that opened it takes the focus again).
    var moves by remember { mutableIntStateOf(0) }
    var left by remember { mutableStateOf<SettingsPage?>(null) }
    val open: (SettingsPage) -> Unit = { p -> left = null; path = path + p; moves++; smoothness = FrameStats.summary() }
    val back: () -> Unit = { left = path.last(); path = path.dropLast(1); moves++; smoothness = FrameStats.summary() }
    // A page asked for while Settings is already on screen (Search's Open Keys, opened over it): there now,
    // with the pages above it under it, rather than the next time Settings opens.
    LaunchedEffect(Unit) {
        SettingsRequests.asked.collect { if (it != null) SettingsRequests.take()?.let { at -> left = null; path = pathTo(at); moves++ } }
    }
    BackHandler { if (path.isEmpty()) openSidebar() else back() }
    val here = path.lastOrNull() ?: SettingsPage.HOME

    val v = version // read so the values below refresh
    // Keys, sign-ins, switches and permissions, read together (see readFacts): right away for the
    // first frame, so nothing flashes, then off the main thread each time something changes or the
    // TV comes back from Android's settings. Google Photos connects in its own dialog: read again
    // when it closes.
    // (Read again when the doorbell's listener changes what it's doing, and when the TV's Keystore wakes after a power
    // cut: the keys it couldn't read are read then.)
    val doorbellListening by Doorbell.listening.collectAsStateWithLifecycle()
    val keysBack by com.woodruff.tvexplorer.settings.SecretStore.keyBacks.collectAsStateWithLifecycle()
    val facts by produceState(remember { readFacts(context) }, v, showPhotos, showCalendar, doorbellListening, keysBack) {
        value = withContext(Dispatchers.IO) { readFacts(context) }
    }
    val update by Updater.state.collectAsStateWithLifecycle()
    val linkedState by TvLinks.linked.collectAsStateWithLifecycle()
    val linkedTvs = HealthSamples.linked?.map { it.first } ?: linkedState

    // TV health (health-tv.md): this TV's report, made off the main thread, and the linked TVs' as
    // they arrive. Asked only while Settings' first page, a health page or Other TVs is open: on
    // opening, every 30 s while it stays open, and when this TV's update state changes. Nothing
    // polls in the background. [reportFor]: the TV whose report page is open ("this" or a linked id).
    var reportFor by remember { mutableStateOf("this") }
    val healthOpen = here == SettingsPage.HOME || here == SettingsPage.HEALTH || here == SettingsPage.HEALTH_TV || here == SettingsPage.TVS
    var thisReport by remember { mutableStateOf(HealthSamples.thisReport ?: Health.lastReport()) }
    val healthTick by TvHealth.changes.collectAsStateWithLifecycle()
    val refusedTvs by TvLinks.refused.collectAsStateWithLifecycle()
    var checkingAll by remember { mutableStateOf(false) }
    // A Check for updates asked of a TV (its id) and whether it's still under way.
    var checkAsked by remember { mutableStateOf<String?>(null) }
    var checkingTv by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(healthOpen, update.step) {
        if (!healthOpen || HealthSamples.thisReport != null) return@LaunchedEffect
        while (true) {
            withContext(Dispatchers.IO) { runCatching { Health.report(context, fresh = true, probe = true) }.getOrNull() }?.let { thisReport = it }
            launch { TvHealth.checkAll(context) }
            delay(30_000)
        }
    }
    val changed = { version++; CompanionHub.settingsChanged.tryEmit(Unit) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Phones.load(context) } } // the encrypted store: off the main thread
    val phones by Phones.items.collectAsStateWithLifecycle()
    val roots by vm.roots.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshRoots() }
    // Whether Android has compiled the app's code yet: asked (off the main thread) only while Advanced is open.
    val appCode by produceState<String?>(null, here) {
        if (here == SettingsPage.ADVANCED) value = withContext(Dispatchers.IO) { appCodeStatus() }
    }
    // While Advanced is open the Smoothness row reads itself again every second, so a recording counts
    // down live. Only that page ticks, and the same text again changes nothing, so nothing is redrawn
    // unless the text did change.
    LaunchedEffect(here) {
        if (here != SettingsPage.ADVANCED) return@LaunchedEffect
        while (true) {
            delay(1000)
            smoothness = FrameStats.summary()
        }
    }

    val installed = remember(v) { Updater.installFacts(context) }

    // ---- TV health -----------------------------------------------------------------------
    /** This TV as the health pages show it. */
    fun thisView(): TvHealthView = TvHealth.thisView(facts.tvName, thisReport)
    /** A linked TV as the health pages show it (the gallery's samples instead, when it draws). */
    fun linkedView(tv: LinkedTv): TvHealthView = HealthSamples.linked?.firstOrNull { it.first.id == tv.id }?.second ?: TvHealth.view(tv)
    fun viewOf(id: String): TvHealthView? = if (id == "this") thisView() else linkedTvs.firstOrNull { it.id == id }?.let(::linkedView)

    /** A TV's row on the TV list (and Other TVs): its status, what needs attention, the start of its report. */
    fun tvRow(id: String, view: TvHealthView, title: String, about: String?): SettingItem {
        val clock = Health.clock(context)
        return SettingItem(
            if (view.kind == TvHealthKind.REFUSED) Sym.LinkOff else Sym.Tv, title, listStatus(view, clock),
            attention = view.kind.needsAttention, opens = SettingsPage.HEALTH_TV, tv = id, about = about,
            inside = insideRows(view, clock).map { healthItem(it) {} },
        )
    }

    /** What OK does on a row of [view]'s report ([tv]: the linked TV, null for this one). */
    fun act(row: HealthRow, view: TvHealthView, tv: LinkedTv?) {
        when (row.action) {
            RowAction.NONE -> Unit
            RowAction.SIGN_IN -> if (tv != null) vm.say("Sign in on ${tv.name} itself: sign-ins aren’t shared between TVs.") else when (row.grant) {
                HealthGrant.DRIVE -> vm.show(Screen.DRIVE)
                HealthGrant.PHOTOS -> showPhotos = true
                HealthGrant.CALENDAR -> showCalendar = true
                HealthGrant.CAMERAS -> vm.show(Screen.CAMERAS)
                null -> Unit
            }
            // Opened on top of this page, as Accounts opens it: Back returns to the TV's report.
            RowAction.KEYS -> if (tv != null) vm.say("Fix the keys in the phone app: Settings → Connections → Google Drive.")
                else open(SettingsPage.KEYS)
            RowAction.VERSION -> if (update.step == Updater.Step.READY) startUpdate(context, vm) else Updater.checkNow(context)
            RowAction.CHECK -> {
                val id = tv?.id ?: "this"
                checkAsked = id
                if (tv == null) Updater.checkNow(context)
                else {
                    checkingTv = id
                    scope.launch {
                        val sent = withContext(Dispatchers.IO) { runCatching { TvLinks.checkForUpdates(tv) }.isSuccess }
                        if (!sent) { checkingTv = null; vm.say("${tv.name} didn’t respond"); return@launch }
                        // Its report says how the check went: asked again shortly, then once more.
                        delay(3_000); TvHealth.check(context, tv, fresh = true)
                        delay(7_000); TvHealth.check(context, tv, fresh = true)
                        if (checkingTv == id) checkingTv = null
                    }
                }
            }
            RowAction.RELINK -> tv?.let { dialog = SettingsDialog.RelinkTv(it) }
            RowAction.UNLINK -> tv?.let { dialog = SettingsDialog.RemoveTv(it) }
        }
    }

    fun rows(page: SettingsPage): List<SettingItem> = when (page) {
        SettingsPage.HOME -> {
            val linked = listOf(facts.connected, facts.photosConnected, calendar.connected, facts.nestConnected).count { it } + facts.accounts.size
            // Read so the rows follow TV health's answers.
            healthTick; refusedTvs
            val me = thisView()
            val others = linkedTvs.map { it to linkedView(it) }
            val overview = healthOverview(me, others.map { it.second })
            val tvLines = listOf(tvRow("this", me, "${me.name} (this TV)", null)) + others.map { (tv, view) -> tvRow(tv.id, view, tv.name, null) }
            listOf(
                SettingItem(
                    Sym.Activity, SettingsPage.HEALTH.title, overview,
                    attention = me.kind.needsAttention || others.any { it.second.kind.needsAttention },
                    opens = if (linkedTvs.isEmpty()) SettingsPage.HEALTH_TV else SettingsPage.HEALTH, tv = "this",
                    about = if (linkedTvs.isEmpty()) "How this TV is doing: sign-ins, updates, crashes and space." else SettingsPage.HEALTH.about,
                    inside = tvLines,
                ),
                opener(SettingsPage.ACCOUNTS, if (linked == 0) "Not set up" else "$linked connected"),
                opener(SettingsPage.LOOK, if (Palette.light) "Light" else "Dark"),
                opener(SettingsPage.SCREENSAVER, if (Appearance.idleMinutes == 0) "Off" else "After ${Appearance.idleMinutes} min"),
                opener(SettingsPage.DEVICES, facts.tvName),
                opener(SettingsPage.STORAGE, roots.firstOrNull { it.totalBytes > 0 }?.let { "${Format.bytes(it.freeBytes)} free" }),
                // For a day after an update, "Updated today": no notice says so (update/Restore).
                opener(SettingsPage.UPDATES, versionStatus(update, updatedLately(context, installed, short = true))),
                opener(SettingsPage.ADVANCED, null, spaced = true),
                // Everything above can be changed from the Woodruff app on an iPhone or Mac too, for every TV at once.
                SettingItem(
                    Sym.Smartphone, "Woodruff app", "iPhone & Mac",
                    about = "Accounts, keys, mail, notes, TV names and updates can all be changed in the Woodruff app on your iPhone or Mac (Settings there), for every TV at once.",
                ) { vm.say("Open Settings in the Woodruff app on your iPhone or Mac.") },
            )
        }
        SettingsPage.ACCOUNTS -> listOfNotNull(
            // Each sign-in as it stands ("Sign-in ended" and "Keys not accepted" in amber): OK fixes it
            // where it can be fixed. Offline never changes these: a TV that's offline is still signed in.
            accountItem(
                Sym.AddToDrive, "Google Drive", GoogleAuth.Grant.DRIVE, facts.drive,
                about = "Movies, TV Shows and files from your Google Drive. OK opens it.",
                ended = "Google ended this TV’s sign-in. OK opens Streaming to sign in again; your library, Continue watching and ✓s are kept.",
            ) { if (facts.drive == GoogleAuth.SignIn.KEYS_REFUSED) open(SettingsPage.KEYS) else vm.show(Screen.DRIVE) },
            // Through Drive, so it lives with it. Why it isn't working shows on the right.
            SettingItem(
                Sym.Autorenew, "Share progress with other TVs", onOff(facts.shareProgress), detail = facts.shareProblem,
                about = "Continue watching, ✓s and Skip intro follow you to every TV signed in to the same Google account. OK turns it on or off.",
            ) { FamilySync.setEnabled(context, !facts.shareProgress); version++ },
            // Only while the Drive sign-in lacks the shared folder (from before it was asked for).
            if (facts.shareSignIn) SettingItem(
                Sym.Key, "Sign in to Google Drive again",
                about = "Lets this TV share progress with your other TVs. Scan a code with your phone; the library stays as it is.",
            ) { dialog = SettingsDialog.DriveAgain } else null,
            accountItem(
                Sym.PhotoLibrary, "Google Photos", GoogleAuth.Grant.PHOTOS, facts.photos,
                about = "Brings photos and videos into Family Memories.",
                ended = "Google ended this TV’s sign-in. OK connects Google Photos again.",
            ) { if (facts.photos == GoogleAuth.SignIn.KEYS_REFUSED) open(SettingsPage.KEYS) else showPhotos = true },
            accountItem(
                Sym.Event, "Google Calendar", GoogleAuth.Grant.CALENDAR, facts.calendar,
                about = "Today’s events on Home.",
                ended = "Google ended this TV’s sign-in. OK connects Google Calendar again.",
            ) {
                when (facts.calendar) {
                    GoogleAuth.SignIn.KEYS_REFUSED -> open(SettingsPage.KEYS)
                    GoogleAuth.SignIn.SIGNED_IN -> Unit
                    else -> showCalendar = true
                }
            },
            accountItem(
                Sym.Videocam, "Cameras", GoogleAuth.Grant.NEST, facts.cameras,
                about = "Live Google Home cameras in the Command Center. OK opens them.",
                ended = "Google ended this TV’s camera sign-in. OK opens the Command Center to connect them again.",
            ) { if (facts.cameras == GoogleAuth.SignIn.KEYS_REFUSED) open(SettingsPage.KEYS) else vm.show(Screen.CAMERAS) },
            opener(SettingsPage.MAIL, count(facts.accounts.size, "account", "None")),
            opener(SettingsPage.KEYS, null, spaced = true),
        )
        SettingsPage.MAIL -> facts.accounts.map { a ->
            SettingItem(Sym.Email, a.email, a.provider.label, about = "OK removes this account from the TV.") { dialog = SettingsDialog.RemoveMail(a) }
        } + SettingItem(
            Sym.PersonAdd, "Add a mail account", spaced = facts.accounts.isNotEmpty(),
            about = "iCloud, Gmail, Outlook and others. You’ll need an app-specific password, not your usual one.",
        ) { dialog = SettingsDialog.PickProvider }
        SettingsPage.KEYS -> buildList {
            // While the TV's Keystore is still waking (just after a power cut), a saved key says "Saved" and isn't
            // offered for typing again: saving over one that can't be read yet would end every sign-in.
            val edit = { d: SettingsDialog -> if (facts.keysLater) vm.say(GoogleAuth.KEYS_NOT_YET) else dialog = d }
            add(SettingItem(Sym.Key, "Google Client ID", facts.clientId?.let { mask(it, 18) } ?: savedOr(facts.clientIdSaved), about = "From Google Cloud → Credentials. Drive, Photos, Calendar and cameras use it. Copied to every linked TV.") { edit(SettingsDialog.ClientId) })
            add(SettingItem(Sym.Lock, "Google Client secret", if (facts.configured) "Saved" else "Not set", about = "Goes with the Client ID. Kept encrypted, and copied to every linked TV.") { edit(SettingsDialog.ClientSecret) })
            add(SettingItem(Sym.Key, "Cameras project ID", facts.nestProject?.let { mask(it, 13) } ?: savedOr(facts.nestProjectSaved), about = "From Google Device Access. The cameras need it. Copied to every linked TV.") { edit(SettingsDialog.NestProject) })
            // A key saved while TMDB couldn't be reached is checked as posters load: one TMDB turns down says so.
            add(
                SettingItem(
                    Sym.Key, "TMDB key", when { facts.tmdbRefused -> "Not accepted"; facts.tmdbSet -> "Saved"; else -> "Not set" },
                    attention = facts.tmdbRefused,
                    about = if (facts.tmdbRefused) "TMDB didn’t accept the key saved on this TV, so posters and details can’t load. OK enters a new one."
                    else "From themoviedb.org. Fills in posters, ratings and episode pictures. Copied to every linked TV.",
                ) { dialog = SettingsDialog.TmdbKey },
            )
            // Signing out, set apart from the keys.
            var gap = true
            fun out(on: Boolean, title: String, about: String, action: () -> Unit) {
                if (on) { add(SettingItem(Sym.Logout, title, spaced = gap, about = about, onClick = action)); gap = false }
            }
            out(facts.connected, "Sign out of Google", "Signs this TV out of Google Drive.") { scope.launch { GoogleAuth.signOut(context); changed() } }
            out(facts.photosConnected, "Disconnect Google Photos", "Stops adding from Google Photos. Photos already here stay.") { GooglePhotos.signOut { changed() } }
            out(calendar.connected, "Disconnect Google Calendar", "Stops showing today’s events.") { TodayCalendar.signOut { changed() } }
            out(facts.nestConnected, "Disconnect cameras", "Stops showing the cameras on this TV.") { Nest.signOut { changed() } }
            if (facts.configured) add(SettingItem(Sym.Delete, "Remove Google keys", danger = true, spaced = gap, about = "Signs out and deletes the saved Client ID and secret from this TV.") { dialog = SettingsDialog.RemoveGoogle })
        }
        SettingsPage.LOOK -> listOf(
            SettingItem(if (Palette.light) Sym.LightMode else Sym.DarkMode, "Theme", if (Palette.light) "Light" else "Dark", about = "OK switches between light and dark.") { ThemeSetting.toggle(context) },
            SettingItem(
                Sym.Wallpaper, "Background photo", Appearance.background?.let { File(it).name } ?: "None",
                about = "To choose one, press and hold a photo in Files and pick Set as app background. OK removes it.",
            ) {
                if (Appearance.background != null) { Appearance.setBackground(context, null); vm.say("Background removed") }
                else vm.say("In Files, press and hold on a photo and choose Set as app background")
            },
            // Turn off on extra TVs if Google starts limiting camera requests.
            SettingItem(Sym.Videocam, "Cameras on Home", Appearance.homeCameras.label, about = "What Home shows of the cameras. OK changes it.") { Appearance.nextHomeCameras(context) },
            // Off unless asked for: each switch of the TV's refresh rate blanks the screen.
            SettingItem(
                Sym.Movie, "Match frame rate", onOff(facts.matchFrameRate),
                about = "Shows films at their own frame rate, so slow pans don’t stutter. The screen goes black for a moment when a film starts and stops.",
            ) { FrameRateMatch.setEnabled(context, !facts.matchFrameRate); version++ },
            // The same size the player's Subtitles menu changes (specs/player-feedback.md §3.6). Its word comes
            // with the facts, read again at each press: read from the settings file here, the row kept its old word.
            SettingItem(
                Sym.Captions, "Subtitle size", facts.subtitleSize.label,
                about = "How big subtitles are in the player. Subtitles that are pictures, as on Blu-ray films, keep their own size. OK changes it.",
            ) { com.woodruff.tvexplorer.player.SubtitleLook.let { it.setSize(context, it.size(context).next()) }; version++ },
            SettingItem(
                Sym.Motion, "Reduce motion", onOff(Appearance.reduceMotion),
                about = "Off, the app glides like Apple TV even when the TV’s own animations are turned off: the highlight slides between rows, rows glide, pop-ups glide in. On, every change happens at once.",
            ) { Appearance.toggleReduceMotion(context) },
        )
        SettingsPage.SCREENSAVER -> listOf(
            SettingItem(Sym.Bedtime, "Start when idle", if (Appearance.idleMinutes == 0) "Off" else "After ${Appearance.idleMinutes} min", about = "How long the TV sits unused before the slideshow starts. OK changes it.") { Appearance.nextIdle(context) },
            SettingItem(
                Sym.PhotoLibrary, "Photos", Appearance.slideshowFolder?.let { File(it).name } ?: "Pictures & Camera",
                about = "To choose a folder, press and hold it in Files and pick Use for photo slideshow. OK goes back to Pictures & Camera.",
            ) {
                if (Appearance.slideshowFolder != null) Appearance.setSlideshowFolder(context, null)
                else vm.say("In Files, press and hold on a folder and choose Use for photo slideshow")
            },
            SettingItem(Sym.Timer, "Each photo for", "${Appearance.seconds} seconds", about = "How long each photo stays up. OK changes it.") { Appearance.nextSpeed(context) },
            SettingItem(Sym.Slideshow, "Start now", spaced = true, about = "Starts the slideshow.") { SlideshowActivity.start(context) },
            SettingItem(Sym.Tv, "Use as the TV’s screensaver", about = "Opens the TV’s own screensaver settings to choose Woodruff Family.") {
                val r = Opener.firstThatStarts(context, listOf(Intent(Settings.ACTION_DREAM_SETTINGS)), "")
                if (r is OpenResult.Failed) dialog = SettingsDialog.DreamHelp
            },
        )
        SettingsPage.DEVICES -> listOf(
            SettingItem(Sym.Tv, "This TV’s name", facts.tvName, about = "Shown to your other TVs and on your phone.") { dialog = SettingsDialog.TvName },
            SettingItem(Sym.PhoneIphone, "Connect a phone", about = "Shows a QR code to scan with your phone’s camera.") { openPhoneScreen(vm, SettingsAt.DEVICES, "Connect a phone") },
            opener(SettingsPage.PHONES, count(phones.size, "phone", "None yet")),
            opener(SettingsPage.TVS, if (linkedTvs.isEmpty()) "None linked" else "${linkedTvs.size} linked"),
            // What TransferService runs: started at boot (BootReceiver) and brought back by Android after a kill.
            SettingItem(
                Sym.PowerSettingsNew, "Start when the TV turns on", onOff(facts.autoStart),
                about = "The phone connection, doorbell alerts, mail and updates start with the TV and come back by themselves, without anyone opening Woodruff. OK turns it on or off.",
            ) { AutoStart.setEnabled(context, !facts.autoStart); changed() },
        )
        SettingsPage.PHONES ->
            if (phones.isEmpty()) listOf(SettingItem(Sym.PhoneIphone, "Connect a phone", about = "Shows a QR code to scan with your phone’s camera.") { openPhoneScreen(vm, SettingsAt.PHONES, "Connect a phone") })
            else phones.map { p -> SettingItem(Sym.Smartphone, p.name, Format.date(p.lastSeen), about = "Last seen ${Format.date(p.lastSeen)}. OK forgets this phone.") { dialog = SettingsDialog.RemovePhone(p) } }
        SettingsPage.TVS -> buildList {
            add(SettingItem(Sym.Add, "Add another TV", about = "Enter the code the other TV shows in its Settings.") { dialog = SettingsDialog.AddTv })
            healthTick; refusedTvs
            // OK opens a TV's health report; unlinking is at the bottom of it.
            linkedTvs.forEach { tv -> add(tvRow(tv.id, linkedView(tv), tv.name, "OK shows how ${tv.name} is doing. Unlinking is at the bottom of its page.")) }
            add(SettingItem(Sym.Link, "Link this TV to another", spaced = true, about = "Shows a code to enter on the other TV.") { dialog = SettingsDialog.LinkCode })
            add(SettingItem(Sym.LinkOff, "Stop other TVs seeing this one", danger = true, about = "Every linked TV loses access. Link again with a new code.") { dialog = SettingsDialog.UnlinkHubs })
        }
        SettingsPage.STORAGE -> roots.map { r ->
            SettingItem(
                if (r.removable) Sym.SdStorage else Sym.Storage, r.title,
                if (r.totalBytes > 0) "${Format.bytes(r.freeBytes)} free" else null,
                about = (if (r.totalBytes > 0) "${Format.bytes(r.freeBytes)} free of ${Format.bytes(r.totalBytes)}. " else "") + "OK opens it.",
            ) { vm.openRoot(r.dir, from = Screen.SETTINGS) }
        } + listOf(
            SettingItem(Sym.FolderOpen, "Browse by type", spaced = roots.isNotEmpty(), about = "Every video, song, photo or document on this TV and attached drives.") { dialog = SettingsDialog.BrowseTypes },
            SettingItem(Sym.Apps, "Apps", about = "Open the apps on this TV.") { vm.openApps(Screen.SETTINGS) },
            SettingItem(Sym.Cloud, "iCloud", about = "How to bring iCloud mail, files and photos to this TV.") { dialog = SettingsDialog.ICloud },
            // Opened, or its store page; on a TV with neither, it says so rather than doing nothing.
            SettingItem(Sym.VideoCall, "Google Meet", spaced = true, about = "Video calls on the TV.") {
                if (Handoff.launch(context, Handoff.MEET) is OpenResult.Failed) vm.say("Couldn’t open Google Meet on this TV")
            },
            SettingItem(Sym.Cast, "AirScreen", about = "Show an iPhone’s camera or screen on the TV.") {
                if (Handoff.launch(context, Handoff.AIRSCREEN) is OpenResult.Failed) vm.say("Couldn’t open AirScreen on this TV")
            },
        )
        SettingsPage.UPDATES -> listOf(
            SettingItem(
                Sym.SystemUpdate, "Version ${BuildConfig.VERSION_NAME}", versionStatus(update, updatedLately(context, installed)), about = "OK checks for an update, or installs one that’s ready.",
                // Why this TV offers each update instead of installing it by itself (Updater.needsPress).
                detail = if (facts.autoUpdate && Updater.asksEachTime(context)) "This TV asks before each update, so it’s offered when you open Woodruff." else null,
            ) {
                if (update.step == Updater.Step.READY) startUpdate(context, vm) else Updater.checkNow(context)
            },
            SettingItem(Sym.Autorenew, "Install updates automatically", onOff(facts.autoUpdate), about = "New versions install by themselves. OK turns it on or off.") { Updater.setAuto(context, !facts.autoUpdate); changed() },
            // Only noted now (Updater.isTestTv): every TV takes each release at its next check, as the README says.
            SettingItem(Sym.Science, "Test TV", onOff(facts.testTv), about = "Marks this TV as the test TV. Every TV takes each update at its next check either way.") { Updater.setTestTv(context, !facts.testTv); changed() },
            // How this copy came to be: a fresh install (after an uninstall) is what erases every sign-in.
            SettingItem(
                // A few words in the row ("Updated Nov 2"); the whole story in its panel.
                Sym.Info, "This copy", thisCopyValue(installed) { tvDay(context, it) }, spaced = true,
                detail = thisCopyStory(installed) { tvDayTime(context, it) },
                about = "When Woodruff was installed fresh on this TV and last updated, and what installed it. Installing over the top keeps every sign-in; uninstalling first erases them.",
            ),
        )
        SettingsPage.HEALTH -> {
            healthTick; refusedTvs
            val me = thisView()
            listOf(tvRow("this", me, "${me.name} (this TV)", aboutTv(me))) +
                linkedTvs.map { tv -> linkedView(tv).let { tvRow(tv.id, it, tv.name, aboutTv(it)) } } +
                SettingItem(Sym.Refresh, "Check every TV again", if (checkingAll) "Checking…" else null, spaced = true) {
                    if (!checkingAll && HealthSamples.linked == null) {
                        checkingAll = true
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { Health.report(context, fresh = true, probe = true) }.getOrNull() }?.let { thisReport = it }
                            TvHealth.checkAll(context, fresh = true)
                            checkingAll = false
                        }
                    }
                }
        }
        SettingsPage.HEALTH_TV -> {
            healthTick; refusedTvs
            val id = reportFor
            val tv = linkedTvs.firstOrNull { it.id == id }
            val view = viewOf(id) ?: TvHealthView(tv?.name ?: facts.tvName, isThis = false, kind = TvHealthKind.OFF)
            val asked = checkAsked == id
            val checking = asked && (if (tv == null) update.step == Updater.Step.CHECKING else checkingTv == id)
            reportRows(view, Health.clock(context), checking, asked).map { r -> healthItem(r) { act(r, view, tv) } }
        }
        SettingsPage.ADVANCED -> listOf(
            SettingItem(Sym.Speed, "Smoothness", detail = smoothness, about = "Slow frames while navigating on each screen, and what they were spent on. OK starts counting again and records 3 minutes for the phone’s Smoothness Report.") {
                FrameStats.reset(); smoothness = FrameStats.summary()
            },
            // The speed profile at work (baseline-prof.txt): right after an update when it installed with
            // its profile, otherwise once the TV has compiled it while idle. Read only.
            SettingItem(
                Sym.Android, "App code", appCode,
                about = "Whether the TV has compiled Woodruff’s code, so it starts and moves faster. Updates are compiled as they install; if not, the TV does it while idle, usually overnight.",
            ),
            // Watching / Through Living Room / Off, or what's wrong (doorbell.md §3.5), in amber when
            // someone has to fix it.
            SettingItem(
                Sym.NotificationsActive, "Doorbell alerts", facts.doorbell.value, about = facts.doorbell.about,
                attention = facts.doorbell.attention,
            ),
            SettingItem(
                Sym.NotificationsActive, "Pop-ups over other apps",
                if (com.woodruff.tvexplorer.tvs.lowRam(context)) "Not available on this TV" else onOff(facts.overlay),
                // Android 12+ lets a background service come back after a kill only for apps allowed this (TransferService),
                // and Android 10+ lets Woodruff open again by itself after an update (update/Restore) only for them.
                about = when {
                    Build.VERSION.SDK_INT >= 31 -> "Lets alerts show while another app is open, Woodruff open again where it was after an update, and the phone connection come back by itself after Android closes Woodruff to free memory."
                    Build.VERSION.SDK_INT >= 29 -> "Lets alerts show while another app is open, and Woodruff open again where it was after an update."
                    else -> "Lets alerts show while another app is open."
                },
            ) {
                if (com.woodruff.tvexplorer.tvs.lowRam(context)) {
                    vm.say("Android doesn’t allow pop-ups over other apps on this TV.")
                } else if (!facts.overlay) {
                    val r = Opener.firstThatStarts(
                        context,
                        // The list itself, where Woodruff Family is picked and turned on: on some Google TVs the page for
                        // one app (asked for by its package) opens and closes again in a blink, so it can't be turned on.
                        listOf(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                        ),
                        "",
                    )
                    if (r is OpenResult.Failed) dialog = SettingsDialog.OverlayHelp
                }
            },
            SettingItem(
                Sym.Notifications, "Chime for announcements", onOff(facts.chime),
                about = "A short chime when an announcement or the doorbell pops up, so it’s noticed over a film. Never for mail. OK turns it on or off.",
            ) { Chime.setEnabled(context, !facts.chime); version++ },
            SettingItem(Sym.PlayCircle, "See what other apps are playing", onOff(facts.seesOtherApps), about = "Lets Home and your other TVs show what’s playing in other apps.") {
                val r = Opener.firstThatStarts(context, listOf(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")), "")
                if (r is OpenResult.Failed) dialog = SettingsDialog.MediaAccessHelp
            },
            SettingItem(Sym.Refresh, "Reset phone pairing", danger = true, spaced = true, about = "Every phone, bookmark and Shortcut will need to scan a new QR code.") { dialog = SettingsDialog.ResetPairing },
            SettingItem(
                Sym.Info, "Credits", "TMDB · Lucide", spaced = true,
                about = "Movie and show details and pictures come from TMDB; this app is not endorsed by TMDB. Symbols are from Lucide (ISC license).",
            ),
        )
    }

    // Each page's rows, built once and kept. Everything they show is Compose state (the facts above,
    // the theme, an update's progress…), so a page's rows are rebuilt only when one of those changes;
    // otherwise the list gets the very same rows back and neither it nor its rows recompose. The linked
    // TVs aren't state the rows read but a list they're built with: built again when it changes (a TV
    // linked, unlinked or linked again under a new key), or they'd go on showing, and acting on, the old one.
    val rowsCache = remember(vm, context, linkedTvs) { HashMap<SettingsPage, State<List<SettingItem>>>() }
    val rowsOf = { p: SettingsPage -> rowsCache.getOrPut(p) { derivedStateOf { rows(p) } }.value }

    // The row the focus is on (and its page), for the panel on the right. Only the panel reads it,
    // so moving the focus recomposes the panel and nothing else.
    val hovered = remember { mutableStateOf<Pair<SettingsPage, Int>?>(null) }

    Row(Modifier.fillMaxSize().padding(start = 40.dp, end = 56.dp)) {
        // The list, on the left.
        Column(Modifier.width(480.dp).fillMaxHeight()) {
            // The page's name fades across to the next one's (in its drawing layer).
            GlideBetween(
                here, enter = TvMotion.PageIn, exit = TvMotion.PageOut, fill = false,
                layer = { shown, _, _ -> alpha = shown },
            ) { p ->
                val title = if (p == SettingsPage.HEALTH_TV) viewOf(reportFor)?.name ?: facts.tvName else p.title
                Text(
                    title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp, top = 30.dp, bottom = 10.dp),
                )
            }
            // A page opened slides in from the right as the one it replaces slides out to the left (and
            // the other way going back), both fading, on springs, in their drawing layers: nothing is
            // laid out again per frame. The old page stays until it's gone, as before.
            GlideBetween(
                path,
                Modifier.weight(1f).fillMaxWidth()
                    // Left goes back a page (on the first page it brings up the sidebar, as everywhere),
                    // one page a press: holding it doesn't run back through every page (its repeats are
                    // taken and do nothing).
                    .onPreviewKeyEvent { e ->
                        if (e.key == androidx.compose.ui.input.key.Key.DirectionLeft && path.isNotEmpty()) {
                            if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) back()
                            true
                        } else false
                    },
                enter = TvMotion.PageIn,
                exit = TvMotion.PageOut,
                forward = { from, to -> to.size >= from.size },
                layer = { shown, entering, forward ->
                    alpha = shown
                    val away = (1f - shown) * size.width * TvMotion.PageShift
                    translationX = if (entering == forward) away else -away
                },
            ) { shown ->
                val page = shown.lastOrNull() ?: SettingsPage.HOME
                val items = rowsOf(page)
                // The first row of a page just opened; after Back, the row that opened the page left
                // (for a TV's report, that TV's row). As Settings comes on screen, the row asked for with its
                // page, if there's one and it's there; otherwise none, and the screen's first row takes it.
                val focusOn = when {
                    shown != path -> null
                    moves == 0 -> askedRow?.let { row -> items.indexOfFirst { it.title == row }.takeIf { it >= 0 } }
                    else -> items.indexOfFirst { it.reopens(left, reportFor) }.coerceAtLeast(0)
                }
                // Only the page on screen opens another: until a new page takes the focus (a frame
                // later), a quick second press still reaches the one sliding out.
                SettingsList(
                    items, focusOn, moves,
                    onOpen = { item -> if (shown == path) { item.tv?.let { reportFor = it }; item.opens?.let(open) } },
                    onFocused = { i -> hovered.value = page to i },
                )
            }
        }
        // On the right: what the focused row is about, following the focus (OK still does the choosing).
        AboutPanel(hovered, here, left, reportFor, rowsOf, Modifier.weight(1f).fillMaxHeight().padding(start = 56.dp), askedRow.takeIf { moves == 0 })
    }

    if (showCalendar) CalendarConnectDialog(onDismiss = { showCalendar = false })
    if (showPhotos) GooglePhotosDialog(onDismiss = { showPhotos = false }, onSetUpGoogle = { vm.show(Screen.DRIVE) })

    when (val d = dialog) {
        null -> Unit
        SettingsDialog.ClientId -> TextInputDialog(
            "Google Client ID", facts.clientId.orEmpty(), "Save",
            onConfirm = { id ->
                if (!id.endsWith(".apps.googleusercontent.com")) vm.say("A Client ID ends in .apps.googleusercontent.com")
                else try { SharedKeys.set(context, SharedKey.GOOGLE) { GoogleAuth.saveClientId(context, id) }; changed() } catch (e: IllegalArgumentException) { vm.say(e.message ?: GoogleAuth.KEYS_NOT_YET) }
            },
            onDismiss = { dialog = null },
            hint = "From Google Cloud → Credentials → your Web application client.",
            // All of the saved ID selected: a new one typed on the TV replaces it whole, its ".com" too.
            selectAll = true,
        )
        SettingsDialog.ClientSecret -> TextInputDialog(
            "Google Client secret", "", "Save",
            onConfirm = { secret ->
                try { SharedKeys.set(context, SharedKey.GOOGLE) { GoogleAuth.saveClientSecret(context, secret) }; changed() } catch (e: IllegalArgumentException) { vm.say(e.message ?: GoogleAuth.KEYS_NOT_YET) }
            },
            onDismiss = { dialog = null }, secret = true, hint = "Usually starts with GOCSPX-",
        )
        SettingsDialog.RemoveGoogle -> ConfirmDialog(
            "Remove Google keys?", "Signs out of Google Drive and deletes the saved Client ID and secret from this TV and every linked TV.", "Remove",
            onConfirm = { SharedKeys.set(context, SharedKey.GOOGLE) { GoogleAuth.resetClient(context) }; changed() }, onDismiss = { dialog = null },
        )
        SettingsDialog.ResetPairing -> ConfirmDialog(
            "Reset pairing?", "Every phone, bookmark and Shortcut will need to scan the new QR code.", "Reset",
            onConfirm = {
                PairingKey.reset(context)
                scope.launch {
                    TransferService.stop(context)
                    TransferService.state.first { !it.running }
                    TransferService.start(context)
                    vm.say("Pairing reset. Scan the new QR code from Phone.")
                }
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.PickProvider -> ActionMenu(
            "Add a mail account", "You’ll need an app-specific password, not your normal one.",
            MailProvider.entries.map { p -> MenuAction(p.label, Sym.Email) { dialog = SettingsDialog.MailEmail(p) } },
            onDismiss = { dialog = null },
        )
        is SettingsDialog.MailEmail -> TextInputDialog(
            "${d.provider.label}: email address", "", "Next",
            onConfirm = { dialog = SettingsDialog.MailPassword(d.provider, it) }, onDismiss = { dialog = null },
        )
        is SettingsDialog.MailPassword -> TextInputDialog(
            "App-specific password", "", if (d.provider == MailProvider.CUSTOM) "Next" else "Add",
            onConfirm = { pw ->
                if (d.provider == MailProvider.CUSTOM) dialog = SettingsDialog.MailHost(d.provider, d.email, pw)
                else addMail(context, vm, d.provider, d.email, pw, null) { changed() }
            },
            onDismiss = { dialog = null }, secret = true, hint = d.provider.passwordHelp,
        )
        is SettingsDialog.MailHost -> TextInputDialog(
            "IMAP server", "imap.", "Add",
            onConfirm = { host -> addMail(context, vm, d.provider, d.email, d.password, host) { changed() } },
            // The cursor after "imap.": the server's name is typed on from it.
            onDismiss = { dialog = null }, hint = "Port 993 with SSL is used.", cursorAtEnd = true,
        )
        is SettingsDialog.RemoveMail -> ConfirmDialog(
            "Remove ${d.account.email}?", "Deletes this account and its saved password from the TV.", "Remove",
            onConfirm = { MailAccounts.remove(context, d.account.id); changed() }, onDismiss = { dialog = null },
        )
        SettingsDialog.TvName -> TextInputDialog(
            "This TV’s name", facts.tvName, "Save",
            onConfirm = { name ->
                TvLinks.setName(context, name)
                TransferService.state.value.base?.substringAfterLast(':')?.toIntOrNull()?.let { TvLinks.advertise(context, it) }
                changed()
            },
            onDismiss = { dialog = null }, hint = "Shown to your other TVs and on the phone, e.g. Living Room.",
        )
        SettingsDialog.LinkCode -> LinkCodeDialog(onDismiss = { dialog = null })
        SettingsDialog.AddTv -> AddTvDialog(onDismiss = { dialog = null }, onResult = { vm.say(it); changed() })
        is SettingsDialog.RelinkTv -> AddTvDialog(
            onDismiss = { dialog = null },
            onResult = { msg ->
                vm.say(msg)
                changed()
                // The new link's report, at once.
                scope.launch { TvLinks.linked.value.firstOrNull { it.id == reportFor }?.let { TvHealth.check(context, it, fresh = true) } }
            },
            target = d.tv,
            onLinked = { tv -> if (reportFor == d.tv.id) reportFor = tv.id },
        )
        is SettingsDialog.RemoveTv -> ConfirmDialog(
            "Unlink ${d.tv.name}?", "This TV stops showing what ${d.tv.name} is playing.", "Unlink",
            onConfirm = {
                TvLinks.remove(context, d.tv.id)
                // Unlinked from its own report: back to the TV list.
                if (here == SettingsPage.HEALTH_TV && reportFor == d.tv.id) back()
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.ICloud -> ICloudDialog(onDismiss = { dialog = null }, onStart = { dialog = null; openPhoneScreen(vm, SettingsAt.STORAGE, "iCloud") })
        SettingsDialog.BrowseTypes -> ActionMenu(
            title = "Browse by type", subtitle = "Everything of that kind on this TV and attached drives",
            onDismiss = { dialog = null },
            actions = listOf(
                FileKind.VIDEO to "Videos", FileKind.AUDIO to "Music", FileKind.IMAGE to "Photos",
                FileKind.DOCUMENT to "Documents", FileKind.APK to "APK files", FileKind.ARCHIVE to "Archives",
            ).map { (kind, title) -> MenuAction(title, kind.icon()) { vm.open(Location.Category(kind, title)) } } +
                MenuAction("Downloads", Sym.Download) { vm.openDownloads() },
        )
        SettingsDialog.UnlinkHubs -> ConfirmDialog(
            "Stop other TVs seeing this one?", "Every TV linked to this one loses access. Link again with a new code.", "Stop",
            onConfirm = { TvLinks.resetLinkKey(context); vm.say("Other TVs can no longer see this one") }, onDismiss = { dialog = null },
        )
        SettingsDialog.MediaAccessHelp -> ConfirmDialog(
            "Allow with adb",
            "This TV hides the Notification access setting. From a computer with adb connected to the TV, run:\n\n" +
                "adb shell cmd notification allow_listener ${context.packageName}/com.woodruff.tvexplorer.nowplaying.MediaWatcher",
            "OK", onConfirm = {}, onDismiss = { dialog = null },
        )
        SettingsDialog.TmdbKey -> TextInputDialog(
            "TMDB API key", "", "Save",
            // Checked with TMDB first: a key it refuses isn't saved (or copied to the other TVs). Not
            // tied to this screen: leaving Settings while TMDB answers doesn't lose the key.
            onConfirm = { key -> kotlinx.coroutines.MainScope().launch { saveTmdbKey(context.applicationContext, vm, key); changed() } },
            onDismiss = { dialog = null }, secret = true,
            hint = "Free at themoviedb.org → Settings → API. The API Key or the Read Access Token both work.",
        )
        SettingsDialog.NestProject -> TextInputDialog(
            "Device Access Project ID", GoogleAuth.nestProject(context).orEmpty(), "Save",
            onConfirm = { id ->
                try { SharedKeys.set(context, SharedKey.CAMERAS) { GoogleAuth.saveNestProject(context, id) }; changed() } catch (e: IllegalArgumentException) { vm.say(e.message ?: "Check the Project ID") }
            },
            onDismiss = { dialog = null },
            hint = "From console.nest.google.com/device-access → your project.",
        )
        SettingsDialog.DreamHelp -> ConfirmDialog(
            "Set the screensaver with adb",
            "This TV hides the screensaver picker. From a computer with adb connected to the TV, run:\n\n" +
                "adb shell settings put secure screensaver_components ${context.packageName}/com.woodruff.tvexplorer.screensaver.SlideshowDream\n\n" +
                "Or turn on \"Start slideshow when idle\" to use it inside this app.",
            "OK", onConfirm = {}, onDismiss = { dialog = null },
        )
        is SettingsDialog.RemovePhone -> ConfirmDialog(
            "Forget ${d.phone.name}?", "It stops getting announcements until it opens Woodruff again.", "Forget",
            onConfirm = { Phones.remove(context, d.phone.id) }, onDismiss = { dialog = null },
        )
        SettingsDialog.OverlayHelp -> ConfirmDialog(
            "Allow pop-ups with adb",
            "This TV hides the setting. From a computer with adb connected to the TV, run:\n\nadb shell appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow",
            "OK", onConfirm = {}, onDismiss = { dialog = null },
        )
        SettingsDialog.DriveAgain -> DriveAgainDialog(
            onDone = {
                dialog = null
                version++
                // Google's consent screen lets each permission be unticked.
                vm.say(if (FamilySync.needsNewSignIn(context)) "Sharing wasn’t allowed. Try again and leave every box ticked." else "This TV now shares progress with your other TVs")
            },
            onDismiss = { dialog = null },
        )
    }
}

/**
 * The Drive sign-in once more, without signing out first, so Google adds the app's hidden folder
 * (sharing progress between TVs) to it; the library stays. The code from the phone is swapped for
 * tokens by the Drive sign-in (DriveViewModel), as at the first sign-in.
 */
@Composable
private fun DriveAgainDialog(onDone: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var url by remember { mutableStateOf<String?>(null) }
    var finishing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        TransferService.start(context)
        val server = TransferService.state.first { it.running || it.error != null }
        val base = server.base
        if (base == null) {
            error = server.error ?: "The phone connection couldn’t start."
            return@LaunchedEffect
        }
        while (true) {
            val attempt = GoogleAuth.newAttempt(context, base)
            CompanionHub.expect(attempt)
            val signedIn = GoogleAuth.driveSignIns.value
            url = attempt.authUrl
            finishing = false
            // The phone is back from Google; the sign-in then finishes in the background.
            CompanionHub.googleCodes.first { it.second.state == attempt.state }
            url = null
            finishing = true
            if (withTimeoutOrNull(30_000) { GoogleAuth.driveSignIns.first { it > signedIn } } != null) {
                onDone()
                return@LaunchedEffect
            }
            error = "Signing in didn’t finish. Scan the new code to try again."
        }
    }
    DialogFrame("Sign in to Google Drive again", onDismiss, width = 680) {
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(220.dp).clip(RoundedCornerShape(16.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                val target = url
                if (target != null) {
                    // Made off the main thread; the white card shows for the moment it takes.
                    com.woodruff.tvexplorer.util.rememberQrBitmap(target, 600)?.let { Image(it, contentDescription = "QR code", modifier = Modifier.size(220.dp)) }
                } else {
                    Text(if (finishing) "Signing in…" else "Preparing…", color = Color.Black)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Scan with your phone and sign in with the same Google account as before.")
                Text(
                    "Leave every box ticked: the new one lets this TV share Continue watching, ✓s and Skip intro with your other TVs.",
                    color = Palette.muted, style = MaterialTheme.typography.bodyMedium,
                )
                error?.let { Text(it, color = Palette.danger, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        ButtonRow { OutlinedButton(onClick = onDismiss) { Text("Close") } }
    }
}

/**
 * Asks TMDB about [key] before keeping it (one light request), and says how it went: a key TMDB
 * refuses isn't saved; one that can't be checked now (TMDB unreachable) is saved and checked when
 * posters next load. Saved, it's copied to every linked TV. The key itself is never logged.
 */
private suspend fun saveTmdbKey(context: android.content.Context, vm: MainViewModel, key: String) {
    vm.say("Checking the key with TMDB…")
    val check = Tmdb.check(key)
    if (check == Tmdb.KeyCheck.REFUSED) {
        vm.say(Tmdb.REFUSED_WORDS)
        return
    }
    withContext(Dispatchers.IO) { SharedKeys.set(context, SharedKey.TMDB) { Tmdb.saveKey(context, key) } }
    vm.say(if (check == Tmdb.KeyCheck.ACCEPTED) "TMDB key saved. Posters update on every linked TV." else Tmdb.UNCHECKED_WORDS)
}

/** Signs in once before saving, so a wrong password is caught now rather than at the next check. */
private fun addMail(
    context: android.content.Context, vm: MainViewModel,
    provider: MailProvider, email: String, password: String, host: String?, done: () -> Unit,
) {
    vm.say("Checking ${provider.label}…")
    kotlinx.coroutines.MainScope().launch {
        try {
            val account = MailAccounts.add(context, provider, email, password, host, null)
            try {
                MailClient.test(account)
            } catch (e: Exception) {
                MailAccounts.remove(context, account.id)
                throw e
            }
            vm.say("Added $email")
            done()
        } catch (e: Exception) {
            vm.say(e.message ?: "Couldn’t add that account")
        }
    }
}

/** Sample sign-ins for the UI gallery, which has no Google (or Keystore). Never set in the app. */
internal object SettingsSamples {
    var signIns: Map<GoogleAuth.Grant, GoogleAuth.SignIn>? = null
}

/** Pages Settings can be opened at from elsewhere ([openSettingsAt]). */
internal enum class SettingsAt { ACCOUNTS, KEYS, DEVICES, PHONES, STORAGE }

/**
 * A page asked for from elsewhere: taken by Settings as it comes on screen, or at once when it's on
 * screen already (Search's Open Keys over Settings). Taken once: it never opens Settings at that page
 * again later, by surprise.
 */
internal object SettingsRequests {
    private val _asked = kotlinx.coroutines.flow.MutableStateFlow<SettingsAt?>(null)
    /** The page waiting to be opened; null when none is. */
    val asked: kotlinx.coroutines.flow.StateFlow<SettingsAt?> = _asked
    // The row of that page that takes the focus (its title), for a way back to the row that was pressed; null:
    // the page's first, as usual. Set with every page asked for, so it never goes with another page.
    @Volatile private var row: String? = null
    fun ask(page: SettingsAt, row: String? = null) { this.row = row; _asked.value = page }
    fun take(): SettingsAt? = _asked.getAndUpdate { null }
    /** The page waiting and the row asked for with it (null: none), taken once. */
    fun takeWithRow(): Pair<SettingsAt, String?>? = take()?.let { it to row }
}

/**
 * Opens Settings at [page] (Accounts, or Keys & sign-out under it), from another screen. [row]: the row there
 * that takes the focus (its title); none, the page's first.
 */
internal fun openSettingsAt(vm: MainViewModel, page: SettingsAt, row: String? = null) {
    SettingsRequests.ask(page, row)
    vm.show(Screen.SETTINGS)
}

/** The pages from the first one down to [page]: Back walks up them. */
private fun pathTo(page: SettingsAt): List<SettingsPage> = when (page) {
    SettingsAt.ACCOUNTS -> listOf(SettingsPage.ACCOUNTS)
    SettingsAt.KEYS -> listOf(SettingsPage.ACCOUNTS, SettingsPage.KEYS)
    SettingsAt.DEVICES -> listOf(SettingsPage.DEVICES)
    SettingsAt.PHONES -> listOf(SettingsPage.DEVICES, SettingsPage.PHONES)
    SettingsAt.STORAGE -> listOf(SettingsPage.STORAGE)
}

/**
 * The phone screen (Connect your phone), opened from Settings at [from]: Back and Done there come back to that page
 * ([PhoneScreen]), not to the side menu (and Settings then at its first page). [row]: the row that opened it (its
 * title), which takes the focus again there.
 */
internal fun openPhoneScreen(vm: MainViewModel, from: SettingsAt, row: String) {
    PhoneScreen.from = from
    PhoneScreen.row = row
    vm.show(Screen.TRANSFER)
}

/** Where the phone screen was last opened from in Settings: where its Back and Done go, and the row that opened it there. */
internal object PhoneScreen {
    @Volatile var from: SettingsAt = SettingsAt.DEVICES
    @Volatile var row: String? = null
}

/** The pages of Settings: the first, and the ones opened from it. */
private enum class SettingsPage(val title: String, val icon: ImageVector, val about: String) {
    HOME("Settings", Sym.Settings, ""),
    HEALTH("TV health", Sym.Activity, "How every TV in the house is doing: sign-ins, updates, crashes and space."),
    /** One TV's report; its title is the TV's name. */
    HEALTH_TV("", Sym.Tv, ""),
    ACCOUNTS("Accounts", Sym.AccountCircle, "Google Drive, Photos, Calendar, cameras and mail."),
    MAIL("Mail", Sym.Email, "The mail accounts the Command Center shows."),
    KEYS("Keys & sign-out", Sym.Key, "The keys from Google and TMDB, and signing out."),
    LOOK("Appearance", Sym.DarkMode, "Light or dark, a background photo, the cameras on Home, frame-rate matching and subtitle size."),
    SCREENSAVER("Screensaver", Sym.Slideshow, "A slideshow of your photos when the TV sits idle."),
    DEVICES("TVs & phones", Sym.Tv, "This TV’s name, your phones and the other TVs in the house."),
    PHONES("Phones", Sym.Smartphone, "Phones connected to this TV."),
    TVS("Other TVs", Sym.Link, "Link TVs to see what each one is playing and watch together."),
    STORAGE("Storage & apps", Sym.Storage, "Drives, files by type, apps, iCloud and video calls."),
    UPDATES("Updates", Sym.SystemUpdate, "New versions of Woodruff Family."),
    ADVANCED("Advanced", Sym.Tune, "Smoothness, app code, alerts, permissions, pairing and credits."),
}

/**
 * One row. A row that [opens] a page shows a chevron; any other runs [onClick]. [spaced]: a gap
 * above it. [about] and [detail] show on the right while the row has the focus, with [inside] (or
 * the rows of the page it opens) listed under them. [attention]: its value needs someone to act
 * ("Sign-in ended", "Needs attention"), in amber. [tv]: the TV a health row is about ("this" or a
 * linked TV's id).
 */
private class SettingItem(
    val icon: ImageVector, val title: String, val value: String? = null,
    val detail: String? = null, val danger: Boolean = false,
    val opens: SettingsPage? = null, val spaced: Boolean = false, val about: String? = null,
    val attention: Boolean = false, val tv: String? = null, val inside: List<SettingItem>? = null,
    val onClick: () -> Unit = {},
) {
    /** Whether this is the row that opened [left] (for a TV's report, the one for [reportFor]): it takes the focus back after Back. */
    fun reopens(left: SettingsPage?, reportFor: String): Boolean =
        opens != null && opens == left && (left != SettingsPage.HEALTH_TV || tv == reportFor)
}

/**
 * A sign-in's row on Accounts: its [state] in words ([signInWords]), amber when it needs someone,
 * and what OK does then: [ended] when Google ended it, the keys text when Google refuses the keys.
 */
private fun accountItem(
    icon: ImageVector, title: String, grant: GoogleAuth.Grant, state: GoogleAuth.SignIn, about: String, ended: String, onClick: () -> Unit,
) = SettingItem(
    icon, title, signInWords(grant, state), attention = state.needsAttention, onClick = onClick,
    about = when (state) {
        GoogleAuth.SignIn.ENDED -> ended
        GoogleAuth.SignIn.KEYS_REFUSED -> "Google doesn’t accept the Client ID or secret saved on this TV. OK opens Keys & sign-out to fix them."
        else -> about
    },
)

/** A row of a TV's health report ([HealthRow]) as a Settings row. */
private fun healthItem(r: HealthRow, onClick: () -> Unit) = SettingItem(
    r.icon.symbol(), r.title, r.value, detail = r.detail, danger = r.danger, spaced = r.spaced, about = r.about,
    attention = r.attention, onClick = onClick,
)

private fun RowIcon.symbol(): ImageVector = when (this) {
    RowIcon.CHECK_CIRCLE -> Sym.CheckCircle
    RowIcon.ALERT_CIRCLE -> Sym.AlertCircle
    RowIcon.TV -> Sym.Tv
    RowIcon.LINK_OFF -> Sym.LinkOff
    RowIcon.LINK -> Sym.Link
    RowIcon.UPDATE -> Sym.SystemUpdate
    RowIcon.DRIVE -> Sym.AddToDrive
    RowIcon.PHOTOS -> Sym.PhotoLibrary
    RowIcon.CALENDAR -> Sym.Event
    RowIcon.CAMERAS -> Sym.Videocam
    RowIcon.DOORBELL -> Sym.NotificationsActive
    RowIcon.INFO -> Sym.Info
    RowIcon.INSTALL -> Sym.InstallMobile
    RowIcon.POP_UPS -> Sym.OpenInNew
    RowIcon.POWER -> Sym.PowerSettingsNew
    RowIcon.STORAGE -> Sym.Storage
    RowIcon.KEY -> Sym.Key
    RowIcon.REFRESH -> Sym.Refresh
    RowIcon.ACTIVITY -> Sym.Activity
}

/**
 * Sample TV health for the UI gallery: this TV's report and the linked TVs as health pages show
 * them, instead of asking any TV (no network in the gallery). Never set outside it.
 */
internal object HealthSamples {
    var thisReport: HealthReport? = null
    var linked: List<Pair<LinkedTv, TvHealthView>>? = null
}

/** The row that opens [page], named and pictured like the page. */
private fun opener(page: SettingsPage, value: String?, spaced: Boolean = false) =
    SettingItem(page.icon, page.title, value, opens = page, spaced = spaced, about = page.about)

private fun onOff(on: Boolean) = if (on) "On" else "Off"

/**
 * What the rows show from storage and from Android: keys and sign-ins (the encrypted store), this
 * TV's switches (settings files) and permissions (asked of Android's services).
 */
private data class SettingsFacts(
    val clientId: String?, val configured: Boolean, val connected: Boolean,
    val nestProject: String?, val nestConnected: Boolean, val photosConnected: Boolean, val tmdbSet: Boolean,
    /**
     * Whether the Client ID and the cameras' project are saved, read or not ([clientId] and [nestProject] are null
     * while they can't be read just now), and whether any Google key can't be ([keysLater]: the Keystore still waking).
     */
    val clientIdSaved: Boolean, val nestProjectSaved: Boolean, val keysLater: Boolean,
    /** Each sign-in as Accounts says it (ended, keys refused…). */
    val drive: GoogleAuth.SignIn, val photos: GoogleAuth.SignIn, val calendar: GoogleAuth.SignIn, val cameras: GoogleAuth.SignIn,
    /** TMDB turned the saved key down (as posters loaded). */
    val tmdbRefused: Boolean,
    val tvName: String, val autoStart: Boolean, val autoUpdate: Boolean, val testTv: Boolean,
    val seesOtherApps: Boolean, val accounts: List<MailAccount>, val overlay: Boolean,
    // This TV's own switches: nothing on the phone shows them, so changing one only refreshes this screen.
    val shareProgress: Boolean, val shareProblem: String?, val shareSignIn: Boolean,
    val chime: Boolean, val matchFrameRate: Boolean, val doorbell: com.woodruff.tvexplorer.nest.DoorbellAlerts,
    val subtitleSize: com.woodruff.tvexplorer.player.SubtitleSize,
)

/** Reads [SettingsFacts]: about 20 reads, two of them calls into Android's services. */
private fun readFacts(context: android.content.Context): SettingsFacts {
    TvLinks.load(context) // the linked TVs, from the encrypted store (once per app run)
    return SettingsFacts(
        clientId = GoogleAuth.clientId(context),
        configured = GoogleAuth.isConfigured(context),
        connected = GoogleAuth.isConnected(context),
        nestProject = GoogleAuth.nestProject(context),
        clientIdSaved = GoogleAuth.hasClientId(context),
        nestProjectSaved = GoogleAuth.hasNestProject(context),
        keysLater = GoogleAuth.keysUnreadableNow(context),
        nestConnected = GoogleAuth.isConnected(context, GoogleAuth.Grant.NEST),
        photosConnected = GoogleAuth.isConnected(context, GoogleAuth.Grant.PHOTOS),
        tmdbSet = Tmdb.hasKey(context),
        drive = SettingsSamples.signIns?.get(GoogleAuth.Grant.DRIVE) ?: GoogleAuth.signIn(context, GoogleAuth.Grant.DRIVE),
        photos = SettingsSamples.signIns?.get(GoogleAuth.Grant.PHOTOS) ?: GoogleAuth.signIn(context, GoogleAuth.Grant.PHOTOS),
        calendar = SettingsSamples.signIns?.get(GoogleAuth.Grant.CALENDAR) ?: GoogleAuth.signIn(context, GoogleAuth.Grant.CALENDAR),
        cameras = SettingsSamples.signIns?.get(GoogleAuth.Grant.NEST) ?: GoogleAuth.signIn(context, GoogleAuth.Grant.NEST),
        tmdbRefused = Tmdb.refused(context),
        tvName = TvLinks.name(context),
        autoStart = AutoStart.enabled(context),
        autoUpdate = Updater.autoEnabled(context),
        testTv = Updater.isTestTv(context),
        seesOtherApps = NowPlaying.canSeeOtherApps(context),
        accounts = MailAccounts.list(context),
        overlay = Settings.canDrawOverlays(context),
        shareProgress = FamilySync.enabled(context),
        shareProblem = FamilySync.problem(context),
        shareSignIn = FamilySync.needsNewSignIn(context),
        chime = Chime.enabled(context),
        matchFrameRate = FrameRateMatch.enabled(context),
        doorbell = Doorbell.alerts(context),
        subtitleSize = com.woodruff.tvexplorer.player.SubtitleLook.size(context),
    )
}

/**
 * What Android says about the app's compiled code, from profileinstaller's own check a few seconds
 * after the app starts (waited for, so off the main thread). Android 9 and up can tell, except 11.
 */
private fun appCodeStatus(): String? {
    if (Build.VERSION.SDK_INT < 28) return "Not supported"
    val status = runCatching { ProfileVerifier.getCompilationStatusAsync().get(20, TimeUnit.SECONDS) }.getOrNull() ?: return null
    return when (val code = status.profileInstallResultCode) {
        ProfileVerifier.CompilationStatus.RESULT_CODE_COMPILED_WITH_PROFILE,
        ProfileVerifier.CompilationStatus.RESULT_CODE_COMPILED_WITH_PROFILE_NON_MATCHING -> "Compiled for speed"
        ProfileVerifier.CompilationStatus.RESULT_CODE_PROFILE_ENQUEUED_FOR_COMPILATION -> "Waiting for the TV to compile it"
        ProfileVerifier.CompilationStatus.RESULT_CODE_ERROR_UNSUPPORTED_API_VERSION -> "Not supported"
        else -> "Not installed (code $code)"
    }
}

private fun count(n: Int, one: String, none: String) = when (n) {
    0 -> none
    1 -> "1 $one"
    else -> "$n ${one}s"
}

private fun mask(s: String, keep: Int) = if (s.length <= keep) s else s.take(keep) + "…"

/** A key's row while its value isn't shown: "Saved" ([saved]: kept, if not readable just now) or "Not set". */
private fun savedOr(saved: Boolean) = if (saved) "Saved" else "Not set"

/** One page's rows. [focusOn]: the row that takes the focus as the page appears after a move. */
@Composable
private fun SettingsList(items: List<SettingItem>, focusOn: Int?, moves: Int, onOpen: (SettingItem) -> Unit, onFocused: (Int) -> Unit) {
    val focus = remember(items.size) { List(items.size) { FocusRequester() } }
    var focused by remember { mutableIntStateOf(0) }
    LaunchedEffect(moves) {
        if (focusOn == null) return@LaunchedEffect
        withFrameNanos {} // once the page is laid out
        (focus.getOrNull(focusOn) ?: focus.firstOrNull())?.let { runCatching { it.requestFocus() } }
    }
    // The focused row rests 40% of the way down, Apple TV style, the list gliding to keep it there on
    // the platter's own spring: the white platter and the rows under it move as one.
    val scroll = rememberScrollState()
    val platter = rememberFocusPlatter()
    PivotScroll(scroll, Pivot(fraction = 0.4f), TvMotion.Glide) {
        Column(
            Modifier.fillMaxSize()
                // Right opens a group too, like stepping into it.
                .onPreviewKeyEvent { e ->
                    val item = items.getOrNull(focused)
                    if (e.key == androidx.compose.ui.input.key.Key.DirectionRight && item?.opens != null) {
                        if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) onOpen(item)
                        true
                    } else false
                }
                .verticalScroll(scroll)
                // The one white platter, gliding from row to row: on the scrolling content, so it
                // scrolls with the rows; before the padding, so a grown first row's isn't cut off.
                .focusPlatterHost(platter, SettingRowShape, Palette.text)
                // A little room above the first row: the scrolling column clips at its top edge.
                .padding(top = 8.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEachIndexed { i, item ->
                SettingRow(
                    item,
                    platter,
                    // Before the row's own focus target, so it hears the row's focus.
                    Modifier.padding(top = if (item.spaced) 22.dp else 0.dp)
                        .focusRequester(focus[i])
                        .onFocusChanged { if (it.isFocused) { focused = i; onFocused(i) } },
                ) { if (item.opens != null) onOpen(item) else item.onClick() }
            }
        }
    }
}

/**
 * On the right: what the focused row ([hovered], on its page) is about. Only this reads the focus,
 * so moving it recomposes the panel alone. Until the page's row takes the focus, the row that will:
 * after Back, the one that opened the page [left]; as Settings comes on screen at a page with a row
 * asked for ([asked], its title), that row.
 */
@Composable
private fun AboutPanel(
    hovered: State<Pair<SettingsPage, Int>?>, here: SettingsPage, left: SettingsPage?, reportFor: String,
    rowsOf: (SettingsPage) -> List<SettingItem>, modifier: Modifier, asked: String? = null,
) {
    // The focused row, once the focus settles. A held arrow steps every 100 ms or so: while steps
    // come that close, the panel waits a little longer than the last gap, so it's rebuilt once the
    // focus stops, not for every row it passes. A single press shows at once.
    var rested by remember { mutableStateOf(hovered.value) }
    LaunchedEffect(hovered) {
        var lastMove = 0L
        snapshotFlow { hovered.value }.collectLatest { h ->
            val now = SystemClock.uptimeMillis()
            val gap = now - lastMove
            lastMove = now
            if (gap < 200) delay(gap + 50)
            rested = h
        }
    }
    val (p, i) = rested?.takeIf { it.first == here }
        ?: (here to rowsOf(here).indexOfFirst { if (asked != null) it.title == asked else it.reopens(left, reportFor) }.coerceAtLeast(0))
    // One panel at a time, each new one fading in. The fade is the layer's alpha, applied as it
    // draws: no second panel composed and no offscreen buffer, as a cross-fade had. The first panel
    // is there at once (the screen itself eases in).
    val shownOne = remember { BooleanArray(1) }
    val fade = remember(p, i) { Animatable(if (shownOne[0]) 0f else 1f) }
    LaunchedEffect(fade) {
        shownOne[0] = true
        fade.animateTo(1f, TvMotion.PageIn)
    }
    Box(modifier.graphicsLayer { alpha = fade.value; compositingStrategy = CompositingStrategy.ModulateAlpha }) {
        val item = rowsOf(p).getOrNull(i)
        if (item != null) SettingAbout(item, item.inside ?: item.opens?.let { rowsOf(it) })
    }
}

/**
 * The right side: what the focused row is about, Apple TV style. Its symbol, name and value, what
 * OK does, and for a group what's inside it (read only; the group opens with OK or Right).
 */
@Composable
private fun SettingAbout(item: SettingItem, inside: List<SettingItem>?) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        TvIcon(item.icon, size = 72.dp, tint = Palette.text)
        Text(item.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 18.dp))
        if (item.value != null) {
            Text(item.value, style = MaterialTheme.typography.titleMedium, color = if (item.attention) Palette.attention else Palette.muted, modifier = Modifier.padding(top = 4.dp))
        }
        if (item.about != null) {
            Text(item.about, style = MaterialTheme.typography.bodyLarge, color = Palette.muted, modifier = Modifier.padding(top = 14.dp).widthIn(max = 460.dp))
        }
        if (item.detail != null) {
            Text(item.detail, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp).widthIn(max = 460.dp))
        }
        if (!inside.isNullOrEmpty()) {
            Column(Modifier.padding(top = 26.dp).widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                inside.take(7).forEach { sub ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TvIcon(sub.icon, size = 20.dp, tint = Palette.muted)
                        Text(
                            sub.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 12.dp),
                        )
                        if (sub.value != null) {
                            Text(
                                sub.value, style = MaterialTheme.typography.bodyMedium, color = if (sub.attention) Palette.attention else Palette.muted,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 12.dp).widthIn(max = 200.dp),
                            )
                        }
                    }
                }
                if (inside.size > 7) Text("and ${inside.size - 7} more", style = MaterialTheme.typography.labelMedium, color = Palette.muted)
            }
        }
    }
}

/** A row's corners, and the platter's. */
private val SettingRowShape = RoundedCornerShape(14.dp)

/**
 * A row like the Apple TV's: plain until focused, then white with dark text. Sized as tv-material's
 * ListItem laid it out. The white is the list's [platter], gliding over from the row the focus left;
 * the row's text and symbols turn dark as it arrives, their dark copies fading in over the light ones
 * as layers, so taking or losing the focus recomposes and redraws nothing.
 */
@Composable
private fun SettingRow(item: SettingItem, platter: FocusPlatter, modifier: Modifier, onClick: () -> Unit) {
    val motion = rememberFocusMotionState()
    val text = Palette.text
    val onWhite = Palette.background
    // Red only off the focus: on the white platter it washes out, so it takes the row's dark text.
    val titleColor = if (item.danger) Palette.danger else text
    val titleTint = remember(motion, titleColor, onWhite) { FocusColor(motion, titleColor, onWhite) }
    // Values at 62 % in the dark theme, 70 % in the light (62 % measured 4.25:1 there, where the light
    // backdrop's blue glow is strongest); amber when they need someone. Dark on the white focus.
    val valueRest = if (item.attention) Palette.attention else text.copy(alpha = if (Palette.light) 0.70f else 0.62f)
    val valueTint = remember(motion, valueRest, onWhite) { FocusColor(motion, valueRest, onWhite.copy(alpha = 0.62f)) }
    TvCard(
        onClick = onClick,
        shape = SettingRowShape,
        modifier = modifier,
        motion = motion,
        focusedScale = TvMotion.RowScale,
        color = Color.Transparent,
        platter = platter,
    ) {
        Row(Modifier.defaultMinSize(minHeight = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            // Plain symbols in the row's color (dark on the white focus), Apple style, a little faded.
            Box(Modifier.padding(end = 8.dp).size(32.dp), contentAlignment = Alignment.Center) {
                FocusTintIcon(item.icon, motion, text.copy(alpha = 0.8f), onWhite.copy(alpha = 0.8f), size = 26.dp)
            }
            FadingText(
                item.title, titleTint, Modifier.weight(1f), style = LocalTextStyle.current.merge(MaterialTheme.typography.titleMedium),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (item.value != null || item.opens != null) {
                Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (item.value != null) {
                        FadingText(
                            item.value, valueTint, Modifier.widthIn(max = 200.dp), style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (item.opens != null) {
                        FocusTintIcon(Sym.ChevronRight, motion, text.copy(alpha = 0.5f), onWhite.copy(alpha = 0.5f), size = 22.dp, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
    }
}


/**
 * Apple offers no way for Android apps to sign in to iCloud, so this explains the reliable route:
 * the iPhone's own file picker can upload straight from iCloud Drive and Photos to "Send files".
 */
@Composable
private fun ICloudDialog(onDismiss: () -> Unit, onStart: () -> Unit) {
    DialogFrame("iCloud on your TV", onDismiss, width = 640) {
        Text(
            "iCloud Mail: add it in Settings → Mail with an app-specific password from account.apple.com.\n\n" +
                "iCloud Drive and Photos: Apple doesn’t offer Android apps a way to sign in to iCloud Drive, so send files from your iPhone or iPad:",
            color = Palette.muted,
        )
        listOf(
            "1.  Choose Start below to show the Phone QR code.",
            "2.  Scan it with the iPhone Camera app (once: it stays paired).",
            "3.  In Files, tap +, then Upload Photos or Files, and choose iCloud Drive or your photo library.",
            "4.  Files land in the folder you picked, ready to play here.",
        ).forEach { Text(it) }
        ButtonRow {
            OutlinedButton(onClick = onDismiss) { Text("Close") }
            TvButton(onClick = onStart) { Text("Start") }
        }
    }
}
