package com.mahmoudkokeh.kokremote.ui.s2

import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.hid.*
import com.mahmoudkokeh.kokremote.ui.theme.*
import com.mahmoudkokeh.kokremote.lan.supportsLanText
import com.mahmoudkokeh.kokremote.input.RemoteControlState
import com.mahmoudkokeh.kokremote.input.RemoteInput
import kotlinx.coroutines.flow.collect

private const val MaxLocalDraft = 8192

@Composable
internal fun KeyboardScreen(
    state: RemoteControlState,
    controller: RemoteInput,
    inputAllowed: Boolean,
    interruption: Int,
    selectedMode: TypingMode,
    changeMode: (TypingMode) -> Unit,
    layout: HostKeyboardLayout,
    previousHost: Boolean,
    onConnect: () -> Unit,
    onSettings: () -> Unit,
    onBack: () -> Unit,
) {
    val owner = remember(controller, state.session, state.keyboard, inputAllowed, interruption) {
        if (inputAllowed && state.keyboard) controller.openKeyboardInput(state.session) else null
    }
    var draft by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val mode = if (draft.text.length > MaxLocalDraft) TypingMode.Manual else selectedMode
    var live by remember(owner, layout) { mutableStateOf(TextFieldValue()) }
    var committed by remember(owner, layout) { mutableStateOf("") }
    var armed by remember(owner) { mutableIntStateOf(0) }
    var status by rememberSaveable { mutableStateOf(KeyboardSubmission.Idle) }
    var submissionOwner by remember { mutableStateOf<KeyboardInput?>(null) }
    var manualSubmission by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<Int?>(null) }
    var clipboardToSend by remember(owner) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val connected = state.keyboard
    val busy = status == KeyboardSubmission.Sending

    DisposableEffect(owner) {
        onDispose { if (owner != null) controller.cancelKeyboard(owner, leaving = true) }
    }
    LaunchedEffect(submissionOwner) {
        val sendingOwner = submissionOwner
        if (sendingOwner == null && status == KeyboardSubmission.Sending) status = KeyboardSubmission.Cancelled
        sendingOwner?.submission?.collect { result ->
            if (result != KeyboardSubmission.Idle) {
                if (result == KeyboardSubmission.Submitted && manualSubmission) draft = TextFieldValue()
                status = result
            }
        }
    }

    fun useManual(text: String, reason: Int) {
        val combined = if (draft.text.isEmpty() || text.isEmpty()) draft.text + text else draft.text + "\n" + text
        draft = TextFieldValue(combined, TextRange(combined.length))
        changeMode(TypingMode.Manual)
        clipboardToSend = null
        live = TextFieldValue()
        committed = ""
        message = reason
    }

    fun submitText(text: String, manual: Boolean) {
        if (busy || owner == null || owner.submission.value == KeyboardSubmission.Sending || text.isEmpty()) return
        if (text.length > MAX_KEYBOARD_TEXT) {
            message = R.string.keyboard_send_limit
            return
        }
        val strokes = if (controller.unicodeText) emptyList() else layout.encode(text)
        if (strokes == null || controller.unicodeText && !supportsLanText(text)) {
            if (manual) message = R.string.keyboard_unsupported
            else useManual(text, R.string.keyboard_unsupported)
            return
        }
        val sent = if (controller.unicodeText) controller.submitText(owner, text, bulk = true)
        else controller.submitKeyboard(owner, strokes, bulk = true)
        if (!sent) {
            message = R.string.keyboard_queue_busy
            return
        }
        manualSubmission = manual
        message = null
        status = KeyboardSubmission.Sending
        submissionOwner = owner
        committed = ""
        live = TextFieldValue()
    }

    fun leave(next: () -> Unit) {
        if (owner != null) controller.cancelKeyboard(owner, leaving = true)
        next()
    }

    KeyboardContent(
        state = state, connected = connected, previousHost = previousHost, mode = mode, layout = layout,
        unicodeText = controller.unicodeText,
        value = if (mode == TypingMode.Live) live else draft,
        remoteEnabled = owner != null, busy = busy, status = status, notice = message,
        modifiers = armed, clipboardToSend = clipboardToSend,
        onMode = { next ->
            if (next != mode && !busy) {
                clipboardToSend = null
                if (next == TypingMode.Live && draft.text.length > MaxLocalDraft) {
                    message = R.string.keyboard_draft_limit
                } else {
                    val composing = live.composition?.let { live.text.substring(it.min, it.max) }.orEmpty()
                    if (next == TypingMode.Manual && composing.isNotEmpty()) {
                        useManual(composing, R.string.keyboard_composition_local)
                    } else {
                        changeMode(next)
                        message = null
                        live = TextFieldValue()
                        committed = ""
                    }
                    status = KeyboardSubmission.Idle
                }
            }
        },
        onEdit = edit@{ next ->
            if (busy) return@edit
            if (mode == TypingMode.Manual) {
                if (next.text.length <= maxOf(MaxLocalDraft, draft.text.length)) {
                    if (next.text != draft.text) {
                        message = null
                        status = KeyboardSubmission.Idle
                    }
                    draft = next
                } else message = R.string.keyboard_draft_limit
                return@edit
            }
            if (owner == null) return@edit
            if (next.text.length > MAX_KEYBOARD_TEXT) {
                message = R.string.keyboard_live_limit
                return@edit
            }
            val edit = liveKeyboardEdit(committed, live, next, layout, controller.unicodeText)
            if (next.text != live.text || edit is LiveKeyboardEdit.Send) status = KeyboardSubmission.Idle
            live = next
            when (edit) {
                LiveKeyboardEdit.Local -> Unit
                is LiveKeyboardEdit.Send -> {
                    val text = edit.unicode
                    val sent = if (text != null) controller.submitText(owner, text, bulk = false)
                    else controller.submitKeyboard(owner, edit.strokes)
                    if (sent) {
                        committed = edit.committed
                        message = null
                    } else {
                        val local = edit.committed.removePrefix(committed)
                        useManual(local, R.string.keyboard_live_queue)
                    }
                }
                is LiveKeyboardEdit.Manual -> useManual(
                    edit.text,
                    if (edit.reason == LiveKeyboardEdit.Manual.Reason.Unsupported) R.string.keyboard_unsupported
                    else R.string.keyboard_live_edit,
                )
            }
        },
        onClear = {
            if (mode == TypingMode.Manual) draft = TextFieldValue() else {
                live = TextFieldValue()
                committed = ""
            }
            message = null
            status = KeyboardSubmission.Idle
        },
        onPaste = paste@{
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            val clip = clipboard?.primaryClip
            val pasted = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
            if (pasted.isNullOrEmpty()) {
                message = R.string.keyboard_empty_clipboard
                return@paste
            }
            if (pasted.length > MaxLocalDraft) {
                message = R.string.keyboard_draft_limit
                return@paste
            }
            if (mode == TypingMode.Live) {
                if (pasted.length > MAX_KEYBOARD_TEXT) useManual(pasted, R.string.keyboard_send_limit)
                else clipboardToSend = pasted
            } else {
                val start = draft.selection.min
                val text = draft.text.replaceRange(start, draft.selection.max, pasted)
                if (text.length <= MaxLocalDraft) {
                    draft = TextFieldValue(text, TextRange(start + pasted.length))
                    message = null
                    status = KeyboardSubmission.Idle
                } else message = R.string.keyboard_draft_limit
            }
        },
        onClipboardConfirm = { text ->
            clipboardToSend = null
            if (text != null) submitText(text, manual = false)
        },
        onSend = { submitText(draft.text, manual = true) },
        onCancel = { if (owner != null) controller.cancelKeyboard(owner) },
        onModifier = { armed = armed xor it },
        onReleaseModifiers = { armed = 0 },
        onKey = key@{ code, repeatingModifiers ->
            if (owner == null) return@key null
            val mask = repeatingModifiers ?: armed
            val accepted = controller.submitKeyboard(owner, listOf(KeyboardStroke(code, mask)), repeat = repeatingModifiers != null)
            if (!accepted) {
                if (repeatingModifiers == null) message = R.string.keyboard_queue_busy
                return@key null
            }
            if (repeatingModifiers == null) {
                armed = 0
                if (mode == TypingMode.Live) {
                    live = TextFieldValue()
                    committed = ""
                }
            }
            mask
        },
        onConnect = { leave(onConnect) }, onSettings = { leave(onSettings) }, onBack = { leave(onBack) },
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun KeyboardContent(
    state: RemoteControlState,
    connected: Boolean,
    previousHost: Boolean,
    mode: TypingMode,
    layout: HostKeyboardLayout,
    value: TextFieldValue,
    remoteEnabled: Boolean,
    unicodeText: Boolean = false,
    busy: Boolean = false,
    status: KeyboardSubmission = KeyboardSubmission.Idle,
    notice: Int? = null,
    modifiers: Int = 0,
    clipboardToSend: String? = null,
    onMode: (TypingMode) -> Unit = {},
    onEdit: (TextFieldValue) -> Unit = {},
    onClear: () -> Unit = {},
    onPaste: () -> Unit = {},
    onClipboardConfirm: (String?) -> Unit = {},
    onSend: () -> Unit = {},
    onCancel: () -> Unit = {},
    onModifier: (Int) -> Unit = {},
    onReleaseModifiers: () -> Unit = {},
    onKey: (HidKeyCode, Int?) -> Int? = { _, _ -> null },
    onConnect: () -> Unit = {},
    onSettings: () -> Unit = {},
    onBack: () -> Unit = {},
) {
    val imeVisible = WindowInsets.isImeVisible
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    val manual = mode == TypingMode.Manual
    val editable = !busy && (manual || remoteEnabled)
    val leave = {
        if (imeVisible) {
            keyboard?.hide()
            focus.clearFocus()
        } else onBack()
    }
    // Let Android handle Back while the IME is visible.
    BackHandler(enabled = !imeVisible) { onBack() }

    Column(Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding()
        .imePadding().padding(horizontal = KokSpacing.large)) {
        ComputerTopBar(R.string.mouse_keyboard, leave, settings = {
            onSettings()
            keyboard?.hide()
            focus.clearFocus(force = true)
        }, settingsLabel = R.string.keyboard_settings, titleSize = 26.sp)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(bottom = KokSpacing.large),
            verticalArrangement = Arrangement.spacedBy(KokSpacing.large),
        ) {
            if (!imeVisible || !connected) ComputerDeviceSummary(state, connected,
                if (state.wifi && state.connection == LinkState.CONNECTED && !connected) R.string.lan_input_denied
                else if (connected) R.string.connected else R.string.disconnected)
            if (!connected) {
                KokButton(stringResource(if (previousHost) R.string.mouse_reconnect else R.string.connect_device), {
                    onConnect()
                    keyboard?.hide()
                    focus.clearFocus(force = true)
                }, Modifier.heightIn(min = 48.dp))
            }
            if (!busy) KeyboardModeSelector(mode, onMode)
            KeyboardTextCard(
                mode, layout, value, editable, remoteEnabled, busy, status, notice, unicodeText,
                modifier = Modifier.focusRequester(field).onPreviewKeyEvent { event ->
                    val key = when (event.key) {
                        Key.Delete -> HidKeyCode.DELETE
                        Key.Backspace -> HidKeyCode.BACKSPACE.takeIf { value.text.isEmpty() }
                        else -> null
                    }
                    if (key == null || manual || !editable || value.composition != null ||
                        !value.selection.collapsed || value.selection.end != value.text.length
                    ) false else {
                        if (event.type == KeyEventType.KeyDown) onKey(key, null)
                        true
                    }
                },
                onEdit = onEdit, onClear = onClear, onPaste = onPaste, onSend = onSend, onCancel = onCancel,
            )
            if (clipboardToSend != null) {
                KokCard(Modifier.fillMaxWidth()) {
                    KeyboardLabel(R.string.keyboard_paste_confirm)
                    Text(kokText(clipboardToSend.take(160)), style = KokTypography.secondaryBody)
                    KokButton(stringResource(R.string.keyboard_send), { onClipboardConfirm(clipboardToSend) },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = remoteEnabled)
                    KokButton(stringResource(R.string.s3_cancel), { onClipboardConfirm(null) },
                        Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Text)
                }
            }
            KeyboardKeys(remoteEnabled && !busy, modifiers, onModifier, onReleaseModifiers, onKey)
        }
        if (!imeVisible) {
            KokButton(stringResource(R.string.keyboard_open_ime), {
                field.requestFocus()
                keyboard?.show()
            }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = editable)
        }
    }
}

