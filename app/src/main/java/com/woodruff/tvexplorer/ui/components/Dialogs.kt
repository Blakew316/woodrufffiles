package com.woodruff.tvexplorer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import com.woodruff.tvexplorer.ui.motion.AppMotion
import com.woodruff.tvexplorer.ui.motion.TvMotion
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.woodruff.tvexplorer.data.OpProgress
import com.woodruff.tvexplorer.remote.RemoteInput
import com.woodruff.tvexplorer.server.TransferService
import com.woodruff.tvexplorer.ui.motion.FocusPlatter
import com.woodruff.tvexplorer.ui.motion.PopUpName
import com.woodruff.tvexplorer.ui.motion.TintIcon
import com.woodruff.tvexplorer.ui.motion.dpadGate
import com.woodruff.tvexplorer.ui.motion.focusPlatterHost
import com.woodruff.tvexplorer.ui.motion.rememberFocusPlatter
import com.woodruff.tvexplorer.ui.theme.Palette
import com.woodruff.tvexplorer.util.Format

/**
 * Shared dialog frame: dark card, title, then content. Its window glides in and out (the app theme's
 * dialog animation, run by the system), so the card itself doesn't animate. A title longer than
 * [titleMaxLines] lines ends in an ellipsis.
 */
@Composable
fun DialogFrame(title: String, onDismiss: () -> Unit, width: Int = 520, titleMaxLines: Int = 2, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        // Android glides the dialog's window in (the theme's window animation), unless the TV has window
        // animations turned off: then the frame glides in itself, the same way (it can't glide out, as
        // its window is gone at once).
        val glideIn = remember { if (AppMotion.windowsAnimate || AppMotion.reduced) null else Animatable(0f) }
        LaunchedEffect(glideIn) { glideIn?.animateTo(1f, tween(TvMotion.PresentMs, easing = TvMotion.GlideEase)) }
        Surface(
            // A dialog's keys never pass MainActivity's gate for held arrows: this is the same gate.
            modifier = Modifier.dpadGate().width(width.dp).then(
                if (glideIn == null) Modifier
                else Modifier.graphicsLayer {
                    val p = glideIn.value
                    val s = TvMotion.DialogScale + (1f - TvMotion.DialogScale) * p
                    scaleX = s; scaleY = s
                    alpha = (p * TvMotion.PresentMs / TvMotion.PresentFadeMs).coerceIn(0f, 1f)
                },
            ),
            shape = RoundedCornerShape(28.dp),
            colors = SurfaceDefaults.colors(containerColor = Palette.glass),
            border = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(1.dp, Palette.rim), shape = RoundedCornerShape(28.dp)),
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = titleMaxLines, overflow = TextOverflow.Ellipsis)
                content()
            }
        }
    }
}

data class MenuAction(val label: String, val icon: ImageVector, val destructive: Boolean = false, val run: () -> Unit)

/**
 * The long-press / menu-key action list for a file or app. First entry gets focus. Its highlight
 * glides from action to action (a [FocusPlatter] in the list colours tv-material's ListItem had).
 * [titleMaxLines]: a title menu keeps its title to one line, so six rows still fit the screen.
 * [playsFirst]: Play/Pause runs the first row (a title menu's: it plays the title), as OK on it would.
 */
