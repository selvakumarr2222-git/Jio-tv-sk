package com.omnijtv.app.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omnijtv.app.core.model.AppLanguage
import com.omnijtv.app.core.model.VideoQuality
import com.omnijtv.app.server.EmbeddedJioTvGoService
import com.omnijtv.app.server.EmbeddedServerState
import com.omnijtv.app.ui.components.FocusableCard
import com.omnijtv.app.ui.components.JioOtpLoginForm
import com.omnijtv.app.ui.components.tvFocusRing
import com.omnijtv.app.ui.theme.LocalIsTablet
import com.omnijtv.app.ui.theme.LocalIsTv
import com.omnijtv.app.ui.theme.OmniColors
import com.omnijtv.app.ui.theme.scaledSp

@OptIn(ExperimentalLayoutApi::class)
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
    val totalSteps = 4
    var step by remember { mutableIntStateOf(1) }
    var selectedLanguage by remember { mutableStateOf(initialLanguage) }
    var selectedQuality by remember { mutableStateOf(initialQuality) }
    var audioPriority by remember { mutableStateOf(initialAudioPriority) }

    BackHandler(enabled = step > 1) {
        step--
    }

    val isTv = LocalIsTv.current
    val isTablet = LocalIsTablet.current
    val gridColumns = when {
        isTv -> 3
        isTablet -> 3
        else -> 2
    }

    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OmniColors.Background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 880.dp)
                .padding(horizontal = if (isTv) 36.dp else 20.dp, vertical = if (isTv) 24.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header + step progress
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(id = com.omnijtv.app.R.drawable.ic_app_logo),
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
                        text = when (step) {
                            1 -> "Step 1 of 4 • Sign in with Jio Account"
                            2 -> "Step 2 of 4 • Choose Your Main Language"
                            3 -> "Step 3 of 4 • Choose Default Picture Quality"
                            else -> "Step 4 of 4 • Audio Language Priority"
                        },
                        color = OmniColors.TextSecondary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = scaledSp(if (isTv) 15f else 13.5f),
                        maxLines = 1
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = OmniColors.SurfaceElevated,
                    border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                ) {
                    Text(
                        text = "$step / $totalSteps",
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        color = OmniColors.PrimaryGold,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = scaledSp(14f),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (segment in 1..totalSteps) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp),
                        shape = RoundedCornerShape(50),
                        color = if (segment <= step) OmniColors.PrimaryGold else OmniColors.SurfaceElevated
                    ) {}
                }
            }

            Spacer(Modifier.height(18.dp))

            // Step Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (step) {
                    1 -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Sign in with your Jio mobile number now to unlock all live TV channels and the program guide. You can also skip this and sign in later from Settings.",
                                color = OmniColors.TextSecondary,
                                fontSize = scaledSp(14.5f),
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
                    }

                2 -> {
                    Text(
                        text = "Pick your preferred browsing language. Dialing any channel number always works across ALL languages.",
                        color = OmniColors.TextSecondary,
                        fontSize = scaledSp(15f)
                    )
                    Spacer(Modifier.height(14.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(gridColumns),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        items(AppLanguage.selectableBrowsingLanguages, key = { it.name }) { lang ->
                            val selected = lang == selectedLanguage
                            FocusableCard(
                                onClick = {
                                    selectedLanguage = lang
                                    if (lang != AppLanguage.ALL) {
                                        val rest = audioPriority.filterNot { it == lang.isoCode }
                                        audioPriority = listOf(lang.isoCode) + rest
                                    }
                                },
                                isSelected = selected
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column {
                                        Text(
                                            text = lang.nativeName,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = scaledSp(20f),
                                            color = OmniColors.TextPrimary
                                        )
                                        Text(
                                            text = lang.displayName,
                                            fontSize = scaledSp(14f),
                                            color = OmniColors.TextSecondary
                                        )
                                    }
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = OmniColors.PrimaryGold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    Text(
                        text = "Choose your preferred video quality cap. Selecting Auto or 4K UHD enables full 2160p Ultra HD playback whenever available.",
                        color = OmniColors.TextSecondary,
                        fontSize = scaledSp(15f)
                    )
                    Spacer(Modifier.height(14.dp))
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        itemsIndexed(VideoQuality.entries, key = { _, q -> q.name }) { _, quality ->
                            val selected = quality == selectedQuality
                            FocusableCard(
                                onClick = { selectedQuality = quality },
                                isSelected = selected
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = quality.label,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = scaledSp(19f),
                                            color = OmniColors.TextPrimary
                                        )
                                        val note = when (quality) {
                                            VideoQuality.AUTO -> "Recommended: adapts smoothly up to 4K UHD (2160p)."
                                            VideoQuality.UHD_4K -> "Forces highest bitrate up to 4K (2160p) when available."
                                            VideoQuality.FHD_1080P -> "Caps playback at 1080p Full HD."
                                            VideoQuality.HD_720P -> "Caps playback at 720p HD for balanced bandwidth."
                                            VideoQuality.SD_480P -> "Standard definition (480p) for slower connections."
                                            VideoQuality.LOW_360P -> "Lowest data usage (360p)."
                                        }
                                        Text(
                                            text = note,
                                            fontSize = scaledSp(14f),
                                            color = OmniColors.TextSecondary
                                        )
                                    }
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = OmniColors.PrimaryGold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    Text(
                        text = "For channels with multiple audio tracks, tap Higher to set your preferred audio priority.",
                        color = OmniColors.TextSecondary,
                        fontSize = scaledSp(15f)
                    )
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val presets = listOf(
                            "Tamil First" to listOf("ta", "en", "hi", "orig"),
                            "English First" to listOf("en", "ta", "hi", "orig"),
                            "Hindi First" to listOf("hi", "en", "ta", "orig")
                        )
                        presets.forEach { (title, list) ->
                            OutlinedButton(
                                onClick = { audioPriority = list },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.tvFocusRing(),
                                border = BorderStroke(
                                    1.5.dp,
                                    if (audioPriority == list) OmniColors.PrimaryGold else OmniColors.BorderSubtle
                                )
                            ) {
                                Text(
                                    text = title,
                                    color = if (audioPriority == list) OmniColors.PrimaryGold else OmniColors.TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = scaledSp(14f)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        itemsIndexed(audioPriority, key = { _, code -> code }) { index, code ->
                            val label = if (code == "orig") {
                                "Original / Default Broadcast Audio"
                            } else {
                                val lang = AppLanguage.fromIso(code)
                                "${lang.displayName} (${lang.nativeName})"
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = OmniColors.SurfaceElevated,
                                border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${index + 1}. $label",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = scaledSp(18f),
                                        color = OmniColors.TextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (index > 0) {
                                        Button(
                                            onClick = {
                                                val mutable = audioPriority.toMutableList()
                                                val item = mutable.removeAt(index)
                                                mutable.add(index - 1, item)
                                                audioPriority = mutable
                                            },
                                            shape = RoundedCornerShape(50),
                                            modifier = Modifier.tvFocusRing(borderColor = Color.White),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = OmniColors.PrimaryGold,
                                                contentColor = OmniColors.OnPrimaryGold
                                            )
                                        ) {
                                            Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move Up")
                                            Spacer(Modifier.width(4.dp))
                                            Text("Higher", fontWeight = FontWeight.Bold)
                                        }
                                    } else {
                                        Text(
                                            text = "1st Choice",
                                            color = OmniColors.PrimaryGold,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = scaledSp(14f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Bottom Wizard Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (step > 1) {
                OutlinedButton(
                    onClick = { step-- },
                    modifier = Modifier
                        .height(52.dp)
                        .tvFocusRing(),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, OmniColors.BorderSubtle)
                ) {
                    Text(
                        text = "Back",
                        fontSize = scaledSp(16f),
                        fontWeight = FontWeight.Bold,
                        color = OmniColors.TextPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            } else {
                OutlinedButton(
                    onClick = { step = 2 },
                    modifier = Modifier
                        .height(52.dp)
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
            }

            val canContinue = step != 1 || (isJioLoggedIn && jioChannelsLoaded && !isSourceBusy)
            Button(
                onClick = {
                    if (step < totalSteps) {
                        step++
                    } else {
                        onComplete(selectedLanguage, selectedQuality, audioPriority)
                    }
                },
                enabled = canContinue,
                modifier = Modifier
                    .height(52.dp)
                    .tvFocusRing(borderColor = Color.White),
                shape = RoundedCornerShape(50),
                border = if (!canContinue) BorderStroke(1.dp, OmniColors.BorderSubtle) else null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = OmniColors.PrimaryGold,
                    contentColor = OmniColors.OnPrimaryGold,
                    disabledContainerColor = OmniColors.SurfaceElevated,
                    disabledContentColor = OmniColors.TextMuted
                )
            ) {
                Text(
                    text = if (step < totalSteps) "Continue" else "Start Watching",
                    fontSize = scaledSp(16f),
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
