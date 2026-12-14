package com.nuvio.tv.ui.screens.profile

import androidx.tv.material3.MaterialTheme
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.util.contentTextDirection
import com.nuvio.tv.ui.theme.NuvioMotion

import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.ThemeColors
import com.nuvio.tv.ui.theme.brandWordmarkResource
import com.nuvio.tv.ui.theme.createFocusRingStyle

import android.graphics.Rect
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.focusable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.sync.SetProfilePinResult
import com.nuvio.tv.data.remote.supabase.AvatarCatalogItem
import com.nuvio.tv.data.remote.supabase.ProfileBackgroundCatalogItem
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.ui.components.AvatarPickerGrid
import com.nuvio.tv.ui.components.CustomProfileBackgroundImage
import com.nuvio.tv.ui.components.MemberBrandWordmark
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.ProfileBackgroundImage
import com.nuvio.tv.ui.components.ProfileBackgroundPicker
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import com.nuvio.tv.ui.components.ProfileEditorTab
import com.nuvio.tv.ui.components.ProfileEditorTabs
import com.nuvio.tv.ui.membership.Membership
import com.nuvio.tv.ui.util.rememberLongPressKeyTracker
import com.nuvio.tv.domain.model.ProfileBackgroundSelection
import com.nuvio.tv.domain.model.resolveProfileBackgroundSelection
import kotlinx.coroutines.delay

private object ProfileSelectionSpacing {
    val ScreenPaddingHorizontal = NuvioTheme.spacing.huge
    val ScreenPaddingVertical = NuvioTheme.spacing.xxxl
    val LogoHeight = 44.dp
    val LogoToHeading = 28.dp
    val HeadingToSubheading = NuvioTheme.spacing.md
    val GridItemGap = 28.dp
    val CompactGridItemGap = NuvioTheme.spacing.md
    val CardWidth = 152.dp
    val CompactCardWidth = 128.dp
    val CardPaddingHorizontal = 10.dp
    val CardPaddingVertical = NuvioTheme.spacing.sm
    val AvatarContainer = 126.dp
    val CompactAvatarContainer = 104.dp
    val CompactAvatarSize = 82.dp
    val CompactFocusedAvatarSize = 88.dp
    val CompactOuterAvatarSize = 98.dp
    val CompactFocusedOuterAvatarSize = 104.dp
    val AvatarToName = NuvioTheme.spacing.md
    val CompactAvatarToName = 10.dp
    val NameToMeta = NuvioTheme.spacing.sm
    val MetaSlotHeight = NuvioTheme.spacing.lg
    val EditorPanelMaxWidth = 980.dp
    val EditorPanelGap = 28.dp
    val EditorPreviewWidth = 280.dp
    val EditorPreviewAvatarSize = 112.dp
    val EditorFieldRadius = 14.dp
    val EditorPreviewTopOffset = 28.dp
    val EditorDividerHeight = 320.dp
    val EditorDividerSpacing = 18.dp
    val PinKickerToHeading = 14.dp
    val PinHeadingToBoxes = 42.dp
    val PinBoxesToSupport = 26.dp
    val PinBoxSize = 118.dp
    val PinBoxGap = 14.dp
    val PinSupportMaxWidth = 720.dp
}

private sealed interface ProfileBackgroundArtwork {
    data class Catalog(val background: ProfileBackgroundCatalogItem) : ProfileBackgroundArtwork
    data class Custom(val url: String) : ProfileBackgroundArtwork
}

private val ProfileCardFocusEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private const val ProfilePinLength = 4

enum class ProfileSelectionMode {
    Selection,
    Management
}

internal sealed interface ProfilePinOverlayState {
    val profile: UserProfile

    data class Unlock(override val profile: UserProfile) : ProfilePinOverlayState
    data class Set(override val profile: UserProfile, val currentPin: String? = null) : ProfilePinOverlayState
    data class VerifyCurrentForChange(override val profile: UserProfile) : ProfilePinOverlayState
    data class VerifyCurrentForRemove(override val profile: UserProfile) : ProfilePinOverlayState
    data class VerifyCurrentForDelete(override val profile: UserProfile) : ProfilePinOverlayState
}

private enum class ProfilePinEntryStage {
    Create,
    Confirm
}

private data class KeyboardVisibilityState(
    val isVisible: Boolean,
    val bottomPx: Int
)

