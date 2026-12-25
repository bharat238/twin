package com.example.twin.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.social.CodeUtils
import com.example.twin.domain.social.CountryUtils
import com.example.twin.domain.social.FriendLookupResult
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.GoogleSignInResult
import com.example.twin.domain.social.NicknameValidationResult
import com.example.twin.domain.social.NicknameValidator
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.WeekClock
import com.example.twin.platform.share.ShareCardLauncher
import com.example.twin.platform.share.ShareCardSpec
import com.example.twin.platform.social.GoogleIdTokenOutcome
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinConfirmDialog
import com.example.twin.ui.theme.TwinToggleRow
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
fun OrbAvatarCircle(
    orbId: String,
    label: String,
    size: Dp = 44.dp,
    desc: String? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val skin = remember(orbId) { CosmeticCatalog.byId(orbId) ?: CosmeticCatalog.orbs.first() }
    val initial = remember(label) {
        label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "+"
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(skin.primaryHex))
            .border(2.dp, colors.ink, CircleShape)
            .then(if (desc != null) Modifier.semantics { contentDescription = desc } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        val multiColors = if (skin.paletteColors.size >= 2) {
            skin.paletteColors.map { Color(it) }
        } else {
            listOf(Color(skin.primaryHex), Color(skin.secondaryHex))
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sweep = 360f / multiColors.size
            multiColors.forEachIndexed { idx, c ->
                drawArc(
                    color = c,
                    startAngle = -90f + idx * sweep,
                    sweepAngle = sweep + 1f,
                    useCenter = true
                )
            }
            // Subtle center badge disc so initial stays legible even on black & white or rainbow skins
            drawCircle(
                color = Color(0xCC0F1218),
                radius = this.size.minDimension * 0.31f
            )
        }
        Text(
            text = initial,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = Color.White,
            maxLines = 1
        )
    }
}

