package com.omnijtv.app.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omnijtv.app.R
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.VideoQuality
import com.omnijtv.app.server.EmbeddedJioTvGoService
import com.omnijtv.app.server.EmbeddedServerState
import com.omnijtv.app.ui.components.JioOtpLoginForm
import com.omnijtv.app.ui.components.tvFocusRing
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp

/**
 * Streamlined single-page Jio login screen shown on first launch.
 * Language, picture quality, and audio priority can all be changed later anytime
 * from the Home screen or Settings.
 */
@Composable
fun OnboardingWizardScreen(
    initialLanguage: AppLanguage,
    initialQuality: VideoQuality,
    initialAudioPriority: List<String>,
    serverUrl: String,
    isJioLoggedIn: Boolean,
    jioPhoneLast4: String,
    jioChannelsLoaded: Boolean = false,
    syncedChannelCount: Int = 0,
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
    onComplete: (AppLanguage, VideoQuality, List<String>) -> Unit
) {
    val isTv = LocalIsTv.current
    val canStart = isJioLoggedIn && jioChannelsLoaded && !isSourceBusy

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OmniColors.Background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 860.dp)
                .padding(horizontal = if (isTv) 36.dp else 20.dp, vertical = if (isTv) 24.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_app_logo),
                    contentDescription = "Omni JTV",
                    modifier = Modifier.size(if (isTv) 48.dp else 40.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Welcome to Omni JTV",
                        color = OmniColors.PrimaryGold,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = scaledSp(if (isTv) 25f else 22f),
                        maxLines = 1
                    )
                    Text(
                        text = "Sign in with your Jio account to start watching",
                        color = OmniColors.TextSecondary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = scaledSp(if (isTv) 15f else 13.5f),
                        maxLines = 1
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Login Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "You can change language, video quality, and audio priority anytime from Home or Settings.",
                    color = OmniColors.TextSecondary,
                    fontSize = scaledSp(14f),
                    modifier = Modifier.fillMaxWidth()
                )

                if (isJioLoggedIn) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = OmniColors.PrimaryGold.copy(alpha = 0.14f),
                        border = BorderStroke(1.5.dp, OmniColors.PrimaryGold)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Signed in",
                                tint = OmniColors.PrimaryGold
                            )
                            Text(
                                text = when {
                                    jioChannelsLoaded && syncedChannelCount > 0 ->
                                        "Ready! Signed in (••••$jioPhoneLast4) • Loaded $syncedChannelCount live channels"
                                    isSourceBusy ->
                                        "Signed in! Loading your live channels..."
                                    jioPhoneLast4.isNotEmpty() ->
                                        "Signed in (••••$jioPhoneLast4) — tap Sync Existing Login if channels aren't loaded yet"
                                    else -> "Jio account connected!"
                                },
                                color = OmniColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = scaledSp(14.5f)
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = OmniColors.Surface,
                    border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                ) {
                    JioOtpLoginForm(
                        serverUrl = serverUrl.ifBlank { EmbeddedJioTvGoService.LOCAL_SERVER_URL },
                        embeddedServerState = embeddedServerState,
                        isSourceBusy = isSourceBusy,
                        otpSentForNumber = otpSentForNumber,
                        statusMessage = statusMessage,
                        onStartEmbeddedServer = onStartEmbeddedServer,
                        onSendJioOtp = onSendJioOtp,
                        onVerifyJioOtp = onVerifyJioOtp,
                        onSyncJioTvGo = onSyncJioTvGo,
                        onInputFocusChange = onInputFocusChange,
                        onRegisterTvKeyConsumer = onRegisterTvKeyConsumer,
                        modifier = Modifier.padding(if (isTv) 20.dp else 16.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Bottom Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { onComplete(initialLanguage, initialQuality, initialAudioPriority) },
                    modifier = Modifier
                        .height(50.dp)
                        .tvFocusRing(),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                ) {
                    Text(
                        text = "Skip for now",
                        fontSize = scaledSp(15f),
                        fontWeight = FontWeight.Bold,
                        color = OmniColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Button(
                    onClick = { onComplete(initialLanguage, initialQuality, initialAudioPriority) },
                    enabled = canStart,
                    modifier = Modifier
                        .height(50.dp)
                        .tvFocusRing(borderColor = Color.White),
                    shape = RoundedCornerShape(50),
                    border = if (!canStart) BorderStroke(1.dp, OmniColors.BorderSubtle) else null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OmniColors.PrimaryGold,
                        contentColor = OmniColors.OnPrimaryGold,
                        disabledContainerColor = OmniColors.SurfaceElevated,
                        disabledContentColor = OmniColors.TextMuted
                    )
                ) {
                    Text(
                        text = "Start Watching",
                        fontSize = scaledSp(15.5f),
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 14.dp),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