@Composable
private fun KeyboardTextCard(
    mode: TypingMode, layout: HostKeyboardLayout, value: TextFieldValue, editable: Boolean,
    remoteEnabled: Boolean, busy: Boolean, status: KeyboardSubmission, notice: Int?, unicodeText: Boolean, modifier: Modifier,
    onEdit: (TextFieldValue) -> Unit, onClear: () -> Unit, onPaste: () -> Unit, onSend: () -> Unit, onCancel: () -> Unit,
) {
    val manual = mode == TypingMode.Manual
    val colors = KokTheme.colors
    val clipboard = LocalClipboard.current
    // The explicit Paste action owns reads. The editor can still copy its local selection.
    val writeOnlyClipboard = remember(clipboard) {
        object : Clipboard by clipboard {
            override suspend fun getClipEntry(): ClipEntry? = null
        }
    }
    KokCard(Modifier.fillMaxWidth()) {
        Text(kokText(if (unicodeText) stringResource(R.string.lan_unicode_text)
            else stringResource(R.string.keyboard_active_layout, hostLayoutLabel(layout))),
            style = KokTypography.secondaryBody, color = colors.secondaryText)
        CompositionLocalProvider(LocalClipboard provides writeOnlyClipboard) {
            OutlinedTextField(
                value = value, onValueChange = onEdit, readOnly = !editable,
                modifier = modifier.fillMaxWidth().heightIn(min = 88.dp),
                label = { KeyboardLabel(R.string.keyboard_editor) },
                maxLines = 4,
                textStyle = KokTypography.body.copy(color = colors.primaryText),
                keyboardOptions = KeyboardOptions(
                    imeAction = ImeAction.None,
                    autoCorrectEnabled = if (manual) null else false,
                ),
                shape = KokShapes.medium,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KokIconButton(R.drawable.ic_huge_delete01, stringResource(R.string.keyboard_clear), onClear,
                    enabled = !busy && value.text.isNotEmpty(), tint = colors.accent)
                if (manual) {
                    KokIconButton(KokIcons.clipboardPaste, stringResource(R.string.keyboard_paste),
                        onPaste, enabled = editable, tint = colors.accent)
                } else if (!busy) {
                    KokButton(stringResource(R.string.keyboard_paste_send), onPaste,
                        Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Text, enabled = editable)
                }
                if (busy) {
                    Spacer(Modifier.weight(1f))
                    KokButton(stringResource(R.string.s3_cancel), onCancel, Modifier.heightIn(min = 48.dp), style = KokButtonStyle.Outlined)
                }
            }
            if (manual && !busy) {
                KokButton(stringResource(R.string.keyboard_send), onSend, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    enabled = remoteEnabled && value.text.isNotEmpty())
            }
        }
        val submission = when (status) {
            KeyboardSubmission.Idle -> null
            KeyboardSubmission.Sending -> R.string.keyboard_sending
            KeyboardSubmission.Submitted -> R.string.keyboard_submitted
            KeyboardSubmission.Cancelled -> R.string.keyboard_cancelled
            KeyboardSubmission.Failed -> R.string.keyboard_failed
        }
        if (submission != null) Text(
            kokText(stringResource(submission)), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = KokTypography.secondaryBody,
            color = if (status == KeyboardSubmission.Failed) colors.error.foreground else colors.secondaryText,
        )
        val detail = notice ?: if (!manual && !busy) R.string.keyboard_live_help else null
        if (detail != null) Text(
            kokText(stringResource(detail)), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = KokTypography.secondaryBody, color = colors.secondaryText,
        )
    }
}

@Composable
internal fun KeyboardLabel(id: Int) {
    Text(kokText(stringResource(id)), style = KokTypography.body, color = KokTheme.colors.primaryText)
}

@Preview(widthDp = 360, heightDp = 760, showBackground = true)
@Composable
private fun KeyboardPreview() = KokTheme(KokMode.ComputerControl) {
    KeyboardContent(
        RemoteControlState(connection = LinkState.CONNECTED, name = "Laptop"),
        connected = true, previousHost = true, mode = TypingMode.Live, layout = HostKeyboardLayout.Us,
        value = TextFieldValue(), remoteEnabled = true,
    )
}