private suspend fun clearGuestModeIfNeeded(container: AppContainer) {
    container.settingsRepository.update { cur ->
        if (cur.isGuestMode) cur.copy(accountOnboardingDone = true, isGuestMode = false) else cur
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateProfileBottomSheet(
    container: AppContainer,
    onDismiss: () -> Unit,
    onCreated: () -> Unit
) {
    val colors = LocalTwinColors.current
    val scope = rememberCoroutineScope()
    val unlockedIds by container.twinRepository.observeUnlockedIds()
        .collectAsStateWithLifecycle(initialValue = setOf("orb_classic"))
    val playerProfile by container.twinRepository.observeProfile()
        .collectAsStateWithLifecycle(initialValue = com.example.twin.domain.model.PlayerProfile())

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.card
    ) {
        CreateProfileForm(
            container = container,
            unlockedIds = unlockedIds,
            localBestScore = playerProfile.bestScore,
            lifetimeRuns = playerProfile.lifetimeRuns,
            defaultOrb = playerProfile.equippedOrbId,
            onCreated = onCreated,
            onRestored = { _ -> onCreated() },
            actionScope = scope,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
        )
    }
}

@Composable
fun CreateProfileForm(
    container: AppContainer,
    unlockedIds: Set<String>,
    localBestScore: Int,
    lifetimeRuns: Int,
    defaultOrb: String,
    onCreated: () -> Unit,
    onRestored: ((String) -> Unit)? = null,
    isGoogleLinked: Boolean = false,
    actionScope: CoroutineScope? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val ownScope = rememberCoroutineScope()
    val scope = actionScope ?: ownScope
    val blockedWords = remember(context) { NicknameValidator.loadBlockedWords(context) }

    var nickname by remember { mutableStateOf("") }
    var selectedOrb by remember(defaultOrb) { mutableStateOf(defaultOrb) }
    var selectedCountry by remember { mutableStateOf(CountryUtils.defaultCountryCode()) }
    var discoverable by remember { mutableStateOf(true) }
    var showOnWorldBoard by remember { mutableStateOf(true) }
    var showCountryPicker by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var googleBusy by remember { mutableStateOf(false) }
    var googleError by remember { mutableStateOf<String?>(null) }
    var googleConnectedNeedsProfile by remember { mutableStateOf(false) }
    val showGoogleConnectedBadge = googleConnectedNeedsProfile || isGoogleLinked
    var collisionPrompt by remember { mutableStateOf<GoogleSignInResult.CollisionNeedsSwitch?>(null) }

    val validation = remember(nickname, blockedWords) { NicknameValidator.validate(nickname, blockedWords) }
    val avatarOptions = remember(unlockedIds) { CosmeticCatalog.unlockedAvatarOptions(unlockedIds) }

    fun launchGoogleSignIn() {
        focusManager.clearFocus()
        googleBusy = true
        googleError = null
        scope.launch {
            when (val tokenOutcome = container.googleIdTokenProvider.requestGoogleIdToken(context)) {
                GoogleIdTokenOutcome.Cancelled -> {
                    googleBusy = false
                }
                is GoogleIdTokenOutcome.Failure -> {
                    googleBusy = false
                    googleError = tokenOutcome.message
                }
                is GoogleIdTokenOutcome.Success -> {
                    container.socialBackend.signInOrLinkWithGoogle(tokenOutcome.idToken, confirmSwitch = false)
                        .onSuccess { res ->
                            googleBusy = false
                            when (res) {
                                is GoogleSignInResult.LinkedExistingProfile -> {
                                    clearGuestModeIfNeeded(container)
                                    container.audioEngine.playUnlock()
                                    onRestored?.invoke(res.profile.name) ?: onCreated()
                                }
                                is GoogleSignInResult.RestoredProfile -> {
                                    clearGuestModeIfNeeded(container)
                                    container.audioEngine.playUnlock()
                                    onRestored?.invoke(res.profile.name) ?: onCreated()
                                }
                                is GoogleSignInResult.NeedsNewProfile -> {
                                    clearGuestModeIfNeeded(container)
                                    googleConnectedNeedsProfile = true
                                }
                                is GoogleSignInResult.CollisionNeedsSwitch -> {
                                    collisionPrompt = res
                                }
                            }
                        }
                        .onFailure { err ->
                            googleBusy = false
                            googleError = err.message ?: context.getString(R.string.google_signin_failed)
                        }
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.profile_create_title).uppercase(),
            style = MaterialTheme.typography.headlineSmall,
            color = colors.ink
        )
        Text(
            text = stringResource(R.string.profile_create_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        TwinCard(
            containerColor = colors.laneA,
            modifier = Modifier.testTag("profile_google_onboarding_card")
        ) {
            Text(
                text = stringResource(R.string.google_signin_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.google_signin_coins_local),
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                modifier = Modifier.testTag("profile_coins_local_notice")
            )
            Spacer(Modifier.height(8.dp))
            if (showGoogleConnectedBadge) {
                TwinChip(
                    text = stringResource(R.string.google_signin_connected_badge),
                    containerColor = colors.laneB,
                    modifier = Modifier.testTag("profile_google_linked_badge")
                )
            } else {
                TwinButton(
                    text = stringResource(R.string.google_signin_btn),
                    onClick = { launchGoogleSignIn() },
                    enabled = !submitting && !googleBusy,
                    style = TwinButtonStyle.SECONDARY,
                    testTag = "profile_google_signin_button"
                )
            }
            if (googleBusy) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_google_loading"),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = colors.orbA, modifier = Modifier.size(24.dp))
                }
            }
            googleError?.let { err ->
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.orbA,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("profile_google_error")
                    )
                    TextButton(
                        onClick = { launchGoogleSignIn() },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("profile_google_retry_button")
                    ) {
                        Text(stringResource(R.string.lb_retry).uppercase(), color = colors.orbA)
                    }
                }
            }
        }
        if (!showGoogleConnectedBadge) {
            Text(
                text = stringResource(R.string.google_signin_or_without),
                style = MaterialTheme.typography.labelMedium,
                color = colors.muted
            )
        }
        OutlinedTextField(
            value = nickname,
            onValueChange = { if (it.length <= 20) nickname = it },
            label = { Text(stringResource(R.string.profile_nickname_label)) },
            placeholder = { Text(stringResource(R.string.profile_nickname_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("profile_nickname_input")
        )
        if (nickname.isNotEmpty() && validation !is NicknameValidationResult.Valid) {
            val hint = when (validation) {
                NicknameValidationResult.TooShort -> "Must be at least 3 characters"
                NicknameValidationResult.TooLong -> "Must be 16 characters or less"
                NicknameValidationResult.BlockedWord -> "Please pick another nickname"
                NicknameValidationResult.RepeatedChars -> "Please vary the characters"
                else -> "Invalid nickname"
            }
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = colors.orbA,
                modifier = Modifier.testTag("profile_nickname_error")
            )
        }
        Text(
            text = stringResource(R.string.profile_choose_orb),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            avatarOptions.forEach { skin ->
                val isSelected = skin.id == selectedOrb
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) colors.laneA else Color.Transparent)
                        .border(if (isSelected) 2.dp else 1.dp, if (isSelected) colors.ink else colors.muted.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .clickable { selectedOrb = skin.id }
                        .padding(8.dp)
                        .testTag("profile_orb_option_${skin.id}")
                ) {
                    OrbAvatarCircle(
                        orbId = skin.id,
                        label = nickname.ifBlank { skin.name },
                        size = 40.dp,
                        desc = skin.name
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = skin.name.substringBefore(" "),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.ink,
                        maxLines = 1
                    )
                }
            }
        }
        TwinButton(
            text = "${stringResource(R.string.profile_country_label)}: ${CountryUtils.flagEmoji(selectedCountry)} ${CountryUtils.displayName(selectedCountry)}",
            onClick = {
                focusManager.clearFocus()
                showCountryPicker = true
            },
            style = TwinButtonStyle.SECONDARY,
            testTag = "profile_country_button"
        )
        TwinToggleRow(
            title = stringResource(R.string.profile_discoverable_toggle),
            checked = discoverable,
            onCheckedChange = { discoverable = it },
            testTag = "profile_discoverable_toggle"
        )
        TwinToggleRow(
            title = stringResource(R.string.profile_show_on_world_board_toggle),
            checked = showOnWorldBoard,
            onCheckedChange = { showOnWorldBoard = it },
            testTag = "profile_world_board_toggle"
        )
        errorMessage?.let {
            Text(text = it, style = MaterialTheme.typography.bodyMedium, color = colors.orbA)
        }
        TwinButton(
            text = stringResource(R.string.profile_create_btn),
            onClick = {
                submitting = true
                errorMessage = null
                scope.launch {
                    val res = container.socialBackend.createProfile(
                        nickname = nickname,
                        avatarOrb = selectedOrb,
                        localBestScore = localBestScore,
                        lifetimeRuns = lifetimeRuns,
                        country = selectedCountry,
                        discoverable = discoverable,
                        showOnWorldBoard = showOnWorldBoard
                    )
                    submitting = false
                    res.onSuccess {
                        clearGuestModeIfNeeded(container)
                        container.audioEngine.playUnlock()
                        onCreated()
                    }.onFailure { err ->
                        errorMessage = err.message ?: "Could not create profile"
                    }
                }
            },
            enabled = !submitting && validation is NicknameValidationResult.Valid,
            testTag = "profile_create_submit_button"
        )
        Spacer(Modifier.height(8.dp))
    }

    if (showCountryPicker) {
        CountryPickerDialog(
            selectedCode = selectedCountry,
            onSelect = {
                selectedCountry = it
                showCountryPicker = false
            },
            onDismiss = { showCountryPicker = false }
        )
    }

    collisionPrompt?.let { col ->
        GoogleCollisionSwitchDialog(
            collision = col,
            onConfirm = {
                collisionPrompt = null
                googleBusy = true
                googleError = null
                scope.launch {
                    container.socialBackend.signInOrLinkWithGoogle(col.pendingIdToken, confirmSwitch = true)
                        .onSuccess { res ->
                            googleBusy = false
                            when (res) {
                                is GoogleSignInResult.RestoredProfile -> {
                                    clearGuestModeIfNeeded(container)
                                    container.audioEngine.playUnlock()
                                    onRestored?.invoke(res.profile.name) ?: onCreated()
                                }
                                is GoogleSignInResult.LinkedExistingProfile -> {
                                    clearGuestModeIfNeeded(container)
                                    container.audioEngine.playUnlock()
                                    onRestored?.invoke(res.profile.name) ?: onCreated()
                                }
                                is GoogleSignInResult.NeedsNewProfile -> {
                                    clearGuestModeIfNeeded(container)
                                    googleConnectedNeedsProfile = true
                                }
                                is GoogleSignInResult.CollisionNeedsSwitch -> Unit
                            }
                        }
                        .onFailure { err ->
                            googleBusy = false
                            googleError = err.message ?: context.getString(R.string.google_signin_failed)
                        }
                }
            },
            onDismiss = { collisionPrompt = null }
        )
    }
}