@Composable
fun ProfileSelectionScreen(
    onProfileSelected: () -> Unit,
    onProfileClicked: () -> Unit = {},
    onProfileSelectionFailed: () -> Unit = {},
    onProfileFocusChanged: ((colorHex: String?, backgroundUrl: String?, memoryCacheKey: String?) -> Unit)? = null,
    onProfileThemeFocused: ((com.nuvio.tv.domain.model.AppTheme?) -> Unit)? = null,
    screenMode: ProfileSelectionMode = ProfileSelectionMode.Selection,
    onBackPress: (() -> Unit)? = null,
    viewModel: ProfileSelectionViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val profiles by viewModel.profiles.collectAsState()
    val activeProfileId by viewModel.activeProfileId.collectAsState()
    val avatarCatalog by viewModel.avatarCatalog.collectAsState()
    val profileBackgroundCatalog by viewModel.profileBackgroundCatalog.collectAsState()
    val hasProfileBackgroundAccess by viewModel.hasProfileBackgroundAccess.collectAsState()
    val isCreating by viewModel.isCreating.collectAsState()
    val isSaving by viewModel.isSaving.collectAsState()
    val isCopyingSettings by viewModel.isCopyingSettings.collectAsState()
    val profilePinEnabled by viewModel.profilePinEnabled.collectAsState()
    val isPinOperationInProgress by viewModel.isPinOperationInProgress.collectAsState()
    val avatarImageUrlsById = remember(avatarCatalog, profiles) {
        buildMap {
            avatarCatalog.forEach { avatar -> put(avatar.id, avatar.imageUrl) }
            profiles.mapNotNull(UserProfile::avatarId).forEach { avatarId ->
                viewModel.getAvatarImageUrl(avatarId)?.let { imageUrl -> putIfAbsent(avatarId, imageUrl) }
            }
        }
    }
    val profileBackgroundsById = remember(profileBackgroundCatalog) {
        profileBackgroundCatalog.associateBy { it.id }
    }
    val memberAccess = Membership.access
    var focusedAvatarColor by remember { mutableStateOf(NuvioPrimitives.blue500) }
    var focusedProfileId by remember { mutableStateOf<Int?>(null) }
    var showCreateProfile by remember { mutableStateOf(false) }
    var longPressedProfile by remember { mutableStateOf<UserProfile?>(null) }
    var suppressOptionsDialogFirstKeyUp by remember { mutableStateOf(true) }
    var profileToDelete by remember { mutableStateOf<UserProfile?>(null) }
    var profileToEdit by remember { mutableStateOf<UserProfile?>(null) }
    var settingsCopyTarget by remember { mutableStateOf<UserProfile?>(null) }
    var settingsCopyError by remember { mutableStateOf<String?>(null) }
    var pinOverlayState by remember { mutableStateOf<ProfilePinOverlayState?>(null) }
    var pinOverlayError by remember { mutableStateOf<String?>(null) }
    var profileActionMessage by remember { mutableStateOf<String?>(null) }
    val onProfileFocusedChange = remember(onProfileFocusChanged, onProfileThemeFocused) {
        { profile: UserProfile? ->
            focusedProfileId = profile?.id
            focusedAvatarColor = profile?.avatarColorHex?.let(::parseProfileColor) ?: Color(0xFF555555)
            Unit
        }
    }
    val focusedProfile = profiles.firstOrNull { it.id == focusedProfileId }
    val profileThemes by viewModel.profileThemes.collectAsState()
    val focusedBrandWordmarkRes = remember(focusedProfileId, profileThemes) {
        val pid = focusedProfileId ?: return@remember null
        val theme = profileThemes[pid]
        theme?.brandWordmarkResource
    }
    // NuvioTv-Clean: a profile just created in Settings > Profiles: offer to open it
    var openNewProfile by remember { mutableStateOf<UserProfile?>(null) }
    var openAfterPinFor by remember { mutableStateOf<Int?>(null) }
    val selectProfile: (Int) -> Unit = { profileId ->
        if (!viewModel.isSelectingProfile) {
            onProfileClicked()
            viewModel.selectProfile(
                id = profileId,
                onComplete = onProfileSelected,
                onFailure = {
                    pinOverlayState = null
                    onProfileSelectionFailed()
                    profileActionMessage = context.getString(R.string.account_error_generic_retry)
                }
            )
        }
    }
    val isManagementMode = screenMode == ProfileSelectionMode.Management
    val screenTitle = if (isManagementMode) {
        stringResource(R.string.profile_manage_title)
    } else {
        stringResource(R.string.profile_selection_title)
    }
    val screenSubtitle = if (isManagementMode) {
        stringResource(R.string.profile_manage_subtitle)
    } else {
        stringResource(R.string.profile_selection_subtitle)
    }
    val screenHint = if (isManagementMode) {
        stringResource(R.string.profile_manage_hint)
    } else {
        stringResource(R.string.profile_selection_hint)
    }

    if (onBackPress != null) {
        BackHandler(onBack = onBackPress)
    }

    LaunchedEffect(profiles, activeProfileId) {
        val targetProfile = profiles.firstOrNull { it.id == focusedProfileId }
            ?: profiles.firstOrNull { it.id == activeProfileId }
            ?: profiles.firstOrNull()
        targetProfile?.let { profile ->
            focusedProfileId = profile.id
            focusedAvatarColor = parseProfileColor(profile.avatarColorHex)
        }
    }

    LaunchedEffect(profileToEdit, hasProfileBackgroundAccess) {
        if (profileToEdit != null && hasProfileBackgroundAccess) {
            viewModel.preloadProfileBackgrounds()
        }
    }

    // Close overlay when profile creation succeeds
    LaunchedEffect(isCreating) {
        if (!isCreating && showCreateProfile) {
            // Check if a new profile was just added
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val overlayProfileColor = pinOverlayState?.profile?.avatarColorHex?.let(::parseProfileColor)
        val backgroundProfile = pinOverlayState?.profile ?: focusedProfile
        val backgroundSelection = resolveProfileBackgroundSelection(
            profile = backgroundProfile,
            entitlements = memberAccess.entitlements
        )
        LaunchedEffect(backgroundSelection) {
            val selectedId = (backgroundSelection as? ProfileBackgroundSelection.Catalog)?.id
            if (selectedId != null) viewModel.loadProfileBackground(selectedId)
        }
        val profileBackground = when (backgroundSelection) {
            is ProfileBackgroundSelection.Catalog -> profileBackgroundsById[backgroundSelection.id]
                ?.takeIf { it.imageFile != null }
                ?.let {
                ProfileBackgroundArtwork.Catalog(it)
            }
            is ProfileBackgroundSelection.Custom -> ProfileBackgroundArtwork.Custom(backgroundSelection.url)
            null -> null
        }

        // Keep splash background in sync with whichever profile is focused
        // so the splash matches after the user clicks.
        LaunchedEffect(profileBackground, backgroundProfile) {
            val bgUrl = when (profileBackground) {
                is ProfileBackgroundArtwork.Custom -> profileBackground.url
                is ProfileBackgroundArtwork.Catalog -> profileBackground.background.imageFile?.toURI()?.toString()
                null -> null
            }
            val cacheKey = when (profileBackground) {
                is ProfileBackgroundArtwork.Catalog -> "profile-background-${profileBackground.background.id}-v${profileBackground.background.assetVersion}"
                is ProfileBackgroundArtwork.Custom -> "custom-profile-background-${profileBackground.url}"
                null -> null
            }
            onProfileFocusChanged?.invoke(
                backgroundProfile?.avatarColorHex,
                bgUrl,
                cacheKey
            )
        }

        LaunchedEffect(focusedProfileId, profileThemes) {
            val theme = focusedProfileId?.let { profileThemes[it] }
            onProfileThemeFocused?.invoke(theme)
        }

        ProfileSelectionBackground(
            focusedAvatarColor = overlayProfileColor ?: focusedAvatarColor,
            profileBackground = profileBackground
        )
        // NuvioTv-Clean: family film posters sliding like film in a projector, behind both the
        // profile choice and the PIN screen (one strip set, so it keeps moving between them)
        PinFilmStripBackdrop()

        AnimatedContent(
            targetState = pinOverlayState,
            transitionSpec = {
                val entering = fadeIn(tween(240)) + slideInHorizontally(
                    animationSpec = tween(320, easing = ProfileCardFocusEasing),
                    initialOffsetX = { fullWidth ->
                        if (targetState == null) -fullWidth / 10 else fullWidth / 12
                    }
                )
                val exiting = fadeOut(tween(NuvioMotion.tokens.durations.fast)) + slideOutHorizontally(
                    animationSpec = tween(240),
                    targetOffsetX = { fullWidth ->
                        if (targetState == null) fullWidth / 12 else -fullWidth / 12
                    }
                )
                entering togetherWith exiting
            },
            modifier = Modifier.fillMaxSize(),
            label = "profilePinTransition"
        ) { activePinOverlay ->
            if (activePinOverlay == null) {
                ProfileSelectionMainContent(
                    screenTitle = screenTitle,
                    screenSubtitle = screenSubtitle,
                    screenHint = screenHint,
                    isManagementMode = isManagementMode,
                    profiles = profiles,
                    activeProfileId = activeProfileId,
                    canAddProfile = viewModel.canAddProfile,
                    profilePinEnabled = profilePinEnabled,
                    avatarImageUrlsById = avatarImageUrlsById,
                    brandWordmarkRes = focusedBrandWordmarkRes,
                    profileThemes = profileThemes,
                    onProfileFocused = onProfileFocusedChange,
                    onProfileSelected = { profile ->
                        if (isManagementMode) {
                            suppressOptionsDialogFirstKeyUp = false
                            longPressedProfile = profile
                        } else {
                            if (profilePinEnabled[profile.id] == true) {
                                pinOverlayError = null
                                pinOverlayState = ProfilePinOverlayState.Unlock(profile)
                            } else {
                                // NuvioTv-Clean: straight into the app (the curtain welcome was
                                // replaced by the opening animation, December 2026)
                                selectProfile(profile.id)
                            }
                        }
                    },
                    onProfileLongPress = { profile ->
                        suppressOptionsDialogFirstKeyUp = true
                        longPressedProfile = profile
                    },
                    onAddProfileClick = { showCreateProfile = true }
                )
            } else {
                ProfilePinOverlay(
                    state = activePinOverlay,
                    isWorking = isPinOperationInProgress,
                    errorMessage = pinOverlayError,
                    onClearError = { pinOverlayError = null },
                    onDismiss = {
                        pinOverlayState = null
                        pinOverlayError = null
                    },
                    onSubmit = { pin ->
                        when (activePinOverlay) {
                            is ProfilePinOverlayState.Set -> {
                                viewModel.setProfilePin(
                                    activePinOverlay.profile.id,
                                    pin,
                                    activePinOverlay.currentPin
                                ) { result ->
                                    when (result) {
                                        is SetProfilePinResult.Success -> {
                                            pinOverlayState = null
                                            pinOverlayError = null
                                            if (openAfterPinFor == activePinOverlay.profile.id) {
                                                openAfterPinFor = null
                                                openNewProfile = activePinOverlay.profile
                                            }
                                            profileActionMessage = context.getString(R.string.profile_pin_saved_for_profile, activePinOverlay.profile.name)
                                        }
                                        is SetProfilePinResult.CurrentPinRequired -> {
                                            pinOverlayState = ProfilePinOverlayState.VerifyCurrentForChange(
                                                activePinOverlay.profile
                                            )
                                            pinOverlayError = context.getString(R.string.profile_pin_current_required)
                                        }
                                        is SetProfilePinResult.Failure -> {
                                            pinOverlayError = context.getString(R.string.profile_pin_save_error)
                                        }
                                    }
                                }
                            }

                            is ProfilePinOverlayState.Unlock -> {
                                viewModel.verifyProfilePin(activePinOverlay.profile.id, pin) { result ->
                                    result.onSuccess { verify ->
                                        if (verify.unlocked) {
                                            pinOverlayError = null
                                            // NuvioTv-Clean: straight into the app. The PIN screen stays
                                            // until the app moves on: closing it here showed the profile
                                            // cards for a moment
                                            selectProfile(activePinOverlay.profile.id)
                                        } else {
                                            pinOverlayError = if (verify.retryAfterSeconds > 0) {
                                                context.getString(R.string.profile_pin_locked, verify.retryAfterSeconds)
                                            } else {
                                                context.getString(R.string.profile_pin_invalid)
                                            }
                                        }
                                    }.onFailure {
                                        pinOverlayError = context.getString(R.string.profile_pin_verify_error)
                                    }
                                }
                            }

                            is ProfilePinOverlayState.VerifyCurrentForChange -> {
                                viewModel.verifyProfilePin(activePinOverlay.profile.id, pin) { result ->
                                    result.onSuccess { verify ->
                                        if (verify.unlocked) {
                                            pinOverlayError = null
                                            pinOverlayState = ProfilePinOverlayState.Set(
                                                profile = activePinOverlay.profile,
                                                currentPin = pin
                                            )
                                        } else {
                                            pinOverlayError = if (verify.retryAfterSeconds > 0) {
                                                context.getString(R.string.profile_pin_locked, verify.retryAfterSeconds)
                                            } else {
                                                context.getString(R.string.profile_pin_incorrect)
                                            }
                                        }
                                    }.onFailure {
                                        pinOverlayError = context.getString(R.string.profile_pin_verify_error)
                                    }
                                }
                            }

                            is ProfilePinOverlayState.VerifyCurrentForRemove -> {
                                viewModel.clearProfilePin(
                                    profileId = activePinOverlay.profile.id,
                                    currentPin = pin
                                ) { success ->
                                    if (success) {
                                        pinOverlayError = null
                                        pinOverlayState = null
                                        profileActionMessage = context.getString(R.string.profile_pin_lock_removed_for_profile, activePinOverlay.profile.name)
                                    } else {
                                        pinOverlayError = context.getString(R.string.profile_pin_incorrect)
                                    }
                                }
                            }

                            is ProfilePinOverlayState.VerifyCurrentForDelete -> {
                                viewModel.verifyProfilePin(activePinOverlay.profile.id, pin) { result ->
                                    result.onSuccess { verify ->
                                        if (verify.unlocked) {
                                            pinOverlayError = null
                                            pinOverlayState = null
                                            profileToDelete = activePinOverlay.profile
                                        } else {
                                            pinOverlayError = if (verify.retryAfterSeconds > 0) {
                                                context.getString(R.string.profile_pin_locked, verify.retryAfterSeconds)
                                            } else {
                                                context.getString(R.string.profile_pin_incorrect)
                                            }
                                        }
                                    }.onFailure {
                                        pinOverlayError = context.getString(R.string.profile_pin_verify_error)
                                    }
                                }
                            }
                        }
                    }
                )
            }
        }

        openNewProfile?.let { profile ->
            OpenNewProfileDialog(
                name = profile.name,
                onOpen = {
                    openNewProfile = null
                    com.nuvio.tv.core.cleanstream.CleanStreamProfileSwitch.request()
                },
                onStay = { openNewProfile = null },
            )
        }

        // Create Profile Overlay
        AnimatedVisibility(
            visible = showCreateProfile,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(150))
        ) {
            CreateProfileOverlay(
                profiles = profiles,
                avatarCatalog = avatarCatalog,
                isCreating = isCreating,
                onDismiss = { if (!isCreating) showCreateProfile = false },
                onCreateProfile = { name, colorHex, avatarId, copyFromProfileId, copyProviderCredentials, forAdults, arabic, addPin, skipKinds ->
                    viewModel.createProfile(
                        name = name,
                        avatarColorHex = colorHex,
                        avatarId = avatarId,
                        copyFromProfileId = copyFromProfileId,
                        copyProviderCredentials = copyProviderCredentials
                    ) { result ->
                        when (result) {
                            is CreateProfileResult.Created -> {
                                // NuvioTv-Clean: the kind chosen above (adults: scene card)
                                com.nuvio.tv.core.cleanstream.CleanStreamSettings.setSkipWithButtonFor(context, result.profile.id, forAdults)
                                com.nuvio.tv.core.cleanstream.CleanStreamLanguage.setForProfile(context, result.profile.id, arabic)
                                // ...and what it skips (kissing, nudity...)
                                com.nuvio.tv.ui.components.saveFilterChoices(context, result.profile.id, skipKinds)
                                showCreateProfile = false
                                // NuvioTv-Clean: "Add a PIN" was chosen: set it straight away
                                if (addPin) {
                                    pinOverlayError = null
                                    pinOverlayState = ProfilePinOverlayState.Set(result.profile)
                                    if (isManagementMode) openAfterPinFor = result.profile.id
                                } else if (isManagementMode) {
                                    openNewProfile = result.profile
                                }
                                val sourceName = profiles.firstOrNull { it.id == copyFromProfileId }?.name
                                if (result.settingsCopyResult?.isSuccess == true && sourceName != null) {
                                    profileActionMessage = context.getString(
                                        R.string.profile_copy_settings_created_success,
                                        sourceName
                                    )
                                } else if (result.settingsCopyResult?.isFailure == true) {
                                    profileActionMessage = context.getString(
                                        R.string.profile_copy_settings_created_error
                                    )
                                }
                            }
                            CreateProfileResult.Failed -> {
                                profileActionMessage = context.getString(R.string.profile_create_error)
                            }
                            // NuvioTv-Clean: nothing created, the account couldn't be reached
                            CreateProfileResult.AccountUnreachable -> {
                                profileActionMessage = com.nuvio.tv.core.cleanstream.CleanText.t(
                                    "Couldn't reach your Nuvio account, so the profile wasn't made. Check the internet and try again.",
                                    "تعذر الوصول إلى حسابك في نوفيو، لذلك لم يُنشأ الملف. تحقق من الإنترنت وحاول مرة أخرى.",
                                )
                            }
                        }
                    }
                }
            )
        }

        // Edit Profile Overlay
        profileToEdit?.let { profile ->
            EditProfileOverlay(
                profile = profile,
                avatarCatalog = avatarCatalog,
                profileBackgroundCatalog = profileBackgroundCatalog,
                hasProfileBackgroundAccess = hasProfileBackgroundAccess,
                isSaving = isSaving,
                avatarUrlResolver = { avatarId -> viewModel.getAvatarImageUrl(avatarId) },
                onDismiss = { profileToEdit = null },
                onSaveProfile = { updated ->
                    viewModel.updateProfile(updated)
                    profileToEdit = null
                }
            )
        }

        LaunchedEffect(profileActionMessage) {
            if (profileActionMessage != null) {
                delay(2600)
                profileActionMessage = null
            }
        }

        AnimatedVisibility(
            visible = profileActionMessage != null,
            enter = fadeIn(tween(NuvioMotion.tokens.durations.fast)),
            exit = fadeOut(tween(NuvioMotion.tokens.durations.fast)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            profileActionMessage?.let { message ->
                Box(
                    modifier = Modifier
                        .padding(bottom = 34.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .border(
                            width = NuvioTheme.spacing.hairline,
                            color = Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(999.dp)
                        )
                        .padding(horizontal = NuvioTheme.spacing.xl, vertical = 14.dp)
                ) {
                    Text(
                        text = message,
                        color = NuvioTheme.colors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Long-press options dialog (Edit / Delete)
        longPressedProfile?.let { profile ->
            val primaryDialogFocusRequester = remember(profile.id) { FocusRequester() }
            LaunchedEffect(profile.id) {
                repeat(2) { withFrameNanos { } }
                runCatching { primaryDialogFocusRequester.requestFocus() }
            }
            NuvioDialog(
                onDismiss = { longPressedProfile = null },
                title = stringResource(R.string.profile_selection_options_title),
                width = 360.dp,
                suppressFirstKeyUp = suppressOptionsDialogFirstKeyUp
            ) {
                Button(
                    onClick = {
                        longPressedProfile = null
                        profileToEdit = profile
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(primaryDialogFocusRequester),
                    colors = ButtonDefaults.colors(
                        containerColor = NuvioTheme.colors.BackgroundCard,
                        contentColor = NuvioTheme.colors.TextPrimary
                    )
                ) {
                    Text(stringResource(R.string.profile_edit_label))
                }

                if (profiles.size > 1) {
                    Button(
                        onClick = {
                            longPressedProfile = null
                            settingsCopyError = null
                            settingsCopyTarget = profile
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.colors(
                            containerColor = NuvioTheme.colors.BackgroundCard,
                            contentColor = NuvioTheme.colors.TextPrimary
                        )
                    ) {
                        Text(stringResource(R.string.profile_copy_settings_label))
                    }
                }

                Button(
                    onClick = {
                        longPressedProfile = null
                        pinOverlayError = null
                        pinOverlayState = if (profilePinEnabled[profile.id] == true) {
                            ProfilePinOverlayState.VerifyCurrentForChange(profile)
                        } else {
                            ProfilePinOverlayState.Set(profile)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.colors(
                        containerColor = NuvioTheme.colors.BackgroundCard,
                        contentColor = NuvioTheme.colors.TextPrimary
                    )
                ) {
                    Text(
                        if (profilePinEnabled[profile.id] == true) {
                            stringResource(R.string.profile_pin_change)
                        } else {
                            stringResource(R.string.profile_pin_set)
                        }
                    )
                }

                if (profilePinEnabled[profile.id] == true) {
                    Button(
                        onClick = {
                            longPressedProfile = null
                            pinOverlayError = null
                            pinOverlayState = ProfilePinOverlayState.VerifyCurrentForRemove(profile)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.colors(
                            containerColor = NuvioTheme.colors.BackgroundCard,
                            contentColor = NuvioTheme.colors.TextPrimary
                        )
                    ) {
                        Text(stringResource(R.string.profile_pin_remove))
                    }
                }

                if (!profile.isPrimary) {
                    Button(
                        onClick = {
                            longPressedProfile = null
                            if (profilePinEnabled[profile.id] == true) {
                                pinOverlayError = null
                                pinOverlayState = ProfilePinOverlayState.VerifyCurrentForDelete(profile)
                            } else {
                                profileToDelete = profile
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.colors(
                            containerColor = Color(0xFF4A2323),
                            contentColor = NuvioTheme.colors.TextPrimary
                        )
                    ) {
                        Text(stringResource(R.string.profile_delete))
                    }
                }
            }
        }

        settingsCopyTarget?.let { targetProfile ->
            CopyProfileSettingsDialog(
                profiles = profiles,
                targetProfile = targetProfile,
                isCopying = isCopyingSettings,
                errorMessage = settingsCopyError,
                onDismiss = {
                    settingsCopyError = null
                    settingsCopyTarget = null
                },
                onCopy = { sourceProfileId, copyProviderCredentials ->
                    settingsCopyError = null
                    val sourceName = profiles.firstOrNull { it.id == sourceProfileId }?.name.orEmpty()
                    viewModel.copyProfileSettings(
                        sourceProfileId = sourceProfileId,
                        targetProfileId = targetProfile.id,
                        copyProviderCredentials = copyProviderCredentials
                    ) { result ->
                        if (result.isSuccess) {
                            settingsCopyTarget = null
                            profileActionMessage = context.getString(
                                R.string.profile_copy_settings_success,
                                sourceName,
                                targetProfile.name
                            )
                        } else {
                            settingsCopyError = context.getString(R.string.profile_copy_settings_error)
                        }
                    }
                }
            )
        }

        // Delete confirmation dialog
        profileToDelete?.let { profile ->
            val primaryDialogFocusRequester = remember(profile.id) { FocusRequester() }
            LaunchedEffect(profile.id) {
                repeat(2) { withFrameNanos { } }
                runCatching { primaryDialogFocusRequester.requestFocus() }
            }
            NuvioDialog(
                onDismiss = { profileToDelete = null },
                title = stringResource(R.string.profile_delete_confirm_title),
                subtitle = stringResource(R.string.profile_delete_confirm_subtitle),
                width = 420.dp,
                suppressFirstKeyUp = false
            ) {
                Button(
                    onClick = {
                        viewModel.deleteProfile(profile.id)
                        profileToDelete = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(primaryDialogFocusRequester),
                    colors = ButtonDefaults.colors(
                        containerColor = Color(0xFF4A2323),
                        contentColor = NuvioTheme.colors.TextPrimary
                    )
                ) {
                    Text(stringResource(R.string.profile_delete_btn))
                }
            }
        }
    }
}

@Composable
private fun ProfileSelectionBackground(
    focusedAvatarColor: Color,
    profileBackground: ProfileBackgroundArtwork?
) {
    val animatedAvatarColor by animateColorAsState(
        targetValue = focusedAvatarColor,
        animationSpec = tween(durationMillis = 520),
        label = "focusedAvatarColor"
    )
    // Use fixed dark colors so the gradient is consistent.
    // Otherwise, profile selector and splash screen needs to know about user template
    val baseBg = Color(0xFF121212)
    val baseBgElevated = NuvioPrimitives.neutral875
    val gradientTop = lerp(baseBgElevated, animatedAvatarColor, 0.3f)
    val gradientMid = lerp(baseBg, animatedAvatarColor, 0.14f)
    val halfFadeStrong = animatedAvatarColor.copy(alpha = 0.26f)
    val halfFadeSoft = animatedAvatarColor.copy(alpha = 0.08f)

    AnimatedContent(
        targetState = profileBackground,
        transitionSpec = {
            fadeIn(tween(320)) togetherWith fadeOut(tween(240))
        },
        contentKey = { background ->
            when (background) {
                is ProfileBackgroundArtwork.Catalog -> "catalog:${background.background.id}"
                is ProfileBackgroundArtwork.Custom -> "custom:${background.url}"
                null -> null
            }
        },
        modifier = Modifier.fillMaxSize(),
        label = "profileBackground"
    ) { background ->
        when (background) {
            is ProfileBackgroundArtwork.Catalog -> ProfileBackgroundImage(
                background = background.background,
                contentDescription = null,
                modifier = Modifier.fillMaxSize()
            )
            is ProfileBackgroundArtwork.Custom -> CustomProfileBackgroundImage(
                imageUrl = background.url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize()
            )
            null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .background(
                            brush = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0f to gradientTop,
                                    0.42f to gradientMid,
                                    1f to baseBg
                                )
                            )
                        )
                        .background(
                            brush = Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0f to halfFadeStrong,
                                    0.45f to halfFadeSoft,
                                    0.72f to Color.Transparent,
                                    1f to Color.Transparent
                                )
                            )
                        )
                )
            }
        }
    }
}

@Composable
private fun ProfileSelectionMainContent(
    screenTitle: String,
    screenSubtitle: String,
    screenHint: String,
    isManagementMode: Boolean,
    profiles: List<UserProfile>,
    activeProfileId: Int,
    canAddProfile: Boolean,
    profilePinEnabled: Map<Int, Boolean>,
    avatarImageUrlsById: Map<String, String>,
    brandWordmarkRes: Int? = null,
    profileThemes: Map<Int, com.nuvio.tv.domain.model.AppTheme> = emptyMap(),
    onProfileFocused: (UserProfile?) -> Unit,
    onProfileSelected: (UserProfile) -> Unit,
    onProfileLongPress: (UserProfile) -> Unit,
    onAddProfileClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                horizontal = ProfileSelectionSpacing.ScreenPaddingHorizontal,
                vertical = ProfileSelectionSpacing.ScreenPaddingVertical
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        MemberBrandWordmark(
            height = ProfileSelectionSpacing.LogoHeight,
            contentDescription = stringResource(R.string.cd_nuvio_logo),
            drawableOverride = brandWordmarkRes
        )

        Spacer(modifier = Modifier.height(ProfileSelectionSpacing.LogoToHeading))

        Text(
            text = screenTitle,
            color = NuvioTheme.colors.TextPrimary,
            fontSize = 44.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp
        )

        Spacer(modifier = Modifier.height(ProfileSelectionSpacing.HeadingToSubheading))

        Text(
            text = screenSubtitle,
            color = NuvioTheme.colors.TextSecondary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium
        )

        Spacer(modifier = Modifier.weight(1f, fill = true))

        ProfileGrid(
            profiles = profiles,
            activeProfileId = activeProfileId,
            isManagementMode = isManagementMode,
            canAddProfile = canAddProfile,
            profilePinEnabled = profilePinEnabled,
            avatarImageUrlsById = avatarImageUrlsById,
            profileThemes = profileThemes,
            onProfileFocused = onProfileFocused,
            onProfileSelected = onProfileSelected,
            onProfileLongPress = onProfileLongPress,
            onAddProfileClick = onAddProfileClick
        )

        Spacer(modifier = Modifier.weight(1f, fill = true))

        Text(
            text = screenHint,
            color = NuvioTheme.colors.TextTertiary.copy(alpha = 0.9f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ProfileGrid(
    profiles: List<UserProfile>,
    activeProfileId: Int,
    isManagementMode: Boolean,
    canAddProfile: Boolean,
    profilePinEnabled: Map<Int, Boolean>,
    avatarImageUrlsById: Map<String, String>,
    profileThemes: Map<Int, com.nuvio.tv.domain.model.AppTheme> = emptyMap(),
    onProfileFocused: (UserProfile?) -> Unit,
    onProfileSelected: (UserProfile) -> Unit,
    onProfileLongPress: (UserProfile) -> Unit,
    onAddProfileClick: () -> Unit
) {
    val totalItems = profiles.size + if (canAddProfile) 1 else 0
    val initialFocusIndex = remember(profiles, activeProfileId, canAddProfile) {
        profiles.indexOfFirst { it.id == activeProfileId }
            .takeIf { it >= 0 }
            ?: if (profiles.isNotEmpty()) 0 else if (canAddProfile) 0 else -1
    }
    val focusRequesters = remember(totalItems) {
        List(totalItems) { FocusRequester() }
    }

    LaunchedEffect(totalItems, initialFocusIndex, isManagementMode) {
        repeat(2) { withFrameNanos { } }
        if (focusRequesters.isNotEmpty() && initialFocusIndex in focusRequesters.indices) {
            runCatching { focusRequesters[initialFocusIndex].requestFocus() }
        }
    }

    if (profiles.isEmpty() && !canAddProfile) {
        Text(
            text = stringResource(R.string.profile_selection_empty),
            color = NuvioTheme.colors.TextSecondary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium
        )
    } else {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val defaultGridWidth = profileGridWidth(
                itemCount = totalItems,
                cardWidth = ProfileSelectionSpacing.CardWidth,
                itemGap = ProfileSelectionSpacing.GridItemGap
            )
            val fullSizeTightGridWidth = profileGridWidth(
                itemCount = totalItems,
                cardWidth = ProfileSelectionSpacing.CardWidth,
                itemGap = ProfileSelectionSpacing.CompactGridItemGap
            )
            val useCompactCards = defaultGridWidth > maxWidth && fullSizeTightGridWidth > maxWidth
            val gridItemGap = if (defaultGridWidth > maxWidth) {
                ProfileSelectionSpacing.CompactGridItemGap
            } else {
                ProfileSelectionSpacing.GridItemGap
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(gridItemGap),
                verticalAlignment = Alignment.Top
            ) {
                profiles.forEachIndexed { index, profile ->
                    ProfileCard(
                        profile = profile,
                        avatarImageUrl = profile.avatarUrl?.takeIf { it.isNotBlank() }
                            ?: profile.avatarId?.let(avatarImageUrlsById::get),
                        focusRequester = focusRequesters[index],
                        compact = useCompactCards,
                        profileTheme = profileThemes[profile.id],
                        onFocused = { onProfileFocused(profile) },
                        onClick = { onProfileSelected(profile) },
                        onLongPress = { onProfileLongPress(profile) }
                    )
                }
                if (canAddProfile) {
                    AddProfileCard(
                        focusRequester = focusRequesters[profiles.size],
                        compact = useCompactCards,
                        onFocused = { onProfileFocused(null) },
                        onClick = onAddProfileClick
                    )
                }
            }
        }
    }
}

private fun profileGridWidth(
    itemCount: Int,
    cardWidth: Dp,
    itemGap: Dp
): Dp {
    if (itemCount <= 0) return 0.dp
    val gapCount = itemCount - 1
    return (cardWidth.value * itemCount + itemGap.value * gapCount).dp
}

@Composable
private fun ProfileCard(
    profile: UserProfile,
    avatarImageUrl: String?,
    focusRequester: FocusRequester,
    compact: Boolean,
    profileTheme: com.nuvio.tv.domain.model.AppTheme? = null,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongPress: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    var longPressTriggered by remember { mutableStateOf(false) }
    val longPressKeyTracker = rememberLongPressKeyTracker()
    val interactionSource = remember { MutableInteractionSource() }
    val focusProgress by animateFloatAsState(
        targetValue = if (isFocused) 1f else 0f,
        animationSpec = tween(durationMillis = 210, easing = ProfileCardFocusEasing),
        label = "profileFocusProgress"
    )
    val profileFocusRing = remember(profileTheme) {
        profileTheme?.let {
            createFocusRingStyle(ThemeColors.getColorPalette(it))
        }
    }
    val itemScale = 1f + (0.04f * focusProgress)
    val avatarSize = androidx.compose.ui.unit.lerp(
        if (compact) ProfileSelectionSpacing.CompactAvatarSize else 96.dp,
        if (compact) ProfileSelectionSpacing.CompactFocusedAvatarSize else 102.dp,
        focusProgress
    )
    val outerAvatarSize = androidx.compose.ui.unit.lerp(
        if (compact) ProfileSelectionSpacing.CompactOuterAvatarSize else 114.dp,
        if (compact) ProfileSelectionSpacing.CompactFocusedOuterAvatarSize else 122.dp,
        focusProgress
    )
    val ringWidth = androidx.compose.ui.unit.lerp(NuvioTheme.spacing.hairline, 3.dp, focusProgress)
    val nameColor = lerp(
        NuvioTheme.colors.TextSecondary,
        NuvioTheme.colors.TextPrimary,
        focusProgress
    )
    val nameWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium

    Column(
        modifier = Modifier
            .width(
                if (compact) ProfileSelectionSpacing.CompactCardWidth
                else ProfileSelectionSpacing.CardWidth
            )
            .graphicsLayer {
                scaleX = itemScale
                scaleY = itemScale
            }
            .focusRequester(focusRequester)
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                    if (native.keyCode == AndroidKeyEvent.KEYCODE_MENU) {
                        longPressTriggered = true
                        onLongPress()
                        return@onPreviewKeyEvent true
                    }
                }
                if (longPressKeyTracker.handle(native, ::isProfileSelectKey) {
                        longPressTriggered = true
                        onLongPress()
                    }
                ) {
                    if (native.action == AndroidKeyEvent.ACTION_UP) {
                        longPressTriggered = false
                    }
                    return@onPreviewKeyEvent true
                }
                if (native.action == AndroidKeyEvent.ACTION_UP &&
                    longPressTriggered &&
                    (isProfileSelectKey(native.keyCode) || native.keyCode == AndroidKeyEvent.KEYCODE_MENU)
                ) {
                    longPressTriggered = false
                    return@onPreviewKeyEvent true
                }
                false
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .semantics { role = Role.Button }
            .padding(
                horizontal = ProfileSelectionSpacing.CardPaddingHorizontal,
                vertical = ProfileSelectionSpacing.CardPaddingVertical
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(
                if (compact) ProfileSelectionSpacing.CompactAvatarContainer
                else ProfileSelectionSpacing.AvatarContainer
            ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(outerAvatarSize)
                    .clip(CircleShape)
                    .border(
                        width = NuvioTheme.spacing.hairline,
                        color = NuvioTheme.colors.Border.copy(alpha = 0.75f),
                        shape = CircleShape
                    )
                    .border(
                        border = (profileFocusRing ?: NuvioTheme.focusRing).border(ringWidth, focusProgress),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                ProfileAvatarCircle(
                    name = profile.name,
                    colorHex = profile.avatarColorHex,
                    size = avatarSize,
                    avatarImageUrl = avatarImageUrl
                )
            }

            if (profile.isPrimary) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = NuvioTheme.spacing.xxs, y = NuvioTheme.spacing.hairline)
                        .size(if (compact) 22.dp else 26.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFFB300), CircleShape)
                        .border(
                            width = NuvioTheme.spacing.xxs,
                            color = NuvioTheme.colors.Background,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "\u2605",
                        color = Color.White,
                        fontSize = if (compact) 12.sp else 14.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Spacer(
            modifier = Modifier.height(
                if (compact) ProfileSelectionSpacing.CompactAvatarToName
                else ProfileSelectionSpacing.AvatarToName
            )
        )

        Text(
            text = profile.name,
            style = MaterialTheme.typography.labelLarge.copy(
                textDirection = profile.name.contentTextDirection()
            ),
            color = nameColor,
            fontSize = if (compact) 15.sp else 17.sp,
            fontWeight = nameWeight,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(ProfileSelectionSpacing.NameToMeta))

        Box(
            modifier = Modifier.height(ProfileSelectionSpacing.MetaSlotHeight),
            contentAlignment = Alignment.TopCenter
        ) {
            if (profile.isPrimary) {
                Text(
                    text = stringResource(R.string.profile_selection_primary_badge),
                    color = Color(0xFFFFB300),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
            }
        }
    }
}

private fun parseProfileColor(colorHex: String): Color {
    return runCatching { Color(android.graphics.Color.parseColor(colorHex)) }
        .getOrDefault(NuvioPrimitives.blue500)
}

@Composable
private fun AddProfileCard(
    focusRequester: FocusRequester,
    compact: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val focusProgress by animateFloatAsState(
        targetValue = if (isFocused) 1f else 0f,
        animationSpec = tween(durationMillis = 210, easing = ProfileCardFocusEasing),
        label = "addFocusProgress"
    )
    val itemScale = 1f + (0.04f * focusProgress)
    val outerAvatarSize = androidx.compose.ui.unit.lerp(
        if (compact) ProfileSelectionSpacing.CompactOuterAvatarSize else 114.dp,
        if (compact) ProfileSelectionSpacing.CompactFocusedOuterAvatarSize else 122.dp,
        focusProgress
    )
    val ringWidth = androidx.compose.ui.unit.lerp(NuvioTheme.spacing.hairline, 3.dp, focusProgress)
    val nameColor = lerp(
        NuvioTheme.colors.TextTertiary,
        NuvioTheme.colors.TextPrimary,
        focusProgress
    )
    val plusColor = lerp(
        NuvioTheme.colors.TextTertiary,
        Color.White,
        focusProgress
    )
    val addBackgroundColor = lerp(
        Color.White.copy(alpha = 0.06f),
        Color.White.copy(alpha = 0.12f),
        focusProgress
    )

    Column(
        modifier = Modifier
            .width(
                if (compact) ProfileSelectionSpacing.CompactCardWidth
                else ProfileSelectionSpacing.CardWidth
            )
            .graphicsLayer {
                scaleX = itemScale
                scaleY = itemScale
            }
            .focusRequester(focusRequester)
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .semantics { role = Role.Button }
            .padding(
                horizontal = ProfileSelectionSpacing.CardPaddingHorizontal,
                vertical = ProfileSelectionSpacing.CardPaddingVertical
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(
                if (compact) ProfileSelectionSpacing.CompactAvatarContainer
                else ProfileSelectionSpacing.AvatarContainer
            ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(outerAvatarSize)
                    .clip(CircleShape)
                    .border(
                        width = NuvioTheme.spacing.hairline,
                        color = NuvioTheme.colors.Border.copy(alpha = 0.5f),
                        shape = CircleShape
                    )
                    .border(
                        border = NuvioTheme.focusRing.border(ringWidth, focusProgress),
                        shape = CircleShape
                    )
                    .background(addBackgroundColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier.size(if (compact) 30.dp else 34.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(if (compact) 22.dp else 26.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(plusColor)
                    )
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(if (compact) 22.dp else 26.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(plusColor)
                    )
                }
            }
        }

        Spacer(
            modifier = Modifier.height(
                if (compact) ProfileSelectionSpacing.CompactAvatarToName
                else ProfileSelectionSpacing.AvatarToName
            )
        )

        Text(
            text = stringResource(R.string.profile_add_new),
            color = nameColor,
            fontSize = if (compact) 15.sp else 17.sp,
            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(ProfileSelectionSpacing.NameToMeta))
        Box(modifier = Modifier.height(ProfileSelectionSpacing.MetaSlotHeight))
    }
}

@Composable
private fun CreateProfileOverlay(
    profiles: List<UserProfile>,
    avatarCatalog: List<AvatarCatalogItem>,
    isCreating: Boolean,
    onDismiss: () -> Unit,
    onCreateProfile: (
        name: String,
        colorHex: String,
        avatarId: String?,
        copyFromProfileId: Int?,
        copyProviderCredentials: Boolean,
        forAdults: Boolean,
        arabic: Boolean,
        addPin: Boolean,
        skipKinds: Map<com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.Kind, com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.Mode>
    ) -> Unit
) {
    BackHandler(onBack = onDismiss)

    var profileName by remember { mutableStateOf("") }
    var selectedColorHex by remember { mutableStateOf("#1E88E5") }
    var selectedAvatarId by remember { mutableStateOf<String?>(null) }
    var focusedAvatarName by remember { mutableStateOf<String?>(null) }
    var selectedCopySourceId by remember { mutableStateOf<Int?>(null) }
    var copyProviderCredentials by remember { mutableStateOf(false) }
    var showSettingsSourceDialog by remember { mutableStateOf(false) }
    // NuvioTv-Clean: who the profile is for (children and family by default)
    var forAdults by remember { mutableStateOf(false) }
    // ...and its language (the app's current one unless changed)
    var profileArabic by remember { mutableStateOf(com.nuvio.tv.core.cleanstream.CleanStreamSettings.current.arabic) }
    // ...and whether to protect it with a PIN (asked right after Create)
    var addPin by remember { mutableStateOf(false) }
    // ...and what Nuvio Clean skips on it (the owner's request)
    // (follows Family / Adults until changed: children skip, adults are asked)
    var chosenSkipKinds by remember { mutableStateOf<Map<com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.Kind, com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.Mode>?>(null) }
    val skipKinds = chosenSkipKinds ?: com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.defaults(forAdults)
    var showSkipChoices by remember { mutableStateOf(false) }
    val selectedAvatar = remember(avatarCatalog, selectedAvatarId) {
        avatarCatalog.find { it.id == selectedAvatarId }
    }
    val nameFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        repeat(2) { withFrameNanos { } }
        runCatching { nameFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f))
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == AndroidKeyEvent.ACTION_UP &&
                    native.keyCode == AndroidKeyEvent.KEYCODE_BACK
                ) {
                    onDismiss()
                    true
                } else {
                    false
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { onDismiss() }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = ProfileSelectionSpacing.EditorPanelMaxWidth)
                .clip(RoundedCornerShape(20.dp))
                .background(NuvioTheme.colors.BackgroundElevated)
                .border(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border, RoundedCornerShape(20.dp))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(NuvioTheme.spacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // NuvioTv-Clean: the title alone up here; Create and Cancel sit under the name and
            // settings, so the remote goes straight down: name, settings, Create
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = NuvioTheme.spacing.xl),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.profile_create_title),
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.xl))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 360.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .width(ProfileSelectionSpacing.EditorPreviewWidth)
                        // NuvioTv-Clean: scrolls (it follows the remote's focus) so nothing is cut off
                        .heightIn(max = 400.dp)
                        .verticalScroll(androidx.compose.foundation.rememberScrollState())
                        .padding(
                            start = NuvioTheme.spacing.xl,
                            top = NuvioTheme.spacing.md,
                            end = NuvioTheme.spacing.xl,
                            bottom = NuvioTheme.spacing.md
                        ),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ProfileAvatarCircle(
                        name = profileName.ifEmpty { "?" },
                        colorHex = selectedColorHex,
                        size = ProfileSelectionSpacing.EditorPreviewAvatarSize,
                        avatarImageUrl = selectedAvatar?.imageUrl
                    )

                    Text(
                        text = profileName.ifBlank { stringResource(R.string.profile_name_placeholder) },
                        style = MaterialTheme.typography.labelLarge.copy(
                            textDirection = profileName.contentTextDirection()
                        ),
                        color = if (profileName.isBlank()) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    ProfileNameField(
                        value = profileName,
                        onValueChange = { if (it.length <= 20) profileName = it },
                        focusRequester = nameFocusRequester
                    )

                    val selectedCopySource = profiles.firstOrNull { it.id == selectedCopySourceId }
                    OverlayButton(
                        text = if (selectedCopySource == null) {
                            stringResource(R.string.profile_copy_settings_create_fresh)
                        } else {
                            stringResource(
                                R.string.profile_copy_settings_create_source,
                                selectedCopySource.name
                            )
                        },
                        isPrimary = false,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isCreating,
                        onClick = { showSettingsSourceDialog = true }
                    )

                    // Who is it for? Children and family: scenes are skipped by themselves.
                    // Adults: a card asks about each scene.
                    Text(
                        text = com.nuvio.tv.core.cleanstream.CleanText.t("Who is this profile for?", "لمن هذا الملف؟"),
                        color = NuvioTheme.colors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    // One under the other, short words, so nothing is cut off
                    OverlayButton(
                        text = (if (!forAdults) "✓ " else "") +
                            com.nuvio.tv.core.cleanstream.CleanText.t("Family", "العائلة"),
                        isPrimary = !forAdults,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isCreating,
                        onClick = { forAdults = false }
                    )
                    OverlayButton(
                        text = (if (forAdults) "✓ " else "") +
                            com.nuvio.tv.core.cleanstream.CleanText.t("Adults", "البالغون"),
                        isPrimary = forAdults,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isCreating,
                        onClick = { forAdults = true }
                    )
                    Text(
                        text = if (forAdults) com.nuvio.tv.core.cleanstream.CleanText.t(
                            "A card asks about each flagged scene: skip it or watch it.",
                            "تظهر بطاقة عند كل مشهد: تخطيه أو مشاهدته."
                        ) else com.nuvio.tv.core.cleanstream.CleanText.t(
                            "Flagged scenes are skipped by themselves, and adult films are left out of the Nuvio Clean rows.",
                            "تُتخطى المشاهد تلقائياً، وتُستبعد أفلام الكبار من قوائم نوفيو كلين."
                        ),
                        color = NuvioTheme.colors.TextTertiary,
                        fontSize = 12.sp,
                        maxLines = 4,
                    )

                    // NuvioTv-Clean: what this profile skips (kissing, sex, nudity, violence...)
                    Text(
                        text = com.nuvio.tv.core.cleanstream.CleanText.t("What to skip", "ما يُتخطى"),
                        color = NuvioTheme.colors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    OverlayButton(
                        text = com.nuvio.tv.ui.components.filterSummary(skipKinds) + "  ›",
                        isPrimary = false,
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                        enabled = !isCreating,
                        onClick = { showSkipChoices = true }
                    )
                    if (showSkipChoices) {
                        com.nuvio.tv.ui.components.CleanStreamFilterDialog(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t(
                                "What should Nuvio Clean skip on this profile?",
                                "ما الذي يتخطاه نوفيو كلين في هذا الملف؟",
                            ),
                            initial = skipKinds,
                            onSave = { chosenSkipKinds = it; showSkipChoices = false },
                            onDismiss = { showSkipChoices = false },
                        )
                    }

                    // The profile's language: menus, rows and film information
                    Text(
                        text = com.nuvio.tv.core.cleanstream.CleanText.t("Language", "اللغة"),
                        color = NuvioTheme.colors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
                    ) {
                        OverlayButton(
                            text = (if (!profileArabic) "✓ " else "") + "English",
                            isPrimary = !profileArabic,
                            modifier = Modifier.weight(1f),
                            enabled = !isCreating,
                            onClick = { profileArabic = false }
                        )
                        OverlayButton(
                            text = (if (profileArabic) "✓ " else "") + "العربية",
                            isPrimary = profileArabic,
                            modifier = Modifier.weight(1f),
                            enabled = !isCreating,
                            onClick = { profileArabic = true }
                        )
                    }

                    // NuvioTv-Clean: a PIN for the new profile (the owner's request)
                    Text(
                        text = com.nuvio.tv.core.cleanstream.CleanText.t("PIN (password)", "رمز الدخول"),
                        color = NuvioTheme.colors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    // One under the other, so "No PIN" / "Add a PIN" are never cut off
                    OverlayButton(
                        text = (if (!addPin) "✓ " else "") + com.nuvio.tv.core.cleanstream.CleanText.t("No PIN", "بدون رمز"),
                        isPrimary = !addPin,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isCreating,
                        onClick = { addPin = false }
                    )
                    OverlayButton(
                        text = (if (addPin) "✓ " else "") + com.nuvio.tv.core.cleanstream.CleanText.t("Add a PIN", "إضافة رمز"),
                        isPrimary = addPin,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isCreating,
                        onClick = { addPin = true }
                    )
                    if (addPin) {
                        Text(
                            text = com.nuvio.tv.core.cleanstream.CleanText.t(
                                "After Create, you choose the PIN with the dial",
                                "بعد الإنشاء تختار الرمز بقرص الأرقام",
                            ),
                            color = NuvioTheme.colors.TextTertiary,
                            fontSize = 12.sp,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                    ) {
                        OverlayButton(
                            text = if (isCreating) stringResource(R.string.profile_creating)
                                   else stringResource(R.string.profile_create_btn),
                            isPrimary = true,
                            modifier = Modifier.weight(1f),
                            enabled = profileName.isNotBlank() && !isCreating,
                            onClick = {
                                onCreateProfile(
                                    profileName,
                                    selectedColorHex,
                                    selectedAvatarId,
                                    selectedCopySourceId,
                                    copyProviderCredentials,
                                    forAdults,
                                    profileArabic,
                                    addPin,
                                    skipKinds
                                )
                            }
                        )
                        OverlayButton(
                            text = stringResource(R.string.profile_cancel),
                            isPrimary = false,
                            modifier = Modifier.weight(1f),
                            enabled = !isCreating,
                            onClick = onDismiss
                        )
                    }
                }

                Spacer(modifier = Modifier.width(ProfileSelectionSpacing.EditorDividerSpacing))
                EditorSectionDivider()
                Spacer(modifier = Modifier.width(ProfileSelectionSpacing.EditorDividerSpacing))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                ) {
                    Text(
                        text = stringResource(R.string.profile_choose_avatar),
                        modifier = Modifier.fillMaxWidth(),
                        color = NuvioTheme.colors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = stringResource(R.string.profile_custom_avatar_web_panel_note),
                        modifier = Modifier.fillMaxWidth(),
                        color = NuvioTheme.colors.TextTertiary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )

                    if (avatarCatalog.isNotEmpty()) {
                        AvatarPickerGrid(
                            avatars = avatarCatalog,
                            selectedAvatarId = selectedAvatarId,
                            onAvatarSelected = { avatar ->
                                if (selectedAvatarId == avatar.id) {
                                    selectedAvatarId = null
                                    selectedColorHex = "#1E88E5"
                                } else {
                                    selectedAvatarId = avatar.id
                                    avatar.bgColor?.let { selectedColorHex = it }
                                }
                            },
                            onAvatarFocused = { avatar ->
                                focusedAvatarName = avatar?.displayName
                            },
                            modifier = Modifier.heightIn(max = 320.dp)
                        )

                        Text(
                            text = focusedAvatarName ?: stringResource(R.string.profile_avatar_focus_hint),
                            modifier = Modifier.fillMaxWidth(),
                            color = if (focusedAvatarName != null) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextTertiary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(NuvioTheme.colors.BackgroundCard)
                                .border(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border, RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.profile_choose_avatar),
                                color = NuvioTheme.colors.TextTertiary,
                                fontSize = 15.sp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.xl))
        }
    }

    if (showSettingsSourceDialog) {
        ProfileSettingsSourceDialog(
            profiles = profiles,
            selectedSourceProfileId = selectedCopySourceId,
            copyProviderCredentials = copyProviderCredentials,
            onDismiss = { showSettingsSourceDialog = false },
            onConfirm = { sourceProfileId, shouldCopyProviderCredentials ->
                selectedCopySourceId = sourceProfileId
                copyProviderCredentials = shouldCopyProviderCredentials
                showSettingsSourceDialog = false
            }
        )
    }
}

private fun isProfileSelectKey(keyCode: Int): Boolean {
    return keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
}

private fun keyCodeToDigit(keyCode: Int): Char? {
    return when (keyCode) {
        AndroidKeyEvent.KEYCODE_0,
        AndroidKeyEvent.KEYCODE_NUMPAD_0 -> '0'
        AndroidKeyEvent.KEYCODE_1,
        AndroidKeyEvent.KEYCODE_NUMPAD_1 -> '1'
        AndroidKeyEvent.KEYCODE_2,
        AndroidKeyEvent.KEYCODE_NUMPAD_2 -> '2'
        AndroidKeyEvent.KEYCODE_3,
        AndroidKeyEvent.KEYCODE_NUMPAD_3 -> '3'
        AndroidKeyEvent.KEYCODE_4,
        AndroidKeyEvent.KEYCODE_NUMPAD_4 -> '4'
        AndroidKeyEvent.KEYCODE_5,
        AndroidKeyEvent.KEYCODE_NUMPAD_5 -> '5'
        AndroidKeyEvent.KEYCODE_6,
        AndroidKeyEvent.KEYCODE_NUMPAD_6 -> '6'
        AndroidKeyEvent.KEYCODE_7,
        AndroidKeyEvent.KEYCODE_NUMPAD_7 -> '7'
        AndroidKeyEvent.KEYCODE_8,
        AndroidKeyEvent.KEYCODE_NUMPAD_8 -> '8'
        AndroidKeyEvent.KEYCODE_9,
        AndroidKeyEvent.KEYCODE_NUMPAD_9 -> '9'
        else -> null
    }
}

@Composable
private fun rememberKeyboardVisibilityState(): KeyboardVisibilityState {
    val view = LocalView.current
    var state by remember(view) { mutableStateOf(KeyboardVisibilityState(isVisible = false, bottomPx = 0)) }

    DisposableEffect(view) {
        val rect = Rect()
        val listener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            view.getWindowVisibleDisplayFrame(rect)
            val rootHeight = view.rootView.height
            val obscuredHeight = (rootHeight - rect.height()).coerceAtLeast(0)
            val rootInsets = ViewCompat.getRootWindowInsets(view)
            val imeInsets = rootInsets?.getInsets(WindowInsetsCompat.Type.ime())
            val imeVisible = rootInsets?.isVisible(WindowInsetsCompat.Type.ime()) == true
            val threshold = (rootHeight * 0.12f).toInt()
            val keyboardVisible = imeVisible || obscuredHeight > threshold
            val bottomPx = when {
                imeVisible && imeInsets != null -> imeInsets.bottom
                keyboardVisible -> obscuredHeight
                else -> 0
            }
            state = KeyboardVisibilityState(
                isVisible = keyboardVisible,
                bottomPx = bottomPx
            )
        }

        view.viewTreeObserver.addOnGlobalLayoutListener(listener)
        listener.onGlobalLayout()
        onDispose {
            view.viewTreeObserver.removeOnGlobalLayoutListener(listener)
        }
    }

    return state
}

@Composable
private fun EditProfileOverlay(
    profile: UserProfile,
    avatarCatalog: List<AvatarCatalogItem>,
    profileBackgroundCatalog: List<ProfileBackgroundCatalogItem>,
    hasProfileBackgroundAccess: Boolean,
    isSaving: Boolean,
    avatarUrlResolver: (String?) -> String?,
    onDismiss: () -> Unit,
    onSaveProfile: (UserProfile) -> Unit
) {
    BackHandler(onBack = onDismiss)

    var profileName by remember { mutableStateOf(profile.name) }
    var selectedColorHex by remember { mutableStateOf(profile.avatarColorHex) }
    var selectedAvatarId by remember(profile.id, profile.avatarId) {
        mutableStateOf(profile.avatarId)
    }
    var selectedBackgroundId by remember(profile.id, profile.profileBackgroundId) {
        mutableStateOf(profile.profileBackgroundId)
    }
    var selectedBackgroundUrl by remember(profile.id, profile.profileBackgroundUrl) {
        mutableStateOf(profile.profileBackgroundUrl?.takeIf { it.isNotBlank() })
    }
    var selectedEditorTab by remember(profile.id) { mutableStateOf(ProfileEditorTab.Avatar) }
    var focusedAvatarName by remember { mutableStateOf<String?>(null) }
    val selectedAvatar = remember(avatarCatalog, selectedAvatarId) {
        avatarCatalog.find { it.id == selectedAvatarId }
    }
    val hasChangedAvatarSelection = selectedAvatarId != profile.avatarId
    val previewAvatarImageUrl = when {
        selectedAvatar != null -> selectedAvatar.imageUrl
        !hasChangedAvatarSelection -> profile.avatarUrl?.takeIf { it.isNotBlank() }
            ?: avatarUrlResolver(profile.avatarId)
        else -> null
    }
    val nameFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        repeat(2) { withFrameNanos { } }
        runCatching { nameFocusRequester.requestFocus() }
    }

    LaunchedEffect(hasProfileBackgroundAccess) {
        if (!hasProfileBackgroundAccess) selectedEditorTab = ProfileEditorTab.Avatar
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f))
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == AndroidKeyEvent.ACTION_UP &&
                    native.keyCode == AndroidKeyEvent.KEYCODE_BACK
                ) {
                    onDismiss()
                    true
                } else {
                    false
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { onDismiss() }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = ProfileSelectionSpacing.EditorPanelMaxWidth)
                .clip(RoundedCornerShape(20.dp))
                .background(NuvioTheme.colors.BackgroundElevated)
                .border(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border, RoundedCornerShape(20.dp))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(NuvioTheme.spacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header row: title left, save button right
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = NuvioTheme.spacing.xl),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)) {
                    Text(
                        text = stringResource(R.string.profile_edit_header),
                        color = NuvioTheme.colors.TextSecondary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.labelLarge.copy(
                            textDirection = profile.name.contentTextDirection()
                        ),
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black
                    )
                }
                OverlayButton(
                    text = if (isSaving) stringResource(R.string.profile_saving)
                           else stringResource(R.string.profile_save),
                    isPrimary = true,
                    enabled = profileName.isNotBlank() && !isSaving,
                    onClick = {
                        onSaveProfile(
                            profile.copy(
                                name = profileName,
                                avatarColorHex = selectedColorHex,
                                avatarId = selectedAvatarId,
                                avatarUrl = if (hasChangedAvatarSelection) null else profile.avatarUrl,
                                profileBackgroundId = selectedBackgroundId,
                                profileBackgroundUrl = selectedBackgroundUrl
                            )
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.xl))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 360.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .width(ProfileSelectionSpacing.EditorPreviewWidth)
                        .padding(start = NuvioTheme.spacing.xl, top = NuvioTheme.spacing.xl + ProfileSelectionSpacing.EditorPreviewTopOffset, end = NuvioTheme.spacing.xl, bottom = NuvioTheme.spacing.xl),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ProfileAvatarCircle(
                        name = profileName.ifEmpty { "?" },
                        colorHex = selectedColorHex,
                        size = ProfileSelectionSpacing.EditorPreviewAvatarSize,
                        avatarImageUrl = previewAvatarImageUrl
                    )

                    Text(
                        text = profileName.ifBlank { stringResource(R.string.profile_name_placeholder) },
                        style = MaterialTheme.typography.labelLarge.copy(
                            textDirection = profileName.contentTextDirection()
                        ),
                        color = if (profileName.isBlank()) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    ProfileNameField(
                        value = profileName,
                        onValueChange = { if (it.length <= 20) profileName = it },
                        focusRequester = nameFocusRequester
                    )

                    OverlayButton(
                        text = stringResource(R.string.profile_cancel),
                        isPrimary = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onDismiss
                    )
                }

                Spacer(modifier = Modifier.width(ProfileSelectionSpacing.EditorDividerSpacing))
                EditorSectionDivider()
                Spacer(modifier = Modifier.width(ProfileSelectionSpacing.EditorDividerSpacing))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                ) {
                    ProfileEditorTabs(
                        selectedTab = selectedEditorTab,
                        showBackgroundTab = hasProfileBackgroundAccess,
                        onTabSelected = { selectedEditorTab = it },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )

                    when (selectedEditorTab) {
                        ProfileEditorTab.Avatar -> {
                            Text(
                                text = stringResource(R.string.profile_choose_avatar),
                                modifier = Modifier.fillMaxWidth(),
                                color = NuvioTheme.colors.TextTertiary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )

                            Text(
                                text = stringResource(R.string.profile_custom_avatar_web_panel_note),
                                modifier = Modifier.fillMaxWidth(),
                                color = NuvioTheme.colors.TextTertiary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )

                            if (avatarCatalog.isNotEmpty()) {
                                AvatarPickerGrid(
                                    avatars = avatarCatalog,
                                    selectedAvatarId = selectedAvatarId,
                                    onAvatarSelected = { avatar ->
                                        if (selectedAvatarId == avatar.id) {
                                            selectedAvatarId = null
                                            selectedColorHex = profile.avatarColorHex
                                        } else {
                                            selectedAvatarId = avatar.id
                                            avatar.bgColor?.let { selectedColorHex = it }
                                        }
                                    },
                                    onAvatarFocused = { avatar ->
                                        focusedAvatarName = avatar?.displayName
                                    },
                                    modifier = Modifier.heightIn(max = 280.dp)
                                )

                                Text(
                                    text = focusedAvatarName ?: stringResource(R.string.profile_avatar_focus_hint),
                                    modifier = Modifier.fillMaxWidth(),
                                    color = if (focusedAvatarName != null) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextTertiary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(160.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(NuvioTheme.colors.BackgroundCard)
                                        .border(
                                            NuvioTheme.spacing.hairline,
                                            NuvioTheme.colors.Border,
                                            RoundedCornerShape(18.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = stringResource(R.string.profile_choose_avatar),
                                        color = NuvioTheme.colors.TextTertiary,
                                        fontSize = 15.sp
                                    )
                                }
                            }
                        }

                        ProfileEditorTab.Background -> {
                            Text(
                                text = stringResource(R.string.profile_choose_background),
                                modifier = Modifier.fillMaxWidth(),
                                color = NuvioTheme.colors.TextSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )

                            Text(
                                text = stringResource(R.string.profile_background_member_note),
                                modifier = Modifier.fillMaxWidth(),
                                color = NuvioTheme.colors.TextTertiary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )

                            ProfileBackgroundPicker(
                                backgrounds = profileBackgroundCatalog,
                                selectedBackgroundId = selectedBackgroundId,
                                customBackgroundUrl = profile.profileBackgroundUrl,
                                selectedBackgroundUrl = selectedBackgroundUrl,
                                standardBackgroundColor = parseProfileColor(selectedColorHex),
                                onStandardBackgroundSelected = {
                                    selectedBackgroundId = null
                                    selectedBackgroundUrl = null
                                },
                                onBackgroundSelected = { background ->
                                    selectedBackgroundId = if (
                                        selectedBackgroundUrl == null &&
                                        selectedBackgroundId == background.id
                                    ) {
                                        null
                                    } else {
                                        background.id
                                    }
                                    selectedBackgroundUrl = null
                                },
                                onCustomBackgroundSelected = {
                                    val customUrl = profile.profileBackgroundUrl
                                        ?.takeIf { it.isNotBlank() }
                                    if (
                                        selectedBackgroundId == null &&
                                        selectedBackgroundUrl == customUrl
                                    ) {
                                        selectedBackgroundUrl = null
                                    } else {
                                        selectedBackgroundId = null
                                        selectedBackgroundUrl = customUrl
                                    }
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.xl))
        }
    }
}

@Composable
internal fun ProfilePinOverlay(
    state: ProfilePinOverlayState,
    isWorking: Boolean,
    errorMessage: String?,
    onClearError: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    val density = LocalDensity.current
    val keyboardState = rememberKeyboardVisibilityState()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember(state) { FocusRequester() }
    val isSingleEntryMode = state !is ProfilePinOverlayState.Set
    var pin by remember(state) { mutableStateOf("") }
    // NuvioTv-Clean: the PIN just sent; its boxes stay filled while it is checked (they had
    // emptied and the dial come back for a moment before the welcome or the error)
    var sentLength by remember(state) { mutableStateOf(0) }
    // NuvioTv-Clean: Google TV style entry (the owner's design). A round wheel under the
    // boxes shows one row of numbers: 1 2 3, 4 5 6 or 7 8 9, with 0 under the last row.
    // Up/Down change the row; Left enters the row's left number, OK the middle one,
    // Right the right one, and Down on the 7 8 9 row enters 0. Nothing shows which one
    // was entered: the box only gets a dot, and no on-screen keyboard opens on a TV.
    // Number keys still work.
    var pickRow by remember(state) { mutableStateOf(0) }
    // The hidden text field is focused only after a tap (touch screens), so a TV never
    // opens its keyboard; on a TV the overlay itself takes the remote's keys
    val touchFieldRequester = remember(state) { FocusRequester() }
    var draftPin by remember(state) { mutableStateOf<String?>(null) }
    var entryStage by remember(state) { mutableStateOf(ProfilePinEntryStage.Create) }
    var internalErrorMessage by remember(state) { mutableStateOf<String?>(null) }
    var isInputFocused by remember(state) { mutableStateOf(false) }
    val shakeOffset = remember(state) { androidx.compose.animation.core.Animatable(0f) }
    // NuvioTv-Clean: read only while drawing (cursorAlpha() inside graphicsLayer), so the blinking
    // cursor no longer rebuilds the whole PIN screen 60 times a second; that made the dial and the
    // boxes flicker on TV boxes when a press added work on top (December 2026)
    val cursorAlphaState = rememberInfiniteTransition(label = "pinCursor").animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(520),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pinCursorAlpha"
    )
    // What the boxes show: the PIN being typed, or the one just sent while nothing new is typed
    val shownPin = if (pin.isEmpty() && sentLength > 0) "0".repeat(sentLength) else pin
    val resolvedErrorMessage = if (isSingleEntryMode) errorMessage else internalErrorMessage ?: errorMessage
    val isErrorState = !resolvedErrorMessage.isNullOrEmpty()
    val mismatchMessage = stringResource(R.string.profile_pin_overlay_mismatch)
    val shouldUseCompactLayout = keyboardState.isVisible
    val headerFontSize by animateFloatAsState(
        targetValue = if (shouldUseCompactLayout) 28f else 42f,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinHeaderFontSize"
    )
    val headerLineHeight by animateFloatAsState(
        targetValue = if (shouldUseCompactLayout) 34f else 48f,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinHeaderLineHeight"
    )
    val supportFontSize by animateFloatAsState(
        targetValue = if (shouldUseCompactLayout) 16f else 18f,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinSupportFontSize"
    )
    val topPadding by animateDpAsState(
        targetValue = if (shouldUseCompactLayout) 40.dp else NuvioTheme.spacing.none,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinOverlayTopPadding"
    )
    val headingGap by animateDpAsState(
        targetValue = if (shouldUseCompactLayout) 10.dp else ProfileSelectionSpacing.PinKickerToHeading,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinHeadingGap"
    )
    val boxesGap by animateDpAsState(
        targetValue = if (shouldUseCompactLayout) NuvioTheme.spacing.xl else ProfileSelectionSpacing.PinHeadingToBoxes,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinBoxesGap"
    )
    val supportGap by animateDpAsState(
        targetValue = if (shouldUseCompactLayout) 18.dp else ProfileSelectionSpacing.PinBoxesToSupport,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinSupportGap"
    )
    val backHintGap by animateDpAsState(
        targetValue = if (shouldUseCompactLayout) 10.dp else 14.dp,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinBackHintGap"
    )
    val contentBottomPadding = if (keyboardState.isVisible) {
        with(density) { keyboardState.bottomPx.toDp() } + 28.dp
    } else {
        28.dp
    }

    // The hidden PIN field is the overlay's only focusable, so focus always returns to it. It does
    // not open the keyboard on focus (that reopened it right after Back closed it, so Back could
    // never leave the overlay); the keyboard opens with the overlay and on OK instead. Back while
    // the keyboard is open only closes it, as the keyboard handles that key itself.
    // Back deletes the last number; with nothing entered it closes the lock
    BackHandler(onBack = { if (pin.isNotEmpty() && !isWorking) pin = pin.dropLast(1) else onDismiss() })

    suspend fun playErrorAnimation() {
        shakeOffset.snapTo(0f)
        listOf(-22f, 18f, -14f, 10f, -6f, 0f).forEach { offset ->
            shakeOffset.animateTo(offset, animationSpec = tween(42))
        }
    }

    LaunchedEffect(state) {
        repeat(2) { withFrameNanos { } }
        runCatching { focusRequester.requestFocus() }
    }

    // The wheel stays on its row after a number is entered: only ▲/▼ move it (the owner's choice)

    fun enterDigit(digit: Char) {
        if (isWorking || pin.length >= ProfilePinLength) return
        sentLength = 0
        pin += digit
        if (!errorMessage.isNullOrEmpty()) onClearError()
        if (!isSingleEntryMode) internalErrorMessage = null
    }

    LaunchedEffect(errorMessage) {
        if (!errorMessage.isNullOrEmpty()) {
            pin = ""
            sentLength = 0
            playErrorAnimation()
        }
    }

    LaunchedEffect(pin, entryStage, isWorking) {
        if (pin.length != ProfilePinLength || isWorking) return@LaunchedEffect
        // Clear pin before dispatching so the effect can't re-trigger with the
        // same input after isWorking flips back to false at the end of the RPC.
        if (isSingleEntryMode) {
            val submitted = pin
            sentLength = submitted.length
            pin = ""
            onSubmit(submitted)
        } else {
            if (entryStage == ProfilePinEntryStage.Create) {
                draftPin = pin
                pin = ""
                internalErrorMessage = null
                entryStage = ProfilePinEntryStage.Confirm
            } else if (draftPin == pin) {
                val submitted = pin
                sentLength = submitted.length
                pin = ""
                onSubmit(submitted)
            } else {
                pin = ""
                draftPin = null
                entryStage = ProfilePinEntryStage.Create
                internalErrorMessage = mismatchMessage
                playErrorAnimation()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures {
                    runCatching { touchFieldRequester.requestFocus() }
                    keyboardController?.show()
                }
            }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action != AndroidKeyEvent.ACTION_DOWN) {
                    return@onPreviewKeyEvent false
                }
                when (native.keyCode) {
                    AndroidKeyEvent.KEYCODE_BACK,
                    AndroidKeyEvent.KEYCODE_ESCAPE -> {
                        // Back deletes the last number; with nothing entered it closes the lock
                        if (pin.isNotEmpty() && !isWorking) pin = pin.dropLast(1) else onDismiss()
                        true
                    }

                    // The wheel: Up/Down change the row (1 2 3, 4 5 6, 7 8 9). It stops at
                    // the ends (the owner's choice): Up on 1 2 3 does nothing
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                        if (!isWorking && pickRow > 0) pickRow -= 1
                        true
                    }

                    // Down on the 7 8 9 row enters the 0 shown under it
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (pickRow == PinWheelRows.lastIndex) enterDigit('0')
                        else if (!isWorking) pickRow += 1
                        true
                    }

                    // Left, OK and Right enter the row's left, middle and right number
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                        enterDigit(PinWheelRows[pickRow].first())
                        true
                    }

                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                        enterDigit(PinWheelRows[pickRow].last())
                        true
                    }

                    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                    AndroidKeyEvent.KEYCODE_ENTER,
                    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        runCatching { focusRequester.requestFocus() }
                        val row = PinWheelRows[pickRow]
                        enterDigit(row[row.length / 2])
                        true
                    }

                    AndroidKeyEvent.KEYCODE_DEL,
                    AndroidKeyEvent.KEYCODE_CLEAR -> {
                        if (!isWorking && pin.isNotEmpty()) {
                            pin = pin.dropLast(1)
                            if (!errorMessage.isNullOrEmpty()) onClearError()
                            if (!isSingleEntryMode) internalErrorMessage = null
                        }
                        true
                    }

                    else -> {
                        val digit = keyCodeToDigit(native.keyCode)
                        if (digit != null && !isWorking && pin.length < ProfilePinLength) {
                            pin += digit
                            if (!errorMessage.isNullOrEmpty()) onClearError()
                            if (!isSingleEntryMode) internalErrorMessage = null
                            true
                        } else {
                            false
                        }
                    }
                }
            }
            // After the key handling, so the overlay's own keys reach it while it has focus
            .focusRequester(focusRequester)
            .onFocusChanged { isInputFocused = it.hasFocus }
            .focusable(),
        contentAlignment = Alignment.Center
    ) {
        val headingText = when {
            state is ProfilePinOverlayState.Unlock -> stringResource(R.string.profile_pin_overlay_unlock_heading, state.profile.name)
            state is ProfilePinOverlayState.VerifyCurrentForChange -> stringResource(R.string.profile_pin_overlay_change_verify_heading, state.profile.name)
            state is ProfilePinOverlayState.VerifyCurrentForRemove -> stringResource(R.string.profile_pin_overlay_remove_verify_heading, state.profile.name)
            state is ProfilePinOverlayState.VerifyCurrentForDelete -> stringResource(R.string.profile_pin_overlay_delete_verify_heading, state.profile.name)
            entryStage == ProfilePinEntryStage.Confirm -> stringResource(R.string.profile_pin_overlay_confirm_heading)
            else -> stringResource(R.string.profile_pin_overlay_set_heading, state.profile.name)
        }
        val supportText = when {
            !resolvedErrorMessage.isNullOrEmpty() -> resolvedErrorMessage
            isWorking && isSingleEntryMode -> stringResource(R.string.profile_pin_verifying)
            isWorking -> stringResource(R.string.action_saving)
            state is ProfilePinOverlayState.Unlock -> stringResource(R.string.profile_pin_overlay_unlock_support)
            state is ProfilePinOverlayState.VerifyCurrentForChange -> stringResource(R.string.profile_pin_overlay_change_verify_support)
            state is ProfilePinOverlayState.VerifyCurrentForRemove -> stringResource(R.string.profile_pin_overlay_remove_verify_support)
            state is ProfilePinOverlayState.VerifyCurrentForDelete -> stringResource(R.string.profile_pin_overlay_delete_verify_support)
            entryStage == ProfilePinEntryStage.Confirm -> stringResource(R.string.profile_pin_overlay_confirm_support)
            else -> stringResource(R.string.profile_pin_overlay_set_support)
        }
        val supportTextColor = if (isErrorState) {
            Color(0xFFFF8E8E)
        } else {
            NuvioTheme.colors.TextSecondary
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = ProfileSelectionSpacing.ScreenPaddingHorizontal),
            verticalArrangement = if (shouldUseCompactLayout) Arrangement.Top else Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            Spacer(modifier = Modifier.height(headingGap))

            Text(
                text = headingText,
                color = NuvioTheme.colors.TextPrimary,
                fontSize = headerFontSize.sp,
                lineHeight = headerLineHeight.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(boxesGap))

            ProfilePinBoxes(
                value = shownPin,
                isWorking = isWorking,
                isErrorState = isErrorState,
                isInputFocused = isInputFocused,
                cursorAlpha = { cursorAlphaState.value },
                // NuvioTv-Clean: smaller boxes, so the dial and the help text fit under them
                compactMode = true,
                modifier = Modifier.graphicsLayer {
                    translationX = shakeOffset.value
                }
            )

            // NuvioTv-Clean: the number wheel. Once all four are entered it is only made invisible,
            // so it keeps its space and nothing on the screen jumps
            Spacer(modifier = Modifier.height(supportGap))
            // Always left to right, also in Arabic: ◄ enters the left number (1, 4, 7), so 1
            // must be drawn on the left (Arabic had mirrored the dial to "3 2 1")
            Box(modifier = Modifier.graphicsLayer { alpha = if (shownPin.length < ProfilePinLength) 1f else 0f }) {
              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                ProfilePinWheel(
                    row = PinWheelRows[pickRow], rowIndex = pickRow, rowCount = PinWheelRows.size,
                    zeroBelow = pickRow == PinWheelRows.lastIndex, compactMode = shouldUseCompactLayout,
                    onDigit = { enterDigit(it) },
                    // Taps on the hidden dial (all four entered) do nothing; enterDigit checks too
                    onRowUp = { if (!isWorking && shownPin.length < ProfilePinLength && pickRow > 0) pickRow -= 1 },
                    onRowDown = { if (!isWorking && shownPin.length < ProfilePinLength && pickRow < PinWheelRows.lastIndex) pickRow += 1 },
                )
              }
            }

            Spacer(modifier = Modifier.height(supportGap))

            Text(
                text = supportText,
                modifier = Modifier
                    .widthIn(max = ProfileSelectionSpacing.PinSupportMaxWidth)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = supportTextColor,
                fontSize = supportFontSize.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                lineHeight = 24.sp
            )

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = com.nuvio.tv.core.cleanstream.CleanText.t(
                    "▲▼ row  ·  ◄ OK ► number  ·  ▼ on 7 8 9 = 0  ·  Back = delete",
                    "▲▼ الصف  ·  \u2066◄ OK ►\u2069 الرقم  ·  ▼ عند \u20667 8 9\u2069 = 0  ·  رجوع = حذف", // \u2066..\u2069: keep these left to right
                ),
                modifier = Modifier.widthIn(max = ProfileSelectionSpacing.PinSupportMaxWidth),
                // Light and a little larger, so it reads on any profile colour
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp
            )

            if (state is ProfilePinOverlayState.Unlock ||
                state is ProfilePinOverlayState.VerifyCurrentForChange ||
                state is ProfilePinOverlayState.VerifyCurrentForRemove ||
                state is ProfilePinOverlayState.VerifyCurrentForDelete
            ) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.profile_pin_overlay_forgot_hint),
                    modifier = Modifier.widthIn(max = ProfileSelectionSpacing.PinSupportMaxWidth),
                    color = NuvioTheme.colors.TextTertiary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )
            }

            Spacer(modifier = Modifier.height(backHintGap))

            Text(
                text = stringResource(R.string.profile_pin_overlay_back_hint),
                color = NuvioTheme.colors.TextTertiary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )

            Spacer(modifier = Modifier.height(contentBottomPadding))
        }

        val pinFieldLabel = stringResource(R.string.profile_pin_enter)

        BasicTextField(
            value = pin,
            onValueChange = { value ->
                if (!isWorking) {
                    pin = value.filter(Char::isDigit).take(ProfilePinLength)
                    if (!errorMessage.isNullOrEmpty()) onClearError()
                    if (!isSingleEntryMode) internalErrorMessage = null
                }
            },
            modifier = Modifier
                .size(NuvioTheme.spacing.hairline)
                .graphicsLayer { alpha = 0f }
                .semantics { contentDescription = pinFieldLabel }
                .focusRequester(touchFieldRequester),
            singleLine = true,
            textStyle = TextStyle(color = Color.Transparent),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done,
                showKeyboardOnFocus = false
            ),
            cursorBrush = SolidColor(Color.Transparent)
        )
    }
}

