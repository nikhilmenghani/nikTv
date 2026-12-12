package com.nikhil.niktv.discovery

import android.view.KeyEvent
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.niktv.ui.isTvLikeDevice

internal class PortalSearchActivation { var consumed = 0 }
internal val LocalPortalSearchTrace = staticCompositionLocalOf<((String) -> Unit)?> { null }

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun PortalSearchField(value: String, change: (String) -> Unit, label: String, modifier: Modifier,
    keyboardType: KeyboardType, activationRequest: Int = 0, editFinished: () -> Unit = {},
    editRequested: () -> Unit = {}, compact: Boolean = false, activationState: PortalSearchActivation? = null, submit: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val television = LocalContext.current.isTvLikeDevice(LocalConfiguration.current)
    val keyboard = LocalSoftwareKeyboardController.current
    val inlineClose = LocalInlineSearchClose.current
    val interactionSource = remember { MutableInteractionSource() }
    val fieldColors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.White,
        unfocusedBorderColor = Color(0xFF454B58), cursorColor = Color.White,
        focusedPlaceholderColor = Color.White.copy(alpha = .6f), unfocusedPlaceholderColor = Color.White.copy(alpha = .6f))
    val fieldShape = RoundedCornerShape(12.dp)
    val fieldHeight = with(LocalDensity.current) { if (compact) maxOf(36.dp, 16.sp.toDp() + 12.dp) else maxOf(48.dp, 18.sp.toDp() + 20.dp) }
    val ime = rememberPortalImeVisibility()
    val imeTarget = WindowInsets.imeAnimationTarget.getBottom(LocalDensity.current) > 0
    val view = LocalView.current
    val input = remember(view) { view.context.getSystemService(android.view.inputmethod.InputMethodManager::class.java) }
    var inputReady by remember { mutableStateOf(false) }
    DisposableEffect(view, editing) {
        inputReady = editing && input?.isAcceptingText == true
        val observer = view.viewTreeObserver
        val listener = android.view.ViewTreeObserver.OnPreDrawListener {
            inputReady = editing && input?.isAcceptingText == true
            true
        }
        if (editing) observer.addOnPreDrawListener(listener)
        onDispose { if (observer.isAlive) observer.removeOnPreDrawListener(listener) }
    }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val currentIme by rememberUpdatedState(ime)
    var sawIme by remember { mutableStateOf(false) }
    var sawImeWindow by remember { mutableStateOf(false) }
    var showRequested by remember { mutableStateOf(false) }
    var reopenKeyboard by remember { mutableStateOf(false) }
    var editSession by remember { mutableIntStateOf(0) }
    var activationKey by remember { mutableStateOf<Int?>(null) }
    val activation = activationState ?: remember { PortalSearchActivation() }
    val text = rememberTextFieldState(initialText = value)
    val currentChange by rememberUpdatedState(change)
    val currentValue by rememberUpdatedState(value)
    // Retain text, selection and composition in one editor. Acknowledgements
    // from the query owner must not replace a newer native edit.
    val pendingQueries = remember { ArrayDeque<String>() }
    LaunchedEffect(text) {
        snapshotFlow { text.text.toString() }.collect { query ->
            if (query != currentValue) {
                pendingQueries.addLast(query)
                currentChange(query)
            }
        }
    }
    LaunchedEffect(value) {
        if (value in pendingQueries) {
            while (pendingQueries.isNotEmpty() && pendingQueries.removeFirst() != value) Unit
        } else if (value != text.text.toString()) {
            pendingQueries.clear()
            text.setTextAndPlaceCursorAtEnd(value)
        }
    }
    val trace = LocalPortalSearchTrace.current
    val backAction = remember { mutableStateOf<() -> Unit>({}) }
    val backCallback = remember { object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { backAction.value() }
    } }
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(backDispatcher, lifecycleOwner) {
        backDispatcher?.addCallback(lifecycleOwner, backCallback)
        onDispose { backCallback.remove() }
    }
    SideEffect {
        trace?.invoke("state session=$editSession editing=$editing focus=$fieldFocused ime=$ime target=$imeTarget inputReady=$inputReady window=$windowFocused show=$showRequested sawIme=$sawIme sawWindow=$sawImeWindow")
    }
    fun stopEditing(returnControl: Boolean = false) {
        trace?.invoke("stop session=$editSession return=$returnControl")
        // readOnly ends the state-based field's own input session. Issuing an
        // additional global hide here can close a newer editor after navigation.
        editing = false; sawIme = false; sawImeWindow = false; showRequested = false
        backCallback.isEnabled = inlineClose != null
        activationKey = null
        if (returnControl) editFinished()
    }
    fun dismissEditing() {
        // Hide only the IME. The header owns the subsequent Back that closes
        // search; results and the query remain mounted after this one.
        stopEditing(returnControl = inlineClose == null)
    }
    fun handleBack(hideOnly: Boolean = editing && (currentIme || !sawIme)) {
        if (hideOnly) dismissEditing() else {
            stopEditing()
            inlineClose?.invoke() ?: editFinished()
        }
    }
    fun submitEditedQuery() {
        stopEditing()
        submit()
    }
    fun activate() {
        trace?.invoke("activate session=$editSession")
        editRequested()
        // Register ownership before a keyboard can become visible, including
        // when native Back follows OK before Compose's next side effects.
        backCallback.isEnabled = true
        reopenKeyboard = editing
        sawIme = false; sawImeWindow = false; showRequested = false
        activationKey = null
        editing = true; editSession++
    }
    LaunchedEffect(activationRequest) {
        if (activationRequest != activation.consumed && activationRequest > 0) activate()
        activation.consumed = activationRequest
    }
    LaunchedEffect(editing, editSession) {
        if (editing) {
            withFrameNanos { }
            if (editing) {
                val focused = requester.requestFocus()
                trace?.invoke("request session=$editSession accepted=$focused")
                showRequested = true
                // New editable sessions show through BasicTextField. Only an
                // explicit tap/OK on an already editable field needs show().
                if (reopenKeyboard) keyboard?.show()
            }
        }
    }
    LaunchedEffect(ime, imeTarget, editing, showRequested, inputReady) {
        when {
            !editing -> {
                sawIme = false
            }
            !showRequested -> Unit
            // Reattached headers can briefly inherit the previous editor's
            // keyboard insets. Only this editable session can own its dismissal.
            ime && imeTarget && inputReady -> sawIme = true
            // Visibility can pulse during IME handoff. It does not end the
            // editor's input session. Back and directional navigation do that.
            !ime && !imeTarget && sawIme -> showRequested = false
        }
    }
    // Fire TV's floating IME can leave ime insets at zero. Its real window
    // handoff still tells us when editing ended, before the next D-pad arrow.
    LaunchedEffect(windowFocused, editing, showRequested) {
        if (television && editing && showRequested) {
            if (!windowFocused) sawImeWindow = true
            else if (sawImeWindow) dismissEditing()
        }
    }
    // Back may arrive before the keyboard window attaches. Once attached,
    // intercept it before the IME so editing ends in the same key event, not
    // in a later inset-observation effect that could swallow the next arrow.
    SideEffect {
        backCallback.isEnabled = editing || inlineClose != null
        backAction.value = {
        trace?.invoke("back-dispatch editing=$editing ime=$currentIme saw=$sawIme")
        handleBack()
        }
    }
    var backHidesKeyboard by remember { mutableStateOf<Boolean?>(null) }
    BasicTextField(text, modifier.heightIn(min = fieldHeight).focusRequester(requester)
        .onFocusChanged {
            // First placement can report unfocused before the explicit edit
            // request acquires focus. Only a real focus loss ends that session.
            val lostFocus = fieldFocused && !it.isFocused
            fieldFocused = it.isFocused
            if (lostFocus) {
                activationKey = null
                if (editing) stopEditing()
            }
        }
        .onPreInterceptKeyBeforeSoftKeyboard { event ->
            if (event.key == Key.Back) trace?.invoke("back-key type=${event.type} editing=$editing ime=$currentIme")
            val direction = when (event.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
                KeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
                KeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
                KeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
                else -> null
            }
            if (!editing && direction != null) {
                // A cancelled IME may still be detaching. It has no ownership
                // of directional navigation once this editor is read-only.
                if (event.type == KeyEventType.KeyDown) {
                    if (currentIme) keyboard?.hide()
                    focusManager.moveFocus(direction)
                }
                true
            } else if (event.key == Key.Back && (editing || inlineClose != null)) {
                if (event.type == KeyEventType.KeyDown && backHidesKeyboard == null)
                    backHidesKeyboard = editing && (currentIme || !sawIme)
                if (event.type == KeyEventType.KeyUp) {
                    handleBack(backHidesKeyboard ?: (editing && (currentIme || !sawIme)))
                    backHidesKeyboard = null
                }
                true
            } else false
        }
        .onPreviewKeyEvent { event ->
            val direction = when (event.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
                KeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
                KeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
                KeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
                else -> null
            }
            val vertical = direction == FocusDirection.Up || direction == FocusDirection.Down
            if (direction != null && (vertical || !editing || television || !ime)) {
                // Read-only TextField still handles arrows as cursor movement.
                // Single-line editors have no vertical cursor movement. End
                // editing before moving out, including immediately after Back
                // when Android's IME visibility notification is still pending.
                // Horizontal keys remain cursor controls during active editing.
                if (event.type == KeyEventType.KeyDown) {
                    if (editing) stopEditing()
                    focusManager.moveFocus(direction)
                }
                true
            } else if (event.nativeKeyEvent.keyCode in setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                val code = event.nativeKeyEvent.keyCode
                when {
                    event.type == KeyEventType.KeyDown && !editing -> { activationKey = code; true }
                    event.type == KeyEventType.KeyUp && activationKey == code -> { activate(); true }
                    // Enter DOWN may submit and make the field read-only. Its
                    // matching UP belongs to that submission, not a new click.
                    event.type == KeyEventType.KeyUp && !editing -> true
                    else -> false
                }
            } else false
        }.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); activate() } },
        readOnly = !editing, lineLimits = TextFieldLineLimits.SingleLine, interactionSource = interactionSource,
        cursorBrush = SolidColor(Color.White), textStyle = LocalTextStyle.current.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Color.White),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Search,
            keyboardType = keyboardType, capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
            showKeyboardOnFocus = editing),
        onKeyboardAction = { submitEditedQuery() },
        decorator = TextFieldDecorator { inner ->
            OutlinedTextFieldDefaults.DecorationBox(value = text.text.toString(), innerTextField = inner, enabled = true,
                singleLine = true, visualTransformation = VisualTransformation.None, interactionSource = interactionSource,
                placeholder = { Text(label, maxLines = 1, fontSize = 13.sp, lineHeight = 18.sp,
                    overflow = TextOverflow.Ellipsis) }, colors = fieldColors,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = if (compact) 8.dp else 10.dp),
                container = { OutlinedTextFieldDefaults.Container(enabled = true, isError = false,
                    interactionSource = interactionSource, colors = fieldColors, shape = fieldShape,
                    focusedBorderThickness = 2.dp, unfocusedBorderThickness = 1.dp) })
        })
}