@Composable
fun ActionMenu(title: String, subtitle: String?, actions: List<MenuAction>, onDismiss: () -> Unit, titleMaxLines: Int = 2, playsFirst: Boolean = false) {
    val first = remember { FocusRequester() }
    val platter = rememberFocusPlatter()
    val scheme = MaterialTheme.colorScheme
    DialogFrame(title, onDismiss, width = 460, titleMaxLines = titleMaxLines) {
        if (subtitle != null) Text(subtitle, color = Palette.muted, style = MaterialTheme.typography.bodySmall)
        // Settings → Smoothness counts its frames as the menu's. (It draws nothing.)
        PopUpName("Menu")
        // Room above the first row and below the last: a focused row grows past them, and the
        // list clips there.
        LazyColumn(
            Modifier.focusPlatterHost(platter, ListRowShape, scheme.inverseSurface).then(
                if (!playsFirst || actions.isEmpty()) Modifier
                else Modifier.onKeyEvent { e ->
                    val code = e.nativeKeyEvent.keyCode
                    if (code != android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && code != android.view.KeyEvent.KEYCODE_MEDIA_PLAY) return@onKeyEvent false
                    if (e.nativeKeyEvent.action == android.view.KeyEvent.ACTION_UP) { onDismiss(); actions.first().run() }
                    true
                },
            ),
            contentPadding = PaddingValues(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(actions) { i, a ->
                PlatterListItem(
                    platter,
                    onClick = { onDismiss(); a.run() },
                    content = scheme.onSurface,
                    focusedContent = scheme.inverseOnSurface,
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                    leading = { tint -> TintIcon(a.icon, tint.soft) },
                    // Delete and the like stay red, on the platter too.
                    headline = { tint -> RowText(a.label, if (a.destructive) ColorProducer { Palette.danger } else tint.color) },
                )
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
fun ConfirmDialog(title: String, body: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val cancel = remember { FocusRequester() }
    DialogFrame(title, onDismiss) {
        Text(body, color = Palette.muted)
        ButtonRow {
            // Focus starts on Cancel so an accidental double-press of OK can't delete anything.
            TvOutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(cancel)) { Text("Cancel") }
            TvButton(onClick = { onDismiss(); onConfirm() }) { Text(confirmLabel) }
        }
    }
    LaunchedEffect(Unit) { runCatching { cancel.requestFocus() } }
}

/**
 * What a text box opens with selected: the name without its extension, the part people usually want to change.
 * [cursorAtEnd]: nothing, the cursor after a start that's typed on from ("imap."; selected as a name, "imap" was
 * typed over and its dot left behind the server's name). [selectAll]: all of it, for a value typed over whole
 * (a key ending ".com" kept that behind the new one).
 */
internal fun firstSelection(initial: String, cursorAtEnd: Boolean = false, selectAll: Boolean = false): TextRange {
    if (cursorAtEnd) return TextRange(initial.length)
    if (selectAll) return TextRange(0, initial.length)
    val stemEnd = initial.lastIndexOf('.').takeIf { it > 0 } ?: initial.length
    return TextRange(0, stemEnd)
}

/**
 * Single-line text entry; the on-screen keyboard opens when the field is clicked with OK, or type on the phone.
 * [cursorAtEnd] and [selectAll]: what's selected as it opens ([firstSelection]).
 * [allowBlank]: an emptied box confirms too, with no text (a search cleared by erasing its word); elsewhere an
 * empty box confirms nothing.
 */
@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    secret: Boolean = false,
    hint: String? = null,
    cursorAtEnd: Boolean = false,
    selectAll: Boolean = false,
    allowBlank: Boolean = false,
) {
    var value by remember { mutableStateOf(TextFieldValue(initial, firstSelection(initial, cursorAtEnd, selectAll))) }
    val field = remember { FocusRequester() }
    val submit = { if (allowBlank || value.text.isNotBlank()) { onDismiss(); onConfirm(value.text.trim()) } }
    DialogFrame(title, onDismiss) {
        if (hint != null) Text(hint, color = Palette.muted, style = MaterialTheme.typography.bodySmall)
        RemoteTextField(
            value = value,
            onValueChange = { value = it },
            label = title,
            secret = secret,
            onSubmit = submit,
            modifier = Modifier.fillMaxWidth(),
            textModifier = Modifier.focusRequester(field),
        )
        ButtonRow {
            TvOutlinedButton(onClick = onDismiss) { Text("Cancel") }
            TvButton(onClick = submit) { Text(confirmLabel) }
        }
    }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
}

/**
 * Where an arrow pressed on the phone's remote moves the focus from a text box; null for anything else. Compose
 * moves the focus off a text box only for a real remote: the phone's arrow has no device of its own behind it, so
 * it was taken for a keyboard's and moved the cursor, and the buttons under the box couldn't be reached from the
 * phone.
 */
internal fun phoneArrow(event: android.view.KeyEvent): FocusDirection? {
    if (event.action != android.view.KeyEvent.ACTION_DOWN) return null
    // As the phone's remote makes them (TvScreen.events): a keyboard's own arrows don't come from a D-pad.
    if (event.deviceId != android.view.KeyCharacterMap.VIRTUAL_KEYBOARD || event.source != android.view.InputDevice.SOURCE_DPAD) return null
    return when (event.keyCode) {
        android.view.KeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
        android.view.KeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
        android.view.KeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
        android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
        else -> null
    }
}

/**
 * A text box the phone can type into (Phone → Keyboard on the phone). While it's on screen it's
 * registered with [RemoteInput]; the newest or most recently focused box receives the typing.
 */
@Composable
fun RemoteTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    singleLine: Boolean = true,
    onSubmit: (() -> Unit)? = null,
    placeholder: String? = null,
    textModifier: Modifier = Modifier,
) {
    val id = remember { RemoteInput.newId() }
    val change by rememberUpdatedState(onValueChange)
    val submit by rememberUpdatedState(onSubmit)
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    DisposableEffect(id) {
        RemoteInput.register(id, label, secret, !singleLine, value.text)
        onDispose { RemoteInput.unregister(id) }
    }
    LaunchedEffect(value.text) { RemoteInput.updateText(id, value.text) }
    LaunchedEffect(id) {
        RemoteInput.typed.collect { t ->
            if (t.id != id) return@collect
            change(TextFieldValue(t.text, TextRange(t.text.length)))
            if (t.submit) submit?.invoke()
        }
    }
    Box(
        modifier
            .border(2.dp, if (focused) Palette.accent else Palette.surfaceHigh, RoundedCornerShape(10.dp))
            .padding(12.dp),
    ) {
        if (value.text.isEmpty() && placeholder != null) Text(placeholder, color = Palette.muted, fontSize = 20.sp)
        BasicTextField(
            value = value,
            onValueChange = { change(it) },
            singleLine = singleLine,
            textStyle = TextStyle(color = Palette.text, fontSize = 20.sp),
            cursorBrush = SolidColor(Palette.accent),
            keyboardOptions = KeyboardOptions(
                imeAction = if (singleLine) ImeAction.Done else ImeAction.Default,
                keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
            ),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardActions = KeyboardActions(onDone = { submit?.invoke() }),
            modifier = textModifier
                .fillMaxWidth()
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) RemoteInput.bringToFront(id)
                }
                // The phone's arrows move the focus off the box, as the TV's remote's do; with nothing that way
                // they move the cursor, as before.
                .onPreviewKeyEvent { e -> phoneArrow(e.nativeKeyEvent)?.let { focusManager.moveFocus(it) } ?: false },
        )
    }
}


@Composable
fun ProgressDialog(title: String, progress: OpProgress?, onCancel: () -> Unit) {
    val cancel = remember { FocusRequester() }
    DialogFrame(title, onDismiss = {}) {
        val fraction = progress?.let { if (it.totalBytes > 0) it.doneBytes.toFloat() / it.totalBytes else 0f } ?: 0f
        Text(progress?.currentName ?: "Preparing…", color = Palette.muted, maxLines = 1)
        UsageBar(fraction)
        if (progress != null && progress.totalBytes > 0) {
            val text = if (progress.label == "Deleting") "${progress.doneBytes} of ${progress.totalBytes} items"
            else "${Format.bytes(progress.doneBytes)} of ${Format.bytes(progress.totalBytes)}"
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
        TvOutlinedButton(onClick = onCancel, modifier = Modifier.focusRequester(cancel)) { Text("Cancel") }
    }
    LaunchedEffect(Unit) { runCatching { cancel.requestFocus() } }
}
