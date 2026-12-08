package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import com.nikhil.niktv.data.ParentalControls
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.data.UserSyncStore
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.niktv.data.validParentalPin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ParentalPinPrompt(vm: NikTvViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, vm) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                vm.cancelParentalPin()
                vm.lockAdultContent()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    if (state.parentalPrompt != null) {
        val context = LocalContext.current
        var pin by remember { mutableStateOf("") }
        ParentalPinDialog(
            title = state.parentalPrompt!!,
            pin = pin,
            onPin = { entered ->
                pin = entered
                if (validParentalPin(entered) && ParentalControls.accepts(context, entered)) {
                    vm.submitParentalPin(entered)
                }
            },
            error = if (validParentalPin(pin) &&
                (state.parentalPinError || !ParentalControls.accepts(context, pin))) {
                "Incorrect PIN. Try again."
            } else null,
            dismiss = vm::cancelParentalPin,
            confirm = { vm.submitParentalPin(pin) }
        )
    }
}

@Composable
internal fun ParentalControlsSettings(profileId: String?, vm: NikTvViewModel = viewModel()) {
    val context = LocalContext.current
    val users = remember(context) { UserSyncStore.get(context) }
    val account by users.selectedAccount.collectAsStateWithLifecycle()
    val profiles by users.profiles.collectAsStateWithLifecycle(emptyList())
    val profile = profiles.firstOrNull { it.id == profileId }
    val owner = account?.let { id -> profile?.let { UserScope(id, it.id) } }
    if (owner == null) {
        Text("Choose a viewing profile first.", Modifier.padding(16.dp))
        return
    }
    val policy by remember(context, owner) { ParentalControls.observe(context, owner) }
        .collectAsStateWithLifecycle(initialValue = null)
    val rules = policy ?: return
    val scope = rememberCoroutineScope()
    val protectFocus = remember(owner) { FocusRequester() }
    val visibilityFocus = remember(owner) { FocusRequester() }
    val relockFocus = remember(owner) { FocusRequester() }
    val pinFocus = remember(owner) { FocusRequester() }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var returnFocus by remember(owner) { mutableStateOf<FocusRequester?>(null) }
    var changingPin by remember(owner) { mutableStateOf(false) }
    var saveError by remember(owner) { mutableStateOf<String?>(null) }
    LaunchedEffect(windowFocused, changingPin, owner) {
        if (windowFocused && !changingPin) {
            returnFocus?.requestFocus()
            returnFocus = null
        }
    }
    fun authorize(origin: FocusRequester, onAuthorized: () -> Unit) {
        origin.requestFocus()
        returnFocus = origin
        vm.authorizeParentalSettings(onAuthorized)
    }
    fun update(origin: FocusRequester, edit: suspend () -> Unit) {
        authorize(origin) {
            scope.launch {
                try {
                    if (users.selectedScope.value == owner) vm.lockAdultContent()
                    edit()
                    saveError = null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    saveError = "Could not save parental controls. Please try again."
                }
            }
        }
    }
    SettingsControlRow("Protect sensitive content", checked = rules.protectionEnabled,
        modifier = Modifier.focusRequester(protectFocus),
        onToggle = { enabled -> update(protectFocus) { ParentalControls.setProtection(context, owner, enabled) } },
        description = "Require a PIN for sensitive channels, movies and series on this profile.")
    SettingsControlRow("Show sensitive IPTV categories", checked = rules.showSensitiveIptv,
        modifier = Modifier.focusRequester(visibilityFocus),
        onToggle = { visible -> update(visibilityFocus) { ParentalControls.setCategoryVisibility(context, owner, visible) } },
        description = "Show sensitive categories and their titles when browsing or searching IPTV.")
    SettingsPickerRow("Lock again after", ParentalControls.relockOptions, rules.relockMinutes,
        { minutes -> update(relockFocus) { ParentalControls.setRelockMinutes(context, owner, minutes) } },
        "Sensitive content also locks when NikTV goes into the background.", Modifier.focusRequester(relockFocus))
    SettingsControlRow("Change shared PIN", description = "All profiles on this device use this PIN.",
        modifier = Modifier.focusRequester(pinFocus),
        onClick = { authorize(pinFocus) { changingPin = true } })
    saveError?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
    if (changingPin) {
        var pin by remember { mutableStateOf("") }
        var confirmation by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        ParentalPinDialog(
            title = "Change parental PIN",
            pin = pin,
            onPin = { pin = it; error = null },
            confirmation = confirmation,
            onConfirmation = { confirmation = it; error = null },
            error = error,
            dismiss = { changingPin = false },
            confirm = {
                if (pin != confirmation) error = "PINs do not match."
                else { vm.changeParentalPin(pin); changingPin = false }
            }
        )
    }
}