@Composable
private fun ProfilePinBoxes(
    value: String,
    isWorking: Boolean,
    isErrorState: Boolean,
    isInputFocused: Boolean,
    cursorAlpha: () -> Float,
    compactMode: Boolean,
    modifier: Modifier = Modifier
) {
    val boxSize by animateDpAsState(
        targetValue = if (compactMode) 90.dp else ProfileSelectionSpacing.PinBoxSize,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinBoxSize"
    )
    val boxGap by animateDpAsState(
        targetValue = if (compactMode) 10.dp else ProfileSelectionSpacing.PinBoxGap,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinBoxGap"
    )
    val activeCursorHeight by animateDpAsState(
        targetValue = if (compactMode) 28.dp else 40.dp,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinCursorHeight"
    )
    val dotSize by animateDpAsState(
        targetValue = if (compactMode) NuvioTheme.spacing.md else NuvioTheme.spacing.lg,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinDotSize"
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(boxGap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(ProfilePinLength) { index ->
            val isFilled = index < value.length
            val isActive = index == value.length.coerceAtMost(ProfilePinLength - 1) &&
                value.length < ProfilePinLength &&
                isInputFocused &&
                !isWorking
            // NuvioTv-Clean: plain white lines that change at once (the owner's "only lines and
            // dots"): the active box had the theme's coloured ring and every press cross-faded it
            // to a thick white border on the box just filled, which read as a flicker
            val borderColor = when {
                isErrorState -> Color(0xFFE35D5D)
                isActive -> Color.White
                isFilled -> Color.White.copy(alpha = 0.92f)
                else -> Color.White.copy(alpha = 0.72f)
            }
            val backgroundColor = when {
                isErrorState -> Color(0xFF311818).copy(alpha = 0.76f)
                isFilled -> Color.White.copy(alpha = 0.07f)
                isActive -> Color.White.copy(alpha = 0.04f)
                else -> Color.Transparent
            }
            val borderWidth = if (isActive || isErrorState) NuvioTheme.spacing.xxs else NuvioTheme.spacing.hairline

            Box(
                modifier = Modifier
                    .size(boxSize)
                    .clip(RoundedCornerShape(NuvioTheme.radii.xxs))
                    .background(backgroundColor)
                    .border(
                        border = BorderStroke(borderWidth, borderColor),
                        shape = RoundedCornerShape(NuvioTheme.radii.xxs)
                    ),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isFilled -> {
                        Box(
                            modifier = Modifier
                                .size(dotSize)
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                    }

                    isActive -> {
                        Box(
                            modifier = Modifier
                                .width(NuvioTheme.spacing.xxs)
                                .height(activeCursorHeight)
                                .graphicsLayer { alpha = cursorAlpha() }
                                .background(Color.White)
                        )
                    }
                }
            }
        }
    }
    }
}