@Composable
fun ProfileScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    val socialProfile by container.socialBackend.profile.collectAsStateWithLifecycle()
    val localState by container.socialBackend.localState.collectAsStateWithLifecycle(initialValue = SocialLocalState())
    val unlockedIds by container.twinRepository.observeUnlockedIds()
        .collectAsStateWithLifecycle(initialValue = setOf("orb_classic"))
    val playerProfile by container.twinRepository.observeProfile()
        .collectAsStateWithLifecycle(initialValue = com.example.twin.domain.model.PlayerProfile())

    val blockedWords = remember(context) { NicknameValidator.loadBlockedWords(context) }

    var editName by remember(socialProfile?.name) { mutableStateOf(socialProfile?.name ?: "") }
    var editOrb by remember(socialProfile?.avatarOrb) { mutableStateOf(socialProfile?.avatarOrb ?: playerProfile.equippedOrbId) }
    var editCountry by remember(socialProfile?.country) {
        mutableStateOf(socialProfile?.country ?: CountryUtils.defaultCountryCode())
    }
    var editDiscoverable by remember(socialProfile?.discoverable) {
        mutableStateOf(socialProfile?.discoverable ?: true)
    }
    var editShowOnWorldBoard by remember(socialProfile?.showOnWorldBoard) {
        mutableStateOf(socialProfile?.showOnWorldBoard ?: true)
    }
    var showEditCountryPicker by remember { mutableStateOf(false) }
    var showPostCreateCodePrompt by remember { mutableStateOf(false) }
    var postCreateCodeInput by remember { mutableStateOf("") }
    var postCreateLookup by remember { mutableStateOf<FriendLookupResult?>(null) }
    var postCreateFeedback by remember { mutableStateOf<String?>(null) }
    var postCreateError by remember { mutableStateOf<String?>(null) }
    var copiedNotice by remember { mutableStateOf(false) }
    var saveFeedback by remember { mutableStateOf<String?>(null) }
    var deleteConfirmStep by remember { mutableIntStateOf(0) }
    var showReauthDeleteDialog by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    var googleBusy by remember { mutableStateOf(false) }
    var googleError by remember { mutableStateOf<String?>(null) }
    var googleNotice by remember { mutableStateOf<String?>(null) }
    var restoredBannerMessage by remember { mutableStateOf<String?>(null) }
    var collisionPrompt by remember { mutableStateOf<GoogleSignInResult.CollisionNeedsSwitch?>(null) }

    fun launchLinkOrSwitchGoogle() {
        focusManager.clearFocus()
        googleBusy = true
        googleError = null
        googleNotice = null
        scope.launch {
            when (val tokenOutcome = container.googleIdTokenProvider.requestGoogleIdToken(context)) {
                GoogleIdTokenOutcome.Cancelled -> {
                    googleBusy = false
                }
                is GoogleIdTokenOutcome.Failure -> {
                    googleBusy = false
                    googleError = tokenOutcome.message
                }
                is GoogleIdTokenOutcome.Success -> {
                    container.socialBackend.signInOrLinkWithGoogle(tokenOutcome.idToken, confirmSwitch = false)
                        .onSuccess { res ->
                            googleBusy = false
                            when (res) {
                                is GoogleSignInResult.LinkedExistingProfile -> {
                                    clearGuestModeIfNeeded(container)
                                    container.audioEngine.playUnlock()
                                    googleNotice = context.getString(R.string.google_account_linked_success, res.profile.name)
                                }
                                is GoogleSignInResult.RestoredProfile -> {
                                    clearGuestModeIfNeeded(container)
                                    container.audioEngine.playUnlock()
                                    restoredBannerMessage = context.getString(R.string.google_account_restored_banner, res.profile.name)
                                }
                                is GoogleSignInResult.CollisionNeedsSwitch -> {
                                    collisionPrompt = res
                                }
                                is GoogleSignInResult.NeedsNewProfile -> {
                                    clearGuestModeIfNeeded(container)
                                }
                            }
                        }
                        .onFailure { err ->
                            googleBusy = false
                            googleError = err.message ?: context.getString(R.string.google_signin_failed)
                        }
                }
            }
        }
    }

    LaunchedEffect(socialProfile?.uid) {
        if (socialProfile != null && !localState.seenLocalProfileNotice) {
            container.socialBackend.markLocalProfileNoticeSeen()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(TwinTokens.ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TwinTopBar(title = stringResource(R.string.profile_title), onBack = onBack)

            val prof = socialProfile
            if (!container.socialBackend.isAvailable) {
                TwinCard(
                    containerColor = colors.laneB,
                    modifier = Modifier.testTag("profile_unavailable_card")
                ) {
                    Text(
                        text = stringResource(R.string.social_unavailable),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink
                    )
                }
            } else if (prof == null) {
                TwinCard {
                    CreateProfileForm(
                        container = container,
                        unlockedIds = unlockedIds,
                        localBestScore = playerProfile.bestScore,
                        lifetimeRuns = playerProfile.lifetimeRuns,
                        defaultOrb = playerProfile.equippedOrbId,
                        onCreated = { showPostCreateCodePrompt = true },
                        onRestored = { restoredName ->
                            showPostCreateCodePrompt = false
                            restoredBannerMessage = context.getString(R.string.google_account_restored_banner, restoredName)
                        },
                        isGoogleLinked = localState.isGoogleLinked,
                        actionScope = scope
                    )
                }
            } else {
                restoredBannerMessage?.let { banner ->
                    TwinCard(
                        containerColor = colors.laneA,
                        modifier = Modifier.testTag("profile_restored_banner")
                    ) {
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink
                        )
                    }
                }
                TwinCard(containerColor = colors.laneA) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OrbAvatarCircle(
                            orbId = prof.avatarOrb,
                            label = prof.name,
                            size = 56.dp,
                            desc = stringResource(R.string.profile_avatar_desc, prof.name)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${prof.name} ${CountryUtils.flagEmoji(prof.country)}",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("profile_display_name")
                            )
                            Text(
                                text = stringResource(R.string.best_label, maxOf(prof.best, playerProfile.bestScore)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.muted
                            )
                        }
                    }
                }

                if (showPostCreateCodePrompt) {
                    TwinCard(
                        containerColor = colors.laneB,
                        modifier = Modifier.testTag("profile_post_create_code_card")
                    ) {
                        Text(
                            text = stringResource(R.string.profile_got_friend_code_title).uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = postCreateCodeInput,
                            onValueChange = {
                                postCreateCodeInput = it.uppercase()
                                postCreateError = null
                            },
                            label = { Text(stringResource(R.string.profile_got_friend_code_hint)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("profile_post_create_code_input")
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TwinButton(
                                text = stringResource(R.string.friends_find_btn),
                                onClick = {
                                    postCreateError = null
                                    postCreateFeedback = null
                                    scope.launch {
                                        container.socialBackend.findPlayerByCode(postCreateCodeInput)
                                            .onSuccess { postCreateLookup = it }
                                            .onFailure { err ->
                                                postCreateLookup = null
                                                postCreateError = err.message ?: context.getString(R.string.friends_player_gone)
                                            }
                                    }
                                },
                                enabled = postCreateCodeInput.trim().length >= 6,
                                modifier = Modifier.weight(1f),
                                testTag = "profile_post_create_find_button"
                            )
                            TwinButton(
                                text = stringResource(R.string.btn_skip),
                                onClick = { showPostCreateCodePrompt = false },
                                style = TwinButtonStyle.GHOST,
                                modifier = Modifier.weight(0.7f),
                                testTag = "profile_post_create_skip_button"
                            )
                        }
                        postCreateLookup?.let { found ->
                            Spacer(Modifier.height(8.dp))
                            TwinButton(
                                text = stringResource(R.string.friends_confirm_add, found.name, found.best),
                                onClick = {
                                    postCreateError = null
                                    scope.launch {
                                        container.socialBackend.sendFriendRequest(found.uid, FriendRequestSource.CODE)
                                            .onSuccess {
                                                postCreateFeedback = context.getString(R.string.friend_request_sent, found.name)
                                                postCreateLookup = null
                                                postCreateCodeInput = ""
                                            }
                                            .onFailure { err ->
                                                postCreateError = err.message ?: context.getString(R.string.menu_challenge_sub_offline)
                                            }
                                    }
                                },
                                testTag = "profile_post_create_confirm_button"
                            )
                        }
                        postCreateError?.let { err ->
                            Spacer(Modifier.height(6.dp))
                            Text(text = err, style = MaterialTheme.typography.labelSmall, color = colors.orbA)
                        }
                        postCreateFeedback?.let { msg ->
                            Spacer(Modifier.height(6.dp))
                            Text(text = msg, style = MaterialTheme.typography.labelSmall, color = colors.orbB)
                        }
                    }
                }

                TwinCard {
                    Text(
                        text = stringResource(R.string.profile_friend_code).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = prof.friendCode,
                        style = MaterialTheme.typography.displaySmall,
                        color = colors.orbA,
                        modifier = Modifier.testTag("profile_friend_code_text")
                    )
                    if (copiedNotice) {
                        Text(
                            text = stringResource(R.string.profile_code_copied),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.orbB
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TwinButton(
                            text = stringResource(R.string.profile_copy_code),
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Twin Friend Code", prof.friendCode))
                                copiedNotice = true
                            },
                            style = TwinButtonStyle.SECONDARY,
                            modifier = Modifier.weight(1f),
                            testTag = "profile_copy_code_button"
                        )
                        TwinButton(
                            text = stringResource(R.string.profile_share_invite),
                            onClick = {
                                val link = CodeUtils.buildFriendShareLink(BuildConfig.APPLICATION_ID, prof.friendCode)
                                val shareScore = maxOf(prof.best, playerProfile.bestScore)
                                val msg = context.getString(
                                    R.string.friend_share_message_with_score,
                                    shareScore,
                                    prof.friendCode,
                                    link,
                                    prof.name
                                )
                                ShareCardLauncher.share(
                                    context = context,
                                    spec = ShareCardSpec.FriendInviteCard(
                                        playerName = prof.name,
                                        friendCode = prof.friendCode,
                                        bestScore = shareScore
                                    ),
                                    message = msg,
                                    chooserTitle = context.getString(R.string.profile_share_invite)
                                )
                            },
                            modifier = Modifier.weight(1f),
                            testTag = "profile_share_invite_button"
                        )
                    }
                }

                TwinCard(containerColor = colors.laneB) {
                    Text(
                        text = stringResource(R.string.profile_local_notice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink,
                        modifier = Modifier.testTag("profile_local_notice")
                    )
                }

                TwinCard {
                    val editValidation = remember(editName, blockedWords) { NicknameValidator.validate(editName, blockedWords) }
                    val avatarOptions = remember(unlockedIds) { CosmeticCatalog.unlockedAvatarOptions(unlockedIds) }
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { if (it.length <= 20) editName = it },
                        label = { Text(stringResource(R.string.profile_nickname_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("profile_edit_name_input")
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        avatarOptions.forEach { skin ->
                            val isSelected = skin.id == editOrb
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .border(if (isSelected) 3.dp else 1.dp, if (isSelected) colors.orbA else colors.ink, CircleShape)
                                    .clickable { editOrb = skin.id }
                                    .padding(4.dp)
                            ) {
                                OrbAvatarCircle(orbId = skin.id, label = editName.ifBlank { prof.name }, size = 40.dp)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    TwinButton(
                        text = "${stringResource(R.string.profile_country_label)}: ${CountryUtils.flagEmoji(editCountry)} ${CountryUtils.displayName(editCountry)}",
                        onClick = {
                            focusManager.clearFocus()
                            showEditCountryPicker = true
                        },
                        style = TwinButtonStyle.SECONDARY,
                        testTag = "profile_country_button"
                    )
                    TwinToggleRow(
                        title = stringResource(R.string.profile_discoverable_toggle),
                        checked = editDiscoverable,
                        onCheckedChange = { next ->
                            editDiscoverable = next
                            scope.launch {
                                val res = container.socialBackend.setDiscoverable(next)
                                saveFeedback = if (res.isSuccess) "Saved!" else (res.exceptionOrNull()?.message ?: "Save failed")
                            }
                        },
                        testTag = "profile_discoverable_toggle"
                    )
                    TwinToggleRow(
                        title = stringResource(R.string.profile_show_on_world_board_toggle),
                        checked = editShowOnWorldBoard,
                        onCheckedChange = { next ->
                            editShowOnWorldBoard = next
                            scope.launch {
                                val res = container.socialBackend.setShowOnWorldBoard(next)
                                saveFeedback = if (res.isSuccess) "Saved!" else (res.exceptionOrNull()?.message ?: "Save failed")
                            }
                        },
                        testTag = "profile_world_board_toggle"
                    )
                    saveFeedback?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(text = it, style = MaterialTheme.typography.labelSmall, color = colors.orbB)
                    }
                    Spacer(Modifier.height(10.dp))
                    TwinButton(
                        text = stringResource(R.string.profile_save_btn),
                        onClick = {
                            scope.launch {
                                val res = container.socialBackend.updateProfile(
                                    nickname = editName,
                                    avatarOrb = editOrb,
                                    discoverable = editDiscoverable,
                                    country = editCountry,
                                    showOnWorldBoard = editShowOnWorldBoard
                                )
                                saveFeedback = if (res.isSuccess) "Saved!" else (res.exceptionOrNull()?.message ?: "Save failed")
                            }
                        },
                        enabled = editValidation is NicknameValidationResult.Valid,
                        style = TwinButtonStyle.SECONDARY,
                        testTag = "profile_save_button"
                    )
                }

                TwinCard(
                    containerColor = colors.bg,
                    modifier = Modifier.testTag("profile_public_preview_card")
                ) {
                    val effectiveBest = maxOf(prof.best, playerProfile.bestScore)
                    val curWeekId = remember(prof.weekId) { WeekClock.weekId() }
                    val effectiveWeekBest = if (prof.weekId == curWeekId) prof.weekBest else 0
                    Text(
                        text = stringResource(R.string.profile_public_preview_title).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            R.string.profile_public_preview_line,
                            prof.name,
                            effectiveBest,
                            effectiveWeekBest,
                            prof.friendCode
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        modifier = Modifier.testTag("profile_public_preview_text")
                    )
                }

                TwinCard(
                    containerColor = colors.laneA,
                    modifier = Modifier.testTag("profile_google_account_card")
                ) {
                    Text(
                        text = stringResource(R.string.google_account_section_title).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.google_signin_coins_local),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        modifier = Modifier.testTag("profile_coins_local_notice")
                    )
                    Spacer(Modifier.height(8.dp))
                    if (prof.isGoogleLinked) {
                        TwinChip(
                            text = stringResource(R.string.google_account_linked_status),
                            containerColor = colors.laneB,
                            modifier = Modifier.testTag("profile_google_linked_badge")
                        )
                        googleNotice?.let { msg ->
                            Spacer(Modifier.height(6.dp))
                            Text(text = msg, style = MaterialTheme.typography.labelSmall, color = colors.orbB)
                        }
                        Spacer(Modifier.height(10.dp))
                        TwinButton(
                            text = stringResource(R.string.google_account_signout_btn),
                            onClick = {
                                googleBusy = true
                                googleError = null
                                scope.launch {
                                    container.socialBackend.signOutSocial {
                                        container.googleIdTokenProvider.clearCredentialState(context)
                                    }
                                    restoredBannerMessage = null
                                    googleNotice = null
                                    googleBusy = false
                                }
                            },
                            enabled = !googleBusy,
                            style = TwinButtonStyle.SECONDARY,
                            testTag = "profile_signout_button"
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.google_account_link_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink
                        )
                        Spacer(Modifier.height(8.dp))
                        TwinButton(
                            text = stringResource(R.string.google_account_link_btn),
                            onClick = { launchLinkOrSwitchGoogle() },
                            enabled = !googleBusy,
                            style = TwinButtonStyle.SECONDARY,
                            testTag = "profile_link_google_button"
                        )
                    }
                    if (googleBusy) {
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("profile_google_loading"),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = colors.orbA, modifier = Modifier.size(24.dp))
                        }
                    }
                    googleError?.let { err ->
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.orbA,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("profile_google_error")
                            )
                            TextButton(
                                onClick = { launchLinkOrSwitchGoogle() },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("profile_google_retry_button")
                            ) {
                                Text(stringResource(R.string.lb_retry).uppercase(), color = colors.orbA)
                            }
                        }
                    }
                }

                TwinCard {
                    deleteError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.orbA,
                            modifier = Modifier.testTag("profile_delete_error")
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    TwinButton(
                        text = stringResource(R.string.profile_delete_btn),
                        onClick = {
                            deleteError = null
                            deleteConfirmStep = 1
                        },
                        style = TwinButtonStyle.GHOST,
                        testTag = "profile_delete_button"
                    )
                }
            }
        }
    }

    if (showEditCountryPicker) {
        CountryPickerDialog(
            selectedCode = editCountry,
            onSelect = {
                editCountry = it
                showEditCountryPicker = false
            },
            onDismiss = { showEditCountryPicker = false }
        )
    }

    collisionPrompt?.let { col ->
        GoogleCollisionSwitchDialog(
            collision = col,
            onConfirm = {
                collisionPrompt = null
                googleBusy = true
                googleError = null
                scope.launch {
                    container.socialBackend.signInOrLinkWithGoogle(col.pendingIdToken, confirmSwitch = true)
                        .onSuccess { res ->
                            googleBusy = false
                            when (res) {
                                is GoogleSignInResult.RestoredProfile -> {
                                    clearGuestModeIfNeeded(container)
                                    container.audioEngine.playUnlock()
                                    restoredBannerMessage = context.getString(R.string.google_account_restored_banner, res.profile.name)
                                }
                                is GoogleSignInResult.LinkedExistingProfile -> {
                                    clearGuestModeIfNeeded(container)
                                    container.audioEngine.playUnlock()
                                    googleNotice = context.getString(R.string.google_account_linked_success, res.profile.name)
                                }
                                else -> Unit
                            }
                        }
                        .onFailure { err ->
                            googleBusy = false
                            googleError = err.message ?: context.getString(R.string.google_signin_failed)
                        }
                }
            },
            onDismiss = { collisionPrompt = null }
        )
    }

    if (deleteConfirmStep == 1) {
        TwinConfirmDialog(
            title = stringResource(R.string.profile_delete_title1),
            body = stringResource(R.string.profile_delete_body1),
            confirmText = stringResource(R.string.btn_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = { deleteConfirmStep = 2 },
            onDismiss = { deleteConfirmStep = 0 }
        )
    } else if (deleteConfirmStep == 2) {
        TwinConfirmDialog(
            title = stringResource(R.string.profile_delete_title2),
            body = stringResource(R.string.profile_delete_body2),
            confirmText = stringResource(R.string.profile_delete_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                deleteConfirmStep = 0
                scope.launch {
                    container.socialBackend.deleteProfile()
                        .onSuccess {
                            restoredBannerMessage = null
                            googleNotice = null
                            runCatching { container.googleIdTokenProvider.clearCredentialState(context) }
                        }
                        .onFailure { err ->
                            if ((err as? SocialException)?.reason == SocialErrorReason.REAUTH_REQUIRED) {
                                showReauthDeleteDialog = true
                            } else {
                                deleteError = err.message ?: context.getString(R.string.google_signin_failed)
                            }
                        }
                }
            },
            onDismiss = { deleteConfirmStep = 0 }
        )
    }

    if (showReauthDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showReauthDeleteDialog = false },
            containerColor = colors.card,
            title = {
                Text(
                    text = stringResource(R.string.profile_reauth_delete_title).uppercase(),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.profile_reauth_delete_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showReauthDeleteDialog = false
                        googleBusy = true
                        deleteError = null
                        scope.launch {
                            when (val tokenOutcome = container.googleIdTokenProvider.requestGoogleIdToken(context)) {
                                GoogleIdTokenOutcome.Cancelled -> {
                                    googleBusy = false
                                }
                                is GoogleIdTokenOutcome.Failure -> {
                                    googleBusy = false
                                    deleteError = tokenOutcome.message
                                }
                                is GoogleIdTokenOutcome.Success -> {
                                    container.socialBackend.reauthenticateWithGoogleAndDelete(tokenOutcome.idToken)
                                        .onSuccess {
                                            restoredBannerMessage = null
                                            googleNotice = null
                                            runCatching { container.googleIdTokenProvider.clearCredentialState(context) }
                                        }
                                        .onFailure { err ->
                                            deleteError = err.message ?: context.getString(R.string.google_signin_failed)
                                        }
                                    googleBusy = false
                                }
                            }
                        }
                    },
                    modifier = Modifier.testTag("profile_reauth_delete_confirm")
                ) {
                    Text(stringResource(R.string.profile_reauth_delete_confirm).uppercase(), color = colors.orbA)
                }
            },
            dismissButton = {
                TextButton(onClick = { showReauthDeleteDialog = false }) {
                    Text(stringResource(R.string.btn_cancel).uppercase(), color = colors.ink)
                }
            },
            modifier = Modifier.testTag("profile_reauth_delete_dialog")
        )
    }
}