@Composable
internal fun ParentalPinDialog(
    title: String, pin: String, onPin: (String) -> Unit,
    error: String?, dismiss: () -> Unit, confirm: () -> Unit,
    confirmation: String? = null, onConfirmation: ((String) -> Unit)? = null,
    confirmLabel: String = if (confirmation == null) "Unlock" else "Save",
    pinLabel: String = if (confirmation == null) "PIN" else "New PIN",
    confirmationLabel: String = "Confirm new PIN",
    checking: Boolean = false, verificationError: String? = null, retry: (() -> Unit)? = null,
    offline: (() -> Unit)? = null, notice: String? = null,
    digitFocus: FocusRequester? = null, autoConfirm: Boolean = false
) {
    val defaultDigitFocus = remember { FocusRequester() }
    val firstDigit = digitFocus ?: defaultDigitFocus
    val cancelFocus = remember { FocusRequester() }
    var activeField by remember { mutableIntStateOf(0) }
    var retainConfirmation by remember { mutableStateOf(confirmation != null) }
    val showConfirmation = confirmation != null || retainConfirmation
    val blocked = checking || verificationError != null
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    LaunchedEffect(confirmation != null, blocked) {
        if (confirmation == null) {
            activeField = 0
            if (retainConfirmation && !blocked) firstDigit.requestFocus()
        }
        retainConfirmation = confirmation != null
    }
    val ready = validParentalPin(pin) && (confirmation == null || validParentalPin(confirmation))
    val submit by rememberUpdatedState(confirm)
    LaunchedEffect(pin, autoConfirm) {
        if (autoConfirm && confirmation == null && !blocked && validParentalPin(pin)) submit()
    }
    val input = remember { PinKeypadBuffer(pin, confirmation) }
    SideEffect { input.synchronize(pin, confirmation) }
    fun set(value: String) {
        val digits = input.replace(activeField, value)
        if (activeField == 1 && confirmation != null) onConfirmation?.invoke(digits) else onPin(digits)
    }
    fun current() = input.current(activeField)
    fun advance() {
        if (blocked) return
        if (activeField == 0 && confirmation != null && validParentalPin(input.current(0))) activeField = 1
        else if (validParentalPin(input.current(0)) && (confirmation == null || validParentalPin(input.current(1)))) confirm()
    }
    val keys = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"),
        listOf("Delete", "0", if (activeField == 0 && confirmation != null) "Next" else "OK"))
    AlertDialog(
        modifier = Modifier.widthIn(max = 460.dp).initialFocusEntry(if (blocked) cancelFocus else firstDigit)
            .onPreviewKeyEvent { event ->
                val keyCode = event.nativeKeyEvent.keyCode
                val number = when (keyCode) {
                    in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> keyCode - android.view.KeyEvent.KEYCODE_0
                    in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - android.view.KeyEvent.KEYCODE_NUMPAD_0
                    else -> null
                }
                when {
                    !blocked && number != null -> {
                        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) set(current() + number)
                        true
                    }
                    !blocked && keyCode == android.view.KeyEvent.KEYCODE_DEL -> {
                        if (event.type == KeyEventType.KeyDown) set(current().dropLast(1))
                        true
                    }
                    else -> false
                }
            },
        shape = RoundedCornerShape(16.dp), containerColor = androidx.compose.ui.graphics.Color(0xFF151922),
        titleContentColor = androidx.compose.ui.graphics.Color.White, textContentColor = androidx.compose.ui.graphics.Color.White,
        onDismissRequest = dismiss, title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (checking) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Checking GitHub for a saved password...", style = MaterialTheme.typography.bodySmall)
                }
                verificationError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (!blocked) {
                    @Composable fun field(label: String, value: String, index: Int) {
                        NikTvSecondaryActionButton({ activeField = index }, Modifier.fillMaxWidth().height(48.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), shape = RoundedCornerShape(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(label, style = MaterialTheme.typography.labelMedium,
                                    color = if (activeField == index) NikColors.primary else androidx.compose.ui.graphics.Color.LightGray)
                                Text((0 until 4).joinToString(" ") { if (it < value.length) "●" else "○" },
                                    style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                    field(pinLabel, pin, 0)
                    if (showConfirmation) field(confirmationLabel, confirmation.orEmpty(), 1)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    keys.forEachIndexed { row, digits ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            digits.forEachIndexed { column, digit ->
                                NikTvSecondaryActionButton({
                                    when (digit) { "Delete" -> set(current().dropLast(1)); "Next", "OK" -> advance(); else -> set(current() + digit) }
                                }, Modifier.weight(1f).height(44.dp)
                                    .then(if (row == 0 && column == 0) Modifier.focusRequester(firstDigit) else Modifier),
                                    contentPadding = PaddingValues(0.dp), shape = RoundedCornerShape(10.dp)) {
                                    Text(digit, style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NikTvSecondaryActionButton(dismiss, Modifier.weight(1f).height(44.dp).focusRequester(cancelFocus)) { Text("Cancel") }
                NikTvPrimaryActionButton({ if (blocked) retry?.invoke() else confirm() },
                    Modifier.weight(1f).height(44.dp), enabled = if (blocked) !checking && retry != null else ready) {
                    Text(if (blocked) "Retry" else confirmLabel)
                }
                if (!checking && verificationError != null && offline != null) NikTvSecondaryActionButton({ offline() },
                    Modifier.weight(1f).height(44.dp)) { Text("Offline") }
            }
        }
    )
}