/** NuvioTv-Clean: the rows of the PIN wheel, top to bottom. */
private val PinWheelRows = listOf("123", "456", "789")

/**
 * NuvioTv-Clean: the profile PIN wheel, "remote dial" design (the owner's pick, design A).
 * Shaped like the remote's round button: each number sits where it is pressed, the
 * row's left number on the left (◄), the middle one in the centre button (OK), the
 * right one on the right (►), and under the 7 8 9 row the 0 at the bottom (▼). All
 * numbers look alike, so nothing marks which one is entered. Three small dots beside
 * the dial show which row is showing.
 */
@Composable
private fun ProfilePinWheel(
    row: String,
    rowIndex: Int,
    rowCount: Int,
    zeroBelow: Boolean,
    compactMode: Boolean,
    // NuvioTv-Clean: on touch screens (phones) the numbers and arrows can be tapped too
    onDigit: (Char) -> Unit = {},
    onRowUp: () -> Unit = {},
    onRowDown: () -> Unit = {},
) {
    // Smaller than before, so the boxes, the dial and the help text all fit on the screen
    val size = if (compactMode) 140.dp else 180.dp
    val digitSize = if (compactMode) 22.sp else 30.sp
    val arrowSize = if (compactMode) 11.sp else 15.sp
    val ink = Color(0xFFEEF2F8)
    val inkSoft = Color.White.copy(alpha = 0.70f)
    val teal = Color(0xFF3FD0C9)
    val edge = size * 0.10f
    // Where light catches the glass (upper left)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val glintCenter = with(density) { androidx.compose.ui.geometry.Offset((size * 0.30f).toPx(), (size * 0.18f).toPx()) }
    val glintRadius = with(density) { (size * 0.55f).toPx() }

    @Composable
    fun Digit(text: String, modifier: Modifier = Modifier) {
        Text(
            text = text, color = ink, fontSize = digitSize, fontWeight = FontWeight.SemiBold,
            // A soft shadow keeps the numbers readable over bright posters behind the glass
            style = androidx.compose.ui.text.TextStyle(
                shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.55f), blurRadius = 8f)
            ),
            modifier = modifier
                .clip(CircleShape)
                .pointerInput(text) { detectTapGestures { onDigit(text.first()) } } // taps only: never takes the remote's focus
                .padding(6.dp)
        )
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        // Keeps the dial centred: as wide as the row dots on the other side
        Spacer(modifier = Modifier.width(18.dp))
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                // Clear glass, no grey (the owner's choice, December 2026; grey and dark green
                // before): a thin see-through body that lets the film posters show through,
                // light catching its top, and a bright rim fading towards the bottom
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.10f))
                    )
                )
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.18f), Color.Transparent),
                        center = glintCenter,
                        radius = glintRadius,
                    )
                )
                .border(
                    width = 1.5.dp,
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.60f), Color.White.copy(alpha = 0.15f), Color.White.copy(alpha = 0.35f))
                    ),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center
        ) {
            // ▲: the row above (none on the first row, where ▲ does nothing)
            if (rowIndex > 0) {
                Text(
                    text = "▲", color = inkSoft, fontSize = arrowSize,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = size * 0.04f)
                        .pointerInput(Unit) { detectTapGestures { onRowUp() } }
                        .padding(8.dp)
                )
            }
            // ◄ and ►: the row's left and right numbers
            Digit(row.first().toString(), Modifier.align(Alignment.CenterStart).padding(start = edge))
            Digit(row.last().toString(), Modifier.align(Alignment.CenterEnd).padding(end = edge))
            // OK: the middle number, in the centre button
            Box(
                modifier = Modifier
                    .size(size * 0.40f)
                    .clip(CircleShape)
                    // A smaller bead of the same glass
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.08f))
                        )
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.65f), Color.White.copy(alpha = 0.12f))
                        ),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center
            ) {
                Digit(row[row.length / 2].toString())
            }
            // ▼: the next row, or under the last row the 0 that ▼ enters
            if (zeroBelow) {
                Digit("0", Modifier.align(Alignment.BottomCenter).padding(bottom = size * 0.05f))
            } else {
                Text(
                    text = "▼", color = inkSoft, fontSize = arrowSize,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = size * 0.04f)
                        .pointerInput(Unit) { detectTapGestures { onRowDown() } }
                        .padding(8.dp)
                )
            }
        }
        // Which row is showing
        Column(
            modifier = Modifier.padding(start = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            repeat(rowCount) { index ->
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (index == rowIndex) teal else Color.White.copy(alpha = 0.25f))
                )
            }
        }
    }
}