@Composable
internal fun GoogleCollisionSwitchDialog(
    collision: GoogleSignInResult.CollisionNeedsSwitch,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalTwinColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = {
            Text(
                text = stringResource(R.string.google_collision_title).uppercase(),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink
            )
        },
        text = {
            Text(
                text = stringResource(
                    R.string.google_collision_body,
                    collision.currentBest,
                    collision.currentFriendsCount
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("google_collision_confirm")
            ) {
                Text(stringResource(R.string.google_collision_confirm).uppercase(), color = colors.orbA)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.btn_cancel).uppercase(), color = colors.ink)
            }
        },
        modifier = Modifier.testTag("google_collision_dialog")
    )
}

@Composable
fun NotificationExplainerDialog(
    container: AppContainer,
    onDone: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val socialLocal by container.socialBackend.localState
        .collectAsStateWithLifecycle(initialValue = com.example.twin.data.prefs.SocialLocalState())
    val deniedTwice = socialLocal.notificationDeniedCount >=
        com.example.twin.platform.notifications.TwinNotificationHelper.MAX_DENIALS_BEFORE_SETTINGS_ONLY

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        scope.launch {
            container.socialStore.update {
                it.copy(
                    notificationExplainerShown = true,
                    notificationsEnabled = granted,
                    notificationDeniedCount = if (granted) 0 else it.notificationDeniedCount + 1
                )
            }
            container.syncReminderSchedule(granted)
            if (granted) {
                runCatching { container.socialBackend.syncFcmToken() }
            }
            onDone()
        }
    }

    AlertDialog(
        onDismissRequest = {
            scope.launch {
                container.socialStore.update { it.copy(notificationExplainerShown = true) }
                onDone()
            }
        },
        containerColor = colors.card,
        title = {
            Text(
                text = stringResource(R.string.notif_explainer_title).uppercase(),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink
            )
        },
        text = {
            Text(
                text = stringResource(
                    if (deniedTwice) R.string.notif_explainer_denied_body else R.string.notif_explainer_body
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val canPrompt = com.example.twin.platform.notifications.TwinNotificationHelper
                        .shouldShowSystemPermissionPrompt(
                            deniedCount = socialLocal.notificationDeniedCount,
                            hasPermission = com.example.twin.platform.notifications.TwinNotificationHelper
                                .hasNotificationPermission(context)
                        )
                    if (deniedTwice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        scope.launch {
                            container.socialStore.update { it.copy(notificationExplainerShown = true) }
                            com.example.twin.platform.notifications.TwinNotificationHelper
                                .openAppNotificationSettings(context)
                            onDone()
                        }
                    } else if (canPrompt) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        scope.launch {
                            container.socialStore.update {
                                it.copy(
                                    notificationExplainerShown = true,
                                    notificationsEnabled = true,
                                    notificationDeniedCount = 0
                                )
                            }
                            container.syncReminderSchedule(true)
                            runCatching { container.socialBackend.syncFcmToken() }
                            onDone()
                        }
                    }
                },
                modifier = Modifier.testTag("notif_explainer_allow_button")
            ) {
                Text(
                    stringResource(
                        if (deniedTwice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            R.string.notif_explainer_open_settings
                        } else {
                            R.string.notif_explainer_allow
                        }
                    ).uppercase(),
                    color = colors.orbA
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    scope.launch {
                        container.socialStore.update { it.copy(notificationExplainerShown = true) }
                        onDone()
                    }
                },
                modifier = Modifier.testTag("notif_explainer_dismiss_button")
            ) {
                Text(stringResource(R.string.notif_explainer_not_now).uppercase(), color = colors.ink)
            }
        },
        modifier = Modifier.testTag("notification_explainer_dialog")
    )
}

@Composable
internal fun CountryPickerDialog(
    selectedCode: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalTwinColors.current
    var filter by remember { mutableStateOf("") }
    val allCountries = remember { CountryUtils.selectableCountries() }
    val filtered = remember(filter, allCountries) {
        val q = filter.trim().lowercase()
        if (q.isEmpty()) allCountries
        else allCountries.filter { (code, name) ->
            code.lowercase().contains(q) || name.lowercase().contains(q)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        TwinCard(
            containerColor = colors.card,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .testTag("profile_country_dialog")
        ) {
            Text(
                text = stringResource(R.string.profile_country_picker_title).uppercase(),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                label = { Text(stringResource(R.string.profile_country_search_hint)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_country_search_input")
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
            ) {
                items(filtered, key = { it.first }) { (code, name) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .background(if (code == selectedCode) colors.laneA else Color.Transparent)
                            .clickable { onSelect(code) }
                            .padding(horizontal = 8.dp, vertical = 10.dp)
                            .testTag("profile_country_option_$code"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(text = CountryUtils.flagEmoji(code), style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "$name ($code)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.btn_cancel).uppercase(), color = colors.ink)
                }
            }
        }
    }
}
