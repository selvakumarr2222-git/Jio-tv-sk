package com.omnijtv.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import com.omnijtv.app.server.EmbeddedJioTvGoService
import com.omnijtv.app.server.EmbeddedServerState
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp

/**
 * Reusable Jio OTP sign-in form used inside BOTH the Onboarding Wizard and the
 * Settings "Edit / Sign in Jio Number" modal dialog (so Settings itself never has
 * an inline keyboard-trapping text box on TV!).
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
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val sendOtpFocus = remember { FocusRequester() }
    val verifyOtpFocus = remember { FocusRequester() }

    var mobileInput by remember { mutableStateOf("") }
    var otpInput by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        onInputFocusChange(true)
        onDispose { onInputFocusChange(false) }
    }

    val targetServerUrl = serverUrl.trim().ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL }
    val canConnect = targetServerUrl != EmbeddedJioTvGoService.LOCAL_SERVER_URL ||
        embeddedServerState is EmbeddedServerState.Running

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
        // Built-in server readiness badge
        val (serverLabel, serverBorderColor) = when (embeddedServerState) {
            is EmbeddedServerState.Running -> "Built-in server ready" to OmniColors.PrimaryGold
            is EmbeddedServerState.Starting -> "Starting built-in server..." to OmniColors.PrimaryGold
            is EmbeddedServerState.Error -> "Server error: ${embeddedServerState.message}" to OmniColors.DangerRed
            EmbeddedServerState.Stopped -> "Built-in server stopped" to OmniColors.DangerRed
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = serverBorderColor.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, serverBorderColor)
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
                    if (embeddedServerState is EmbeddedServerState.Starting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = OmniColors.PrimaryGold,
                            strokeWidth = 2.dp
                        )
                    }
                    Text(
                        text = serverLabel,
                        color = OmniColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = scaledSp(13f)
                    )
                }
                if (embeddedServerState !is EmbeddedServerState.Running &&
                    embeddedServerState !is EmbeddedServerState.Starting
                ) {
                    OutlinedButton(
                        onClick = onStartEmbeddedServer,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, OmniColors.PrimaryGold)
                    ) {
                        Text("Start", color = OmniColors.PrimaryGold, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (!statusMessage.isNullOrBlank()) {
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
                modifier = Modifier.onFocusChanged { syncFocused = it.isFocused },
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
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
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
                    IconButton(onClick = onDismiss) {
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
                    onInputFocusChange = onInputFocusChange
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                    ) {
                        Text("Close", color = OmniColors.TextPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