@Composable
private fun EditorSectionDivider() {
    Box(
        modifier = Modifier
            .padding(top = ProfileSelectionSpacing.EditorPreviewTopOffset)
            .width(NuvioTheme.spacing.hairline)
            .height(ProfileSelectionSpacing.EditorDividerHeight)
            .background(NuvioTheme.colors.Border.copy(alpha = 0.9f))
    )
}

@Composable
private fun ProfileNameField(
    value: String,
    onValueChange: (String) -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val backgroundColor by animateColorAsState(
        targetValue = if (isFocused) NuvioTheme.colors.FocusBackground else Color.White.copy(alpha = 0.05f),
        animationSpec = tween(120),
        label = "profileNameBackground"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isFocused) NuvioTheme.spacing.xxs else NuvioTheme.spacing.hairline,
        animationSpec = tween(120),
        label = "profileNameBorderWidth"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ProfileSelectionSpacing.EditorFieldRadius))
            .background(backgroundColor)
            .border(
                border = if (isFocused) {
                    NuvioTheme.focusRing.border(borderWidth)
                } else {
                    BorderStroke(borderWidth, NuvioTheme.colors.Border)
                },
                shape = RoundedCornerShape(ProfileSelectionSpacing.EditorFieldRadius)
            )
            .padding(horizontal = NuvioTheme.spacing.lg, vertical = 14.dp)
    ) {
        if (value.isEmpty()) {
            Text(
                text = stringResource(R.string.profile_name_placeholder),
                color = NuvioTheme.colors.TextTertiary,
                fontSize = 16.sp
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { isFocused = it.isFocused },
            textStyle = TextStyle(
                color = Color.White,
                fontSize = 16.sp,
                textDirection = TextDirection.Content
            ),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    focusManager.moveFocus(FocusDirection.Down)
                }
            ),
            cursorBrush = NuvioTheme.focusRing.brush()
        )
    }
}

