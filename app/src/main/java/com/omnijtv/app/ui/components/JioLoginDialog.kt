package com.omnijtv.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnijtv.app.player.RemoteKeyInterceptor
import com.omnijtv.app.server.EmbeddedJioTvGoService
import com.omnijtv.app.server.EmbeddedServerState
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp

/**
 * Reusable Jio OTP sign-in form used inside BOTH Onboarding Step 1 and Settings login dialog.
 * - Phones/Tablets: clean soft-keyboard inputs.
 * - Android TV: built-in D-pad numeric keypad with a large always-visible `+91` / OTP
 *   digit preview so the TV system keyboard NEVER covers or hides what you're typing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JioOtpLoginForm(
    serverUrl: String,
    embeddedServerState: EmbeddedServerState,
    isSourceBusy: Boolean,
    otpSentForNumber: String?,
    statusMessage: String?,
    onStartEmbeddedServer: () -> Unit,
    onSendJioOtp: (serverUrl: String, mobileNumber: String) -> Unit,
    onVerifyJioOtp: (serverUrl: String, mobileNumber: String, otp: String) -> Unit,
    onSyncJioTvGo: (serverUrl: String) -> Unit,
    onInputFocusChange: (Boolean) -> Unit = {},
    onRegisterTvKeyConsumer: (((Int) -> Boolean)?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isTv = LocalIsTv.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val sendOtpFocus = remember { FocusRequester() }
    val verifyOtpFocus = remember { FocusRequester() }

    var mobileInput by remember { mutableStateOf("") }
    var otpInput by remember { mutableStateOf("") }
    var lastDigitEventMs by remember { mutableLongStateOf(0L) }
    var lastDigitValue by remember { mutableStateOf<Int?>(null) }
    val consumedKeyCodes = remember { mutableSetOf<Int>() }

    DisposableEffect(Unit) {
        onInputFocusChange(true)
        // Clear any legacy Activity-level consumer; TV digits are now handled directly via
        // onPreviewKeyEvent inside this composable so Dialog windows work identically to Onboarding.
        onRegisterTvKeyConsumer(null)
        onDispose {
            onInputFocusChange(false)
            onRegisterTvKeyConsumer(null)
        }
    }

    val targetServerUrl = serverUrl.trim().ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL }
    val canConnect = targetServerUrl != EmbeddedJioTvGoService.LOCAL_SERVER_URL ||
        embeddedServerState is EmbeddedServerState.Running

    val (serverLabel, serverBorderColor) = when (embeddedServerState) {
        is EmbeddedServerState.Running -> "Built-in server ready" to OmniColors.PrimaryGold
        is EmbeddedServerState.Starting -> "Starting built-in server..." to OmniColors.PrimaryGold
        is EmbeddedServerState.Error -> "Server error: ${embeddedServerState.message}" to OmniColors.DangerRed
        EmbeddedServerState.Stopped -> "Built-in server stopped" to OmniColors.DangerRed
    }

    if (isTv) {
        // Android TV: side-by-side live digit preview + built-in D-pad keypad (NO floating IME!)
        val otpPhone = otpSentForNumber
        val enteringOtp = otpPhone != null
        val activeDigits = if (enteringOtp) otpInput else mobileInput
        val maxDigits = if (enteringOtp) 8 else 10

        val appendDigit: (Int) -> Unit = { d ->
            val now = android.os.SystemClock.uptimeMillis()
            // Guard against spurious hardware/IME double-fires for the exact same digit within 80ms
            if (d == lastDigitValue && (now - lastDigitEventMs) < 80L) {
                // Ignored duplicate bounce
            } else {
                lastDigitValue = d
                lastDigitEventMs = now
                if (enteringOtp) {
                    if (otpInput.length < maxDigits) otpInput += d.toString()
                } else {
                    if (mobileInput.length < maxDigits) mobileInput += d.toString()
                }
            }
        }
        val deleteLastDigit: () -> Unit = {
            lastDigitValue = null
            if (enteringOtp) {
                if (otpInput.isNotEmpty()) otpInput = otpInput.dropLast(1)
            } else {
                if (mobileInput.isNotEmpty()) mobileInput = mobileInput.dropLast(1)
            }
        }

        Row(
            modifier = modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    val keyCode = native.keyCode
                    val digit = RemoteKeyInterceptor.keyCodeToDigit(keyCode)
                    val isDelete = keyCode == android.view.KeyEvent.KEYCODE_DEL ||
                        keyCode == android.view.KeyEvent.KEYCODE_FORWARD_DEL
                    if (digit == null && !isDelete) return@onPreviewKeyEvent false

                    when (ev.type) {
                        KeyEventType.KeyDown -> {
                            consumedKeyCodes.add(keyCode)
                            if (native.repeatCount == 0) {
                                if (digit != null) appendDigit(digit) else deleteLastDigit()
                            }
                            true
                        }
                        KeyEventType.KeyUp -> consumedKeyCodes.remove(keyCode)
                        else -> false
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Server status + Always-visible huge readout + Actions
            Column(
                modifier = Modifier.weight(1.15f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ServerStatusBadge(
                    label = serverLabel,
                    borderColor = serverBorderColor,
                    isStarting = embeddedServerState is EmbeddedServerState.Starting,
                    showStartButton = embeddedServerState !is EmbeddedServerState.Running &&
                        embeddedServerState !is EmbeddedServerState.Starting,
                    onStart = onStartEmbeddedServer
                )

                StatusFeedbackBanner(statusMessage)

                // Always-visible live readout for mobile number OR OTP
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = OmniColors.Background,
                    border = BorderStroke(2.dp, OmniColors.PrimaryGold)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (otpPhone != null) {
                                "ENTER SMS OTP (••••${otpPhone.takeLast(4)})"
                            } else {
                                "JIO MOBILE NUMBER (${mobileInput.length}/10)"
                            },
                            color = OmniColors.TextMuted,
                            fontWeight = FontWeight.Bold,
                            fontSize = scaledSp(11.5f)
                        )
                        val displayText = if (otpPhone != null) {
                            val slotCount = maxOf(6, otpInput.length)
                            otpInput.padEnd(slotCount, '•').chunked(1).joinToString(" ")
                        } else {
                            val padded = mobileInput.padEnd(10, '_')
                            "+91  ${padded.substring(0, 5)} ${padded.substring(5, 10)}"
                        }
                        Text(
                            text = displayText,
                            color = if (activeDigits.isEmpty()) OmniColors.TextMuted else OmniColors.PrimaryGold,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = scaledSp(24f),
                            letterSpacing = scaledSp(1.0f),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (otpPhone != null) {
                        Button(
                            onClick = { onVerifyJioOtp(targetServerUrl, otpPhone, otpInput) },
                            enabled = !isSourceBusy && otpInput.length >= 4 && canConnect,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .height(46.dp)
                                .tvFocusRing(borderColor = Color.White),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.PrimaryGold,
                                contentColor = OmniColors.OnPrimaryGold,
                                disabledContainerColor = OmniColors.SurfaceElevated,
                                disabledContentColor = OmniColors.TextMuted
                            )
                        ) {
                            Text("Verify OTP & Load", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    Button(
                        onClick = { onSendJioOtp(targetServerUrl, mobileInput) },
                        enabled = !isSourceBusy && mobileInput.length == 10 && canConnect,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .height(46.dp)
                            .tvFocusRing(
                                borderColor = if (!enteringOtp) Color.White else OmniColors.PrimaryGold
                            ),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (!enteringOtp) OmniColors.PrimaryGold else OmniColors.SurfaceElevated,
                            contentColor = if (!enteringOtp) OmniColors.OnPrimaryGold else OmniColors.TextPrimary,
                            disabledContainerColor = OmniColors.SurfaceElevated,
                            disabledContentColor = OmniColors.TextMuted
                        )
                    ) {
                        Text(
                            text = if (enteringOtp) "Resend OTP" else "Send Jio OTP",
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    OutlinedButton(
                        onClick = { onSyncJioTvGo(targetServerUrl) },
                        enabled = !isSourceBusy && canConnect,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .height(46.dp)
                            .tvFocusRing(),
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Text("Sync Existing", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
                    }
                }

                if (isSourceBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = OmniColors.PrimaryGold,
                            strokeWidth = 2.dp
                        )
                        Text("Connecting & loading channels...", color = OmniColors.TextSecondary, fontSize = scaledSp(13f))
                    }
                }
            }

            // Right: Built-in TV D-pad Numeric Keypad (never triggers floating keyboard)
            Column(
                modifier = Modifier.weight(0.85f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val rows = listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9))
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { digit ->
                            TvLoginKeypadButton(
                                label = digit.toString(),
                                enabled = activeDigits.length < maxDigits,
                                onClick = { appendDigit(digit) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            lastDigitValue = null
                            if (enteringOtp) otpInput = "" else mobileInput = ""
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .tvFocusRing(shape = RoundedCornerShape(14.dp)),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Text("Clear", color = OmniColors.TextSecondary, fontWeight = FontWeight.Bold)
                    }
                    TvLoginKeypadButton(
                        label = "0",
                        enabled = activeDigits.length < maxDigits,
                        onClick = { appendDigit(0) },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = deleteLastDigit,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .tvFocusRing(shape = RoundedCornerShape(14.dp)),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Backspace,
                            contentDescription = "Backspace",
                            tint = OmniColors.TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        return
    }

    // Phones & Tablets: clean soft-keyboard layout
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = OmniColors.PrimaryGold,
        unfocusedBorderColor = OmniColors.BorderSubtle,
        focusedTextColor = OmniColors.TextPrimary,
        unfocusedTextColor = OmniColors.TextPrimary,
        focusedPlaceholderColor = OmniColors.TextMuted,
        unfocusedPlaceholderColor = OmniColors.TextMuted,
        focusedLabelColor = OmniColors.PrimaryGold,
        unfocusedLabelColor = OmniColors.TextSecondary,
        cursorColor = OmniColors.PrimaryGold,
        focusedContainerColor = OmniColors.Background,
        unfocusedContainerColor = OmniColors.Background
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ServerStatusBadge(
            label = serverLabel,
            borderColor = serverBorderColor,
            isStarting = embeddedServerState is EmbeddedServerState.Starting,
            showStartButton = embeddedServerState !is EmbeddedServerState.Running &&
                embeddedServerState !is EmbeddedServerState.Starting,
            onStart = onStartEmbeddedServer
        )

        StatusFeedbackBanner(statusMessage)

        OutlinedTextField(
            value = mobileInput,
            onValueChange = { mobileInput = it.filter { ch -> ch.isDigit() }.take(10) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            Key.DirectionDown -> {
                                keyboardController?.hide()
                                if (mobileInput.length == 10) {
                                    runCatching { sendOtpFocus.requestFocus() }
                                        .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                                } else {
                                    focusManager.moveFocus(FocusDirection.Down)
                                }
                                true
                            }
                            Key.DirectionUp -> {
                                keyboardController?.hide()
                                focusManager.moveFocus(FocusDirection.Up)
                                true
                            }
                            Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> {
                                if (mobileInput.length == 10) {
                                    keyboardController?.hide()
                                    runCatching { sendOtpFocus.requestFocus() }
                                        .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                                    true
                                } else false
                            }
                            else -> false
                        }
                    } else false
                },
            label = { Text("Jio Mobile Number (+91)") },
            prefix = { Text("+91 ", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold) },
            placeholder = { Text("10-digit Jio number") },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Phone,
                imeAction = ImeAction.Next
            ),
            keyboardActions = KeyboardActions(
                onNext = {
                    keyboardController?.hide()
                    runCatching { sendOtpFocus.requestFocus() }
                        .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                },
                onDone = {
                    keyboardController?.hide()
                    runCatching { sendOtpFocus.requestFocus() }
                        .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                }
            ),
            colors = fieldColors
        )

        if (otpSentForNumber != null) {
            OutlinedTextField(
                value = otpInput,
                onValueChange = { otpInput = it.filter { ch -> ch.isDigit() }.take(8) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            when (event.key) {
                                Key.DirectionDown -> {
                                    keyboardController?.hide()
                                    runCatching { verifyOtpFocus.requestFocus() }
                                        .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                                    true
                                }
                                Key.DirectionUp -> {
                                    keyboardController?.hide()
                                    focusManager.moveFocus(FocusDirection.Up)
                                    true
                                }
                                Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> {
                                    if (otpInput.length >= 4) {
                                        keyboardController?.hide()
                                        runCatching { verifyOtpFocus.requestFocus() }
                                            .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                                        true
                                    } else false
                                }
                                else -> false
                            }
                        } else false
                    },
                label = { Text("SMS OTP Code") },
                placeholder = { Text("Enter OTP sent to ••••${otpSentForNumber.takeLast(4)}") },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        keyboardController?.hide()
                        runCatching { verifyOtpFocus.requestFocus() }
                            .onFailure { focusManager.moveFocus(FocusDirection.Down) }
                    }
                ),
                colors = fieldColors
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (otpSentForNumber != null) {
                var verifyFocused by remember { mutableStateOf(false) }
                Button(
                    onClick = { onVerifyJioOtp(targetServerUrl, otpSentForNumber, otpInput) },
                    enabled = !isSourceBusy && otpInput.length >= 4 && canConnect,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .height(46.dp)
                        .focusRequester(verifyOtpFocus)
                        .onFocusChanged { verifyFocused = it.isFocused },
                    border = if (verifyFocused) BorderStroke(3.dp, Color.White) else null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OmniColors.PrimaryGold,
                        contentColor = OmniColors.OnPrimaryGold
                    )
                ) {
                    Text("Verify OTP & Load Channels", fontWeight = FontWeight.ExtraBold)
                }
            }
            var sendFocused by remember { mutableStateOf(false) }
            Button(
                onClick = { onSendJioOtp(targetServerUrl, mobileInput) },
                enabled = !isSourceBusy && mobileInput.length == 10 && canConnect,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .height(46.dp)
                    .focusRequester(sendOtpFocus)
                    .onFocusChanged { sendFocused = it.isFocused },
                border = if (sendFocused) BorderStroke(3.dp, Color.White) else null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (otpSentForNumber == null) OmniColors.PrimaryGold else OmniColors.SurfaceElevated,
                    contentColor = if (otpSentForNumber == null) OmniColors.OnPrimaryGold else OmniColors.TextPrimary
                )
            ) {
                Text(
                    text = if (otpSentForNumber != null) "Resend OTP" else "Send Jio OTP",
                    fontWeight = FontWeight.ExtraBold
                )
            }
            var syncFocused by remember { mutableStateOf(false) }
            OutlinedButton(
                onClick = { onSyncJioTvGo(targetServerUrl) },
                enabled = !isSourceBusy && canConnect,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .height(46.dp)
                    .onFocusChanged { syncFocused = it.isFocused },
                border = BorderStroke(
                    if (syncFocused) 3.dp else 1.dp,
                    if (syncFocused) OmniColors.PrimaryGold else OmniColors.BorderSubtle
                )
            ) {
                Text("Sync Existing Login", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
            }
        }

        if (isSourceBusy) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = OmniColors.PrimaryGold,
                    strokeWidth = 2.dp
                )
                Text("Connecting & syncing channels...", color = OmniColors.TextSecondary, fontSize = scaledSp(13f))
            }
        }
    }
}

@Composable
private fun ServerStatusBadge(
    label: String,
    borderColor: Color,
    isStarting: Boolean,
    showStartButton: Boolean,
    onStart: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = borderColor.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (isStarting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = OmniColors.PrimaryGold,
                        strokeWidth = 2.dp
                    )
                }
                Text(
                    text = label,
                    color = OmniColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = scaledSp(13f)
                )
            }
            if (showStartButton) {
                OutlinedButton(
                    onClick = onStart,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.tvFocusRing(),
                    border = BorderStroke(1.dp, OmniColors.PrimaryGold)
                ) {
                    Text("Start", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun StatusFeedbackBanner(statusMessage: String?) {
    if (statusMessage.isNullOrBlank()) return
    val isError = statusMessage.contains("could not", ignoreCase = true) ||
        statusMessage.contains("failed", ignoreCase = true) ||
        statusMessage.contains("error", ignoreCase = true) ||
        statusMessage.contains("no valid", ignoreCase = true)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = OmniColors.SurfaceElevated,
        border = BorderStroke(1.dp, if (isError) OmniColors.DangerRed else OmniColors.PrimaryGold)
    ) {
        Text(
            text = statusMessage,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            color = OmniColors.TextPrimary,
            fontSize = scaledSp(13f),
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun TvLoginKeypadButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FocusableCard(
        onClick = { if (enabled) onClick() },
        cornerRadius = 14.dp,
        containerColor = OmniColors.SurfaceElevated,
        modifier = modifier.height(48.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (enabled) OmniColors.TextPrimary else OmniColors.TextMuted,
                fontWeight = FontWeight.ExtraBold,
                fontSize = scaledSp(19f)
            )
        }
    }
}

@Composable
fun JioLoginDialog(
    serverUrl: String,
    embeddedServerState: EmbeddedServerState,
    isSourceBusy: Boolean,
    otpSentForNumber: String?,
    statusMessage: String?,
    onStartEmbeddedServer: () -> Unit,
    onSendJioOtp: (serverUrl: String, mobileNumber: String) -> Unit,
    onVerifyJioOtp: (serverUrl: String, mobileNumber: String, otp: String) -> Unit,
    onSyncJioTvGo: (serverUrl: String) -> Unit,
    onInputFocusChange: (Boolean) -> Unit,
    onRegisterTvKeyConsumer: (((Int) -> Boolean)?) -> Unit = {},
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        BackHandler { onDismiss() }
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(vertical = 20.dp),
            shape = RoundedCornerShape(24.dp),
            color = OmniColors.Surface,
            border = BorderStroke(1.dp, OmniColors.BorderSubtle),
            shadowElevation = 20.dp
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Jio Account Login",
                        color = OmniColors.PrimaryGold,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = scaledSp(20f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.tvFocusRing()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close login dialog",
                            tint = OmniColors.TextPrimary
                        )
                    }
                }
                Text(
                    text = "Sign in or update your Jio mobile number to sync live channels and the program guide.",
                    color = OmniColors.TextSecondary,
                    fontSize = scaledSp(13.5f)
                )

                JioOtpLoginForm(
                    serverUrl = serverUrl,
                    embeddedServerState = embeddedServerState,
                    isSourceBusy = isSourceBusy,
                    otpSentForNumber = otpSentForNumber,
                    statusMessage = statusMessage,
                    onStartEmbeddedServer = onStartEmbeddedServer,
                    onSendJioOtp = onSendJioOtp,
                    onVerifyJioOtp = onVerifyJioOtp,
                    onSyncJioTvGo = onSyncJioTvGo,
                    onInputFocusChange = onInputFocusChange,
                    onRegisterTvKeyConsumer = onRegisterTvKeyConsumer
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.tvFocusRing(),
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Text("Close", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
