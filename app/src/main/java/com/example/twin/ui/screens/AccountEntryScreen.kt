package com.example.twin.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.social.CountryUtils
import com.example.twin.domain.social.GoogleSignInResult
import com.example.twin.domain.social.NicknameValidationResult
import com.example.twin.domain.social.NicknameValidator
import com.example.twin.platform.social.GoogleIdTokenOutcome
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.OrbPairBadge
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinToggleRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * First-launch account entry card shown right after the splash screen and before How-To.
 * - Sign in with Google: stores profile, name, scores, friends, and squads on the server/database.
 * - Continue as Guest: keeps all data strictly local on this device with zero database calls.
 */
@Composable
fun AccountEntryScreen(
    container: AppContainer,
    onContinue: () -> Unit,
    onExitApp: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    val unlockedIds by container.twinRepository.observeUnlockedIds()
        .collectAsStateWithLifecycle(initialValue = setOf("orb_classic"))
    val playerProfile by container.twinRepository.observeProfile()
        .collectAsStateWithLifecycle(initialValue = PlayerProfile())
    val blockedWords = remember(context) { NicknameValidator.loadBlockedWords(context) }

    var googleBusy by remember { mutableStateOf(false) }
    var guestBusy by remember { mutableStateOf(false) }
    var googleError by remember { mutableStateOf<String?>(null) }
    var googleConnectedNeedsProfile by remember { mutableStateOf(false) }
    var collisionPrompt by remember { mutableStateOf<GoogleSignInResult.CollisionNeedsSwitch?>(null) }

    var nickname by remember { mutableStateOf("") }
    var selectedOrb by remember(playerProfile.equippedOrbId) { mutableStateOf(playerProfile.equippedOrbId) }
    var selectedCountry by remember { mutableStateOf(CountryUtils.defaultCountryCode()) }
    var discoverable by remember { mutableStateOf(true) }
    var showOnWorldBoard by remember { mutableStateOf(true) }
    var showCountryPicker by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }

    val validation = remember(nickname, blockedWords) { NicknameValidator.validate(nickname, blockedWords) }
    val avatarOptions = remember(unlockedIds) { CosmeticCatalog.unlockedAvatarOptions(unlockedIds) }
    val backendAvailable = container.socialBackend.isAvailable

    fun finishOnboarding(isGuest: Boolean) {
        scope.launch {
            container.settingsRepository.completeAccountOnboarding(isGuest = isGuest)
            withContext(Dispatchers.Main) {
                onContinue()
            }
        }
    }

    fun launchGoogleSignIn() {
        if (googleBusy || guestBusy || !backendAvailable) return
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
                                is GoogleSignInResult.LinkedExistingProfile,
                                is GoogleSignInResult.RestoredProfile -> {
                                    container.audioEngine.playUnlock()
                                    finishOnboarding(isGuest = false)
                                }
                                is GoogleSignInResult.NeedsNewProfile -> {
                                    createError = null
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

    fun continueAsGuest() {
        if (guestBusy || googleBusy) return
        focusManager.clearFocus()
        guestBusy = true
        container.audioEngine.playUiTap()
        finishOnboarding(isGuest = true)
    }

    fun backFromGoogleProfileStep() {
        if (submitting) return
        focusManager.clearFocus()
        createError = null
        googleConnectedNeedsProfile = false
        scope.launch {
            container.socialBackend.signOutSocial {
                container.googleIdTokenProvider.clearCredentialState(context)
            }
        }
    }

    BackHandler {
        if (googleConnectedNeedsProfile) {
            backFromGoogleProfileStep()
        } else {
            onExitApp()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .drawBehind {
                // Subtle dual-lane backdrop echoing Twin's board without competing with the card
                val halfW = size.width / 2f
                drawRect(color = colors.laneA.copy(alpha = 0.22f), topLeft = Offset.Zero, size = Size(halfW, size.height))
                drawRect(color = colors.laneB.copy(alpha = 0.22f), topLeft = Offset(halfW, 0f), size = Size(halfW, size.height))
            }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp)
            .testTag("account_entry_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OrbPairBadge(orbSize = 38.dp)
                Text(
                    text = stringResource(R.string.app_name).uppercase(),
                    style = MaterialTheme.typography.displaySmall,
                    color = colors.ink
                )
            }

            TwinCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("account_entry_card")
            ) {
                AnimatedContent(
                    targetState = googleConnectedNeedsProfile,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    },
                    label = "account_entry_step"
                ) { needsProfile ->
                    if (!needsProfile) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = stringResource(R.string.account_entry_title).uppercase(),
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.ink,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = stringResource(R.string.account_entry_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.muted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )

                            TwinCard(
                                containerColor = colors.laneA,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    TwinButton(
                                        text = stringResource(R.string.google_signin_btn),
                                        onClick = { launchGoogleSignIn() },
                                        enabled = backendAvailable && !googleBusy && !guestBusy,
                                        testTag = "account_entry_google_button"
                                    )
                                    Text(
                                        text = if (backendAvailable) {
                                            stringResource(R.string.account_entry_google_caption)
                                        } else {
                                            stringResource(R.string.social_unavailable)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.ink.copy(alpha = 0.78f),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (googleBusy) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("account_entry_google_loading"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(
                                                color = colors.orbA,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }
                                    googleError?.let { err ->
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
                                                    .testTag("account_entry_google_error")
                                            )
                                            TextButton(
                                                onClick = { launchGoogleSignIn() },
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("account_entry_google_retry_button")
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.lb_retry).uppercase(),
                                                    color = colors.orbA
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                HorizontalDivider(
                                    modifier = Modifier.weight(1f),
                                    color = colors.ink.copy(alpha = 0.22f)
                                )
                                Text(
                                    text = stringResource(R.string.account_entry_or),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.muted
                                )
                                HorizontalDivider(
                                    modifier = Modifier.weight(1f),
                                    color = colors.ink.copy(alpha = 0.22f)
                                )
                            }

                            TwinCard(
                                containerColor = colors.laneB,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    TwinButton(
                                        text = stringResource(R.string.account_entry_guest_btn),
                                        onClick = { continueAsGuest() },
                                        enabled = !googleBusy && !guestBusy,
                                        style = TwinButtonStyle.SECONDARY,
                                        testTag = "account_entry_guest_button"
                                    )
                                    Text(
                                        text = stringResource(R.string.account_entry_guest_caption),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.ink.copy(alpha = 0.78f),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            Text(
                                text = stringResource(R.string.google_signin_coins_local),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.account_entry_title).uppercase(),
                                style = MaterialTheme.typography.headlineSmall,
                                color = colors.ink
                            )
                            TwinChip(
                                text = stringResource(R.string.google_signin_connected_badge),
                                containerColor = colors.laneB,
                                modifier = Modifier.testTag("account_entry_google_linked_badge")
                            )
                            Text(
                                text = stringResource(R.string.account_entry_create_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.muted
                            )
                            OutlinedTextField(
                                value = nickname,
                                onValueChange = { if (it.length <= 20) nickname = it },
                                label = { Text(stringResource(R.string.profile_nickname_label)) },
                                placeholder = { Text(stringResource(R.string.profile_nickname_hint)) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("account_entry_nickname_input")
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
                                    modifier = Modifier.testTag("account_entry_nickname_error")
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
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (isSelected) colors.laneA else Color.Transparent)
                                            .border(
                                                width = if (isSelected) 2.dp else 1.dp,
                                                color = if (isSelected) colors.ink else colors.muted.copy(alpha = 0.4f),
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .clickable { selectedOrb = skin.id }
                                            .padding(8.dp)
                                            .semantics { contentDescription = skin.name }
                                            .testTag("account_entry_orb_option_${skin.id}")
                                    ) {
                                        OrbAvatarCircle(
                                            orbId = skin.id,
                                            label = nickname.ifBlank { skin.name },
                                            size = 40.dp,
                                            desc = null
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
                                testTag = "account_entry_country_button"
                            )
                            TwinToggleRow(
                                title = stringResource(R.string.profile_discoverable_toggle),
                                checked = discoverable,
                                onCheckedChange = { discoverable = it },
                                testTag = "account_entry_discoverable_toggle"
                            )
                            TwinToggleRow(
                                title = stringResource(R.string.profile_show_on_world_board_toggle),
                                checked = showOnWorldBoard,
                                onCheckedChange = { showOnWorldBoard = it },
                                testTag = "account_entry_world_board_toggle"
                            )
                            createError?.let { err ->
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.orbA,
                                    modifier = Modifier.testTag("account_entry_create_error")
                                )
                            }
                            TwinButton(
                                text = stringResource(R.string.account_entry_create_btn),
                                onClick = {
                                    focusManager.clearFocus()
                                    submitting = true
                                    createError = null
                                    scope.launch {
                                        val res = container.socialBackend.createProfile(
                                            nickname = nickname,
                                            avatarOrb = selectedOrb,
                                            localBestScore = playerProfile.bestScore,
                                            lifetimeRuns = playerProfile.lifetimeRuns,
                                            country = selectedCountry,
                                            discoverable = discoverable,
                                            showOnWorldBoard = showOnWorldBoard
                                        )
                                        submitting = false
                                        res.onSuccess {
                                            container.audioEngine.playUnlock()
                                            finishOnboarding(isGuest = false)
                                        }.onFailure { err ->
                                            createError = err.message ?: context.getString(R.string.google_signin_failed)
                                        }
                                    }
                                },
                                enabled = !submitting && validation is NicknameValidationResult.Valid,
                                testTag = "account_entry_create_submit_button"
                            )
                            TwinButton(
                                text = stringResource(R.string.account_entry_back_btn),
                                onClick = { backFromGoogleProfileStep() },
                                enabled = !submitting,
                                style = TwinButtonStyle.GHOST,
                                testTag = "account_entry_back_button"
                            )
                        }
                    }
                }
            }
        }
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
                                is GoogleSignInResult.RestoredProfile,
                                is GoogleSignInResult.LinkedExistingProfile -> {
                                    container.audioEngine.playUnlock()
                                    finishOnboarding(isGuest = false)
                                }
                                is GoogleSignInResult.NeedsNewProfile -> {
                                    createError = null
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