@Composable
private fun OverlayButton(
    text: String,
    isPrimary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxLines: Int = 1, // NuvioTv-Clean: long texts (the skip summary) may wrap
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }

    val bgColor by animateColorAsState(
        targetValue = when {
            !enabled -> Color.White.copy(alpha = 0.04f)
            isPrimary && isFocused -> NuvioTheme.colors.SecondaryVariant
            isPrimary -> NuvioTheme.colors.Secondary
            isFocused -> NuvioTheme.colors.FocusBackground
            else -> Color.White.copy(alpha = 0.06f)
        },
        animationSpec = tween(120),
        label = "btnBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> NuvioTheme.colors.Border
            isFocused -> NuvioTheme.colors.FocusRing
            isPrimary -> NuvioTheme.colors.Secondary
            else -> NuvioTheme.colors.Border
        },
        animationSpec = tween(120),
        label = "btnBorder"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isFocused) NuvioTheme.spacing.xxs else NuvioTheme.spacing.hairline,
        animationSpec = tween(120),
        label = "btnBorderWidth"
    )
    val textColor = when {
        !enabled -> NuvioTheme.colors.TextSecondary
        isPrimary && isFocused -> NuvioTheme.colors.OnSecondaryVariant
        isFocused -> NuvioTheme.colors.FocusContent
        isPrimary -> NuvioTheme.colors.OnSecondary
        else -> NuvioTheme.colors.TextPrimary
    }

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(NuvioTheme.radii.md))
            .background(bgColor)
            .border(
                border = if (isFocused && enabled) {
                    NuvioTheme.focusRing.border(borderWidth)
                } else {
                    BorderStroke(borderWidth, borderColor)
                },
                shape = RoundedCornerShape(NuvioTheme.radii.md)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable(enabled = enabled, interactionSource = interactionSource)
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (enabled && native.action == AndroidKeyEvent.ACTION_UP && isProfileSelectKey(native.keyCode)) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .semantics { role = Role.Button }
            // NuvioTv-Clean: 16 dp (was 28) so two buttons side by side keep their words
            .padding(horizontal = 16.dp, vertical = NuvioTheme.spacing.md),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/** NuvioTv-Clean: "Open <name> now?" after a profile was created in Settings > Profiles. */
@Composable
private fun OpenNewProfileDialog(name: String, onOpen: () -> Unit, onStay: () -> Unit) {
    val openFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        repeat(2) { withFrameNanos { } }
        runCatching { openFocus.requestFocus() }
    }
    com.nuvio.tv.ui.components.TouchDialog(
        onDismissRequest = onStay,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val shape = RoundedCornerShape(20.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .background(Color(0xFF161C26), shape)
                .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
                .padding(horizontal = 30.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = com.nuvio.tv.core.cleanstream.CleanText.t("\"$name\" is ready", "\"$name\" جاهز"),
                color = Color(0xFFEEF2F8),
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = com.nuvio.tv.core.cleanstream.CleanText.t(
                    "You're still in your current profile. Open the new one now?",
                    "ما زلت في ملفك الحالي. هل تريد فتح الملف الجديد الآن؟",
                ),
                color = Color(0xFFB4BFCE),
                fontSize = 15.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                OverlayButton(
                    text = com.nuvio.tv.core.cleanstream.CleanText.t("Open it", "افتحه"),
                    isPrimary = true,
                    modifier = Modifier.focusRequester(openFocus),
                    onClick = onOpen,
                )
                OverlayButton(
                    text = com.nuvio.tv.core.cleanstream.CleanText.t("Stay here", "ابقَ هنا"),
                    isPrimary = false,
                    onClick = onStay,
                )
            }
        }
    }
}
