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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.social.CodeUtils
import com.example.twin.domain.social.NicknameValidationResult
import com.example.twin.domain.social.NicknameValidator
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinConfirmDialog
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar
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
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawArc(
                color = Color(skin.secondaryHex),
                startAngle = -45f,
                sweepAngle = 180f,
                useCenter = true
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateProfileBottomSheet(
    container: AppContainer,
    onDismiss: () -> Unit,
    onCreated: () -> Unit
) {
    val colors = LocalTwinColors.current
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
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val blockedWords = remember(context) { NicknameValidator.loadBlockedWords(context) }

    var nickname by remember { mutableStateOf("") }
    var selectedOrb by remember(defaultOrb) { mutableStateOf(defaultOrb) }
    var submitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val validation = remember(nickname, blockedWords) { NicknameValidator.validate(nickname, blockedWords) }
    val avatarOptions = remember(unlockedIds) { CosmeticCatalog.unlockedAvatarOptions(unlockedIds) }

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
                        lifetimeRuns = lifetimeRuns
                    )
                    submitting = false
                    res.onSuccess {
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
}

@Composable
fun ProfileScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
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
    var copiedNotice by remember { mutableStateOf(false) }
    var saveFeedback by remember { mutableStateOf<String?>(null) }
    var deleteConfirmStep by remember { mutableIntStateOf(0) }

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
                        onCreated = {}
                    )
                }
            } else {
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
                                text = prof.name,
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
                                val msg = context.getString(R.string.friend_share_message, prof.friendCode, link)
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, msg)
                                }
                                runCatching { context.startActivity(Intent.createChooser(intent, context.getString(R.string.profile_share_invite))) }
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
                    saveFeedback?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(text = it, style = MaterialTheme.typography.labelSmall, color = colors.orbB)
                    }
                    Spacer(Modifier.height(10.dp))
                    TwinButton(
                        text = stringResource(R.string.profile_save_btn),
                        onClick = {
                            scope.launch {
                                val res = container.socialBackend.updateProfile(editName, editOrb)
                                saveFeedback = if (res.isSuccess) "Saved!" else (res.exceptionOrNull()?.message ?: "Save failed")
                            }
                        },
                        enabled = editValidation is NicknameValidationResult.Valid,
                        style = TwinButtonStyle.SECONDARY,
                        testTag = "profile_save_button"
                    )
                }

                TwinCard {
                    TwinButton(
                        text = stringResource(R.string.profile_delete_btn),
                        onClick = { deleteConfirmStep = 1 },
                        style = TwinButtonStyle.GHOST,
                        testTag = "profile_delete_button"
                    )
                }
            }
        }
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
                scope.launch { container.socialBackend.deleteProfile() }
            },
            onDismiss = { deleteConfirmStep = 0 }
        )
    }
}

@Composable
fun NotificationExplainerDialog(
    container: AppContainer,
    onDone: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        scope.launch {
            container.socialStore.update {
                it.copy(
                    notificationExplainerShown = true,
                    notificationsEnabled = granted || it.notificationsEnabled
                )
            }
            container.syncReminderSchedule(granted)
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
                text = stringResource(R.string.notif_explainer_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        scope.launch {
                            container.socialStore.update {
                                it.copy(notificationExplainerShown = true, notificationsEnabled = true)
                            }
                            container.syncReminderSchedule(true)
                            onDone()
                        }
                    }
                },
                modifier = Modifier.testTag("notif_explainer_allow_button")
            ) {
                Text(stringResource(R.string.notif_explainer_allow).uppercase(), color = colors.orbA)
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
