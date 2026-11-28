package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.LocalImageStorage
import com.example.data.SettingsRepository
import com.example.remote.RemoteControlRepository
import com.example.remote.RemoteRole
import com.example.remote.RemoteRoom
import com.example.remote.RemoteRoomState
import com.example.remote.attemptAutoSignIn
import com.example.remote.checkPendingBrowserSignIn
import com.example.remote.findActivity
import com.example.remote.isFirebaseInitialized
import com.example.remote.onGoogleBrowserSignInClicked
import com.example.remote.onGoogleSignInClicked
import com.example.remote.signOutGoogleAccount
import kotlinx.coroutines.Job
import com.example.service.OverlayForegroundService
import com.example.ui.MainUiState
import com.example.ui.RemoteControlUiState
import com.example.ui.RemoteControlViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusActiveEmerald
import com.example.ui.theme.StatusWarningAmber
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import java.io.File

@Composable
fun RemoteControlAuthGate(
    currentUser: FirebaseUser?,
    mainUiState: MainUiState,
    onOpenOverlayPermission: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) {
        CredentialManager.create(context.findActivity() ?: context)
    }

    var autoSignInJob by remember { mutableStateOf<Job?>(null) }
    var isManualSigningIn by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (currentUser == null) {
            checkPendingBrowserSignIn(
                context = context,
                scope = scope,
                onAuthSuccess = {
                    isManualSigningIn = false
                    authError = null
                },
                onAuthError = { message ->
                    isManualSigningIn = false
                    authError = message
                }
            )
            autoSignInJob = attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {
                    authError = null
                },
                onUnauthenticated = {
                    // Silent background check finished; manual button remains ready
                },
                scope = scope
            )
        }
    }

    val firebaseReady = remember(appContext) { isFirebaseInitialized(appContext) }
    if (!firebaseReady || currentUser == null) {
        RemoteAuthPromptScreen(
            isLoading = isManualSigningIn,
            errorMessage = if (!firebaseReady) {
                "Cloud pairing requires Firebase configuration (app/google-services.json) in this build. Local overlays and social media overlays continue working normally."
            } else {
                authError
            },
            onSignInClick = {
                if (!firebaseReady) {
                    onShowSnackbar("Firebase config (app/google-services.json) is missing in this build.")
                    return@RemoteAuthPromptScreen
                }
                if (isManualSigningIn) return@RemoteAuthPromptScreen
                autoSignInJob?.cancel()
                autoSignInJob = null
                isManualSigningIn = true
                authError = null
                onGoogleSignInClicked(
                    context = context,
                    credentialManager = credentialManager,
                    onAuthSuccess = {
                        isManualSigningIn = false
                        authError = null
                        onShowSnackbar("Signed in with Google!")
                    },
                    onAuthError = { message ->
                        isManualSigningIn = false
                        authError = message
                        onShowSnackbar(message)
                    },
                    scope = scope,
                    onAuthCancelled = {
                        isManualSigningIn = false
                        onShowSnackbar("Sign-in cancelled. Tap again or use Browser Sign-In below.")
                    }
                )
            },
            onBrowserSignInClick = {
                if (!firebaseReady) {
                    onShowSnackbar("Firebase config (app/google-services.json) is missing in this build.")
                    return@RemoteAuthPromptScreen
                }
                if (isManualSigningIn) return@RemoteAuthPromptScreen
                autoSignInJob?.cancel()
                autoSignInJob = null
                isManualSigningIn = true
                authError = null
                onGoogleBrowserSignInClicked(
                    context = context,
                    onAuthSuccess = {
                        isManualSigningIn = false
                        authError = null
                        onShowSnackbar("Signed in with Google!")
                    },
                    onAuthError = { message ->
                        isManualSigningIn = false
                        authError = message
                        onShowSnackbar(message)
                    },
                    scope = scope
                )
            },
            modifier = modifier
        )
        return
    }

    // Re-scope ViewModel cleanly per authenticated user UID
    key(currentUser.uid) {
        val remoteViewModel: RemoteControlViewModel = viewModel(
            key = currentUser.uid,
            factory = viewModelFactory {
                initializer {
                    val db = FirebaseFirestore.getInstance(
                        appContext.getString(R.string.firestore_database_id)
                    )
                    RemoteControlViewModel(
                        repository = RemoteControlRepository(db),
                        settingsRepository = SettingsRepository(appContext),
                        imageStorage = LocalImageStorage(appContext),
                        currentUserId = currentUser.uid,
                        onStartReceiverService = {
                            OverlayForegroundService.startRemoteReceiver(appContext)
                        },
                        onStopReceiverService = {
                            OverlayForegroundService.stopRemoteReceiver(appContext)
                        }
                    )
                }
            }
        )

        val remoteUiState by remoteViewModel.uiState.collectAsStateWithLifecycle()

        // Ensure Receiver foreground listener stays alive whenever paired & overlay permission is granted
        LaunchedEffect(
            remoteUiState.role,
            remoteUiState.roomCode,
            mainUiState.permissions.canDrawOverlays
        ) {
            remoteViewModel.ensureReceiverServiceActive(mainUiState.permissions.canDrawOverlays)
        }

        // Surface feedback banners via Snackbar
        LaunchedEffect(remoteUiState.statusMessage, remoteUiState.errorMessage) {
            val msg = remoteUiState.errorMessage ?: remoteUiState.statusMessage
            if (!msg.isNullOrBlank()) {
                onShowSnackbar(msg)
                remoteViewModel.clearMessages()
            }
        }

        // Dedicated zero-permission Admin image pickers
        val adminPhotoPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) {
                remoteViewModel.uploadAdminImage(uri)
            }
        }

        val adminFilePicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                remoteViewModel.uploadAdminImage(uri)
            }
        }

        val launchAdminFiles: () -> Unit = {
            runCatching {
                adminFilePicker.launch(arrayOf("image/*"))
            }.onFailure {
                onShowSnackbar("No file manager found on this device.")
            }
        }

        val launchAdminGallery: () -> Unit = {
            val pickerAvailable = runCatching {
                ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)
            }.getOrDefault(false)
            if (pickerAvailable) {
                runCatching {
                    adminPhotoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }.onFailure {
                    launchAdminFiles()
                }
            } else {
                launchAdminFiles()
            }
        }

        RemoteControlContent(
            currentUser = currentUser,
            mainUiState = mainUiState,
            remoteUiState = remoteUiState,
            onStartAsAdmin = remoteViewModel::startAsAdmin,
            onConnectAsReceiver = { code ->
                remoteViewModel.connectAsReceiver(
                    rawCode = code,
                    canDrawOverlays = mainUiState.permissions.canDrawOverlays
                )
            },
            onUploadAdminGallery = launchAdminGallery,
            onUploadAdminFiles = launchAdminFiles,
            onToggleRemoteOverlay = remoteViewModel::toggleRemoteOverlay,
            onLogoutAndDisconnect = remoteViewModel::logoutAndDisconnect,
            onSwitchGoogleAccount = {
                signOutGoogleAccount(
                    context = context,
                    credentialManager = credentialManager,
                    scope = scope,
                    beforeFirebaseSignOut = {
                        remoteViewModel.disconnectSessionNow(showUserMessage = false)
                    },
                    onSignOutComplete = {
                        onShowSnackbar("Signed out. Sign in with another Google account anytime.")
                    }
                )
            },
            onCopyCode = { code ->
                val copied = runCatching {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Overlay Pairing Code", code))
                    clipboard != null
                }.getOrDefault(false)
                if (copied) {
                    onShowSnackbar("Connection code $code copied.")
                } else {
                    onShowSnackbar("Connection code: $code")
                }
            },
            onOpenOverlayPermission = onOpenOverlayPermission,
            modifier = modifier
        )
    }
}

@Composable
private fun RemoteAuthPromptScreen(
    isLoading: Boolean,
    errorMessage: String?,
    onSignInClick: () -> Unit,
    onBrowserSignInClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            SectionHeader(
                title = "Another Device Control",
                subtitle = "Connect an Admin phone and a Receiver phone for instant remote overlays"
            )
        }

        item {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(24.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = CircleShape,
                            modifier = Modifier.size(68.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Devices,
                                    contentDescription = "Another Device Controlling",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        Text(
                            text = "Sign In to Link Two Devices",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )

                        Text(
                            text = "Sign in with Google on both phones (same or different accounts) to pair securely via a 6-character code. Admin uploads an image and taps to show or remove the overlay immediately on Receiver.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        if (!errorMessage.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Button(
                            onClick = onSignInClick,
                            enabled = !isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("remote_google_signin_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("Signing in…")
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.AccountCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Sign in with Google",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = onBrowserSignInClick,
                            enabled = !isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("remote_google_browser_signin_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Link,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Sign in with Google in Browser",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteControlContent(
    currentUser: FirebaseUser,
    mainUiState: MainUiState,
    remoteUiState: RemoteControlUiState,
    onStartAsAdmin: () -> Unit,
    onConnectAsReceiver: (String) -> Unit,
    onUploadAdminGallery: () -> Unit,
    onUploadAdminFiles: () -> Unit,
    onToggleRemoteOverlay: (Boolean) -> Unit,
    onLogoutAndDisconnect: () -> Unit,
    onSwitchGoogleAccount: () -> Unit,
    onCopyCode: (String) -> Unit,
    onOpenOverlayPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeRoom = remoteUiState.activeRoom
    val statusLabel = when {
        remoteUiState.role == RemoteRole.ADMIN && activeRoom?.overlayActive == true -> "OVERLAY LIVE"
        remoteUiState.role == RemoteRole.ADMIN && activeRoom?.isConnected == true -> "ADMIN CONNECTED"
        remoteUiState.role == RemoteRole.ADMIN -> "WAITING PEER"
        remoteUiState.role == RemoteRole.RECEIVER && activeRoom?.overlayActive == true -> "SHOWING LIVE"
        remoteUiState.role == RemoteRole.RECEIVER -> "RECEIVER LIVE"
        else -> "UNPAIRED"
    }
    val statusActive = (remoteUiState.role == RemoteRole.ADMIN && activeRoom?.isConnected == true) ||
        remoteUiState.role == RemoteRole.RECEIVER
    val statusWarning = remoteUiState.role == RemoteRole.ADMIN && activeRoom?.isConnected != true

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Header + Status Pill
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Another Device Control",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Real-time Admin & Receiver overlay link",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusPill(
                    label = statusLabel,
                    isActive = statusActive,
                    isWarning = statusWarning
                )
            }
        }

        // Signed-in account bar
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudDone,
                            contentDescription = null,
                            tint = StatusActiveEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = currentUser.email ?: currentUser.displayName ?: "Signed in",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                    TextButton(
                        onClick = onSwitchGoogleAccount,
                        modifier = Modifier.testTag("remote_switch_account_button")
                    ) {
                        Text("Switch Account", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // Error card if Firestore stream reported an error
        if (remoteUiState.roomState is RemoteRoomState.Error) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = remoteUiState.roomState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }

        when (remoteUiState.role) {
            RemoteRole.NONE -> {
                item {
                    RoleSelectionSection(
                        canDrawOverlays = mainUiState.permissions.canDrawOverlays,
                        isBusy = remoteUiState.isBusy,
                        onStartAsAdmin = onStartAsAdmin,
                        onConnectAsReceiver = onConnectAsReceiver,
                        onOpenOverlayPermission = onOpenOverlayPermission
                    )
                }
            }

            RemoteRole.ADMIN -> {
                item {
                    AdminConnectedSection(
                        roomCode = remoteUiState.roomCode,
                        room = activeRoom,
                        isLoadingRoom = remoteUiState.roomState is RemoteRoomState.Loading,
                        localPreviewPath = remoteUiState.localAdminPreviewPath,
                        localPreviewUpdatedAt = remoteUiState.localAdminPreviewUpdatedAt,
                        isUploadingImage = remoteUiState.isUploadingImage,
                        isTogglingOverlay = remoteUiState.isTogglingOverlay,
                        isBusy = remoteUiState.isBusy,
                        onCopyCode = { onCopyCode(remoteUiState.roomCode) },
                        onUploadGallery = onUploadAdminGallery,
                        onUploadFiles = onUploadAdminFiles,
                        onToggleOverlay = onToggleRemoteOverlay,
                        onLogoutAndDisconnect = onLogoutAndDisconnect
                    )
                }
            }

            RemoteRole.RECEIVER -> {
                item {
                    ReceiverConnectedSection(
                        roomCode = remoteUiState.roomCode,
                        room = activeRoom,
                        isLoadingRoom = remoteUiState.roomState is RemoteRoomState.Loading,
                        canDrawOverlays = mainUiState.permissions.canDrawOverlays,
                        decodedImagePath = mainUiState.runtime.remoteDecodedImagePath,
                        decodedImageVersion = mainUiState.runtime.remoteDecodedImageVersion,
                        isServiceRunning = mainUiState.runtime.isServiceRunning,
                        isBusy = remoteUiState.isBusy,
                        onOpenOverlayPermission = onOpenOverlayPermission,
                        onLogoutAndDisconnect = onLogoutAndDisconnect
                    )
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun RoleSelectionSection(
    canDrawOverlays: Boolean,
    isBusy: Boolean,
    onStartAsAdmin: () -> Unit,
    onConnectAsReceiver: (String) -> Unit,
    onOpenOverlayPermission: () -> Unit
) {
    var codeInput by rememberSaveable { mutableStateOf("") }
    val focusManager = LocalFocusManager.current

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // Option 1: Admin (Controller)
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AdminPanelSettings,
                            contentDescription = "Admin Role",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Admin (Controller)",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Upload image & trigger overlay on another phone",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = "Generates a 6-character pairing code. Once the Receiver enters it, tap one button to display your uploaded image immediately and tap again to remove it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = onStartAsAdmin,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("remote_start_admin_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Link,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Start as Admin & Generate Code")
                }
            }
        }

        // Option 2: Receiver (Target Device)
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhoneAndroid,
                            contentDescription = "Receiver Role",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Receiver (Target Device)",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Displays Admin's overlay image on this screen",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!canDrawOverlays) {
                    Surface(
                        color = StatusWarningAmber.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Layers,
                                    contentDescription = null,
                                    tint = StatusWarningAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Overlay permission needed to display remote images.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            FilledTonalButton(
                                onClick = onOpenOverlayPermission,
                                modifier = Modifier.testTag("remote_receiver_perm_button"),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("Allow")
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { raw ->
                        codeInput = raw.uppercase().filter { it.isLetterOrDigit() }.take(8)
                    },
                    label = { Text("Enter 6-character Admin Code") },
                    placeholder = { Text("e.g. K7M4P9") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = MonoFontFamily,
                        letterSpacing = 3.sp
                    ),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            focusManager.clearFocus()
                            if (codeInput.length >= 6) {
                                onConnectAsReceiver(codeInput)
                            }
                        }
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("remote_code_input")
                )

                Button(
                    onClick = {
                        focusManager.clearFocus()
                        onConnectAsReceiver(codeInput)
                    },
                    enabled = !isBusy && codeInput.length >= 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("remote_connect_receiver_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    )
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSecondary
                        )
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Filled.CastConnected,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Connect as Receiver")
                }
            }
        }
    }
}

@Composable
private fun AdminConnectedSection(
    roomCode: String,
    room: RemoteRoom?,
    isLoadingRoom: Boolean,
    localPreviewPath: String?,
    localPreviewUpdatedAt: Long,
    isUploadingImage: Boolean,
    isTogglingOverlay: Boolean,
    isBusy: Boolean,
    onCopyCode: () -> Unit,
    onUploadGallery: () -> Unit,
    onUploadFiles: () -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onLogoutAndDisconnect: () -> Unit
) {
    val context = LocalContext.current
    val isConnected = room?.isConnected == true
    val overlayActive = room?.overlayActive == true
    val hasImage = room?.hasRemoteImage == true
    val canToggle = isConnected && hasImage && !isTogglingOverlay && !isUploadingImage

    val formattedCode = if (roomCode.length == 6) {
        "${roomCode.substring(0, 3)} - ${roomCode.substring(3)}"
    } else {
        roomCode
    }

    val buttonColor by animateColorAsState(
        targetValue = when {
            overlayActive -> MaterialTheme.colorScheme.error
            canToggle -> StatusActiveEmerald
            else -> MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(220),
        label = "remoteTriggerColor"
    )

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // Pairing Code & Connection Banner
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                width = if (isConnected) 1.5.dp else 1.dp,
                color = if (isConnected) StatusActiveEmerald.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ADMIN PAIRING CODE",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = onCopyCode,
                        modifier = Modifier.testTag("remote_copy_code_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = "Copy pairing code",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Copy")
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = formattedCode,
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isConnected) Icons.Filled.CheckCircle else Icons.Filled.Devices,
                        contentDescription = null,
                        tint = if (isConnected) StatusActiveEmerald else StatusWarningAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when {
                            isLoadingRoom -> "Connecting to pairing room…"
                            isConnected -> "Connected to ${room?.receiverDeviceName?.ifBlank { "Receiver Phone" }} • Stays linked until Log Out"
                            else -> "Waiting for Receiver phone to enter code $roomCode"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Instant Overlay Trigger Hero Card
        Card(
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                width = if (overlayActive) 1.5.dp else 1.dp,
                color = if (overlayActive) MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Instant Remote Control",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Button(
                    onClick = { onToggleOverlay(!overlayActive) },
                    enabled = canToggle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(78.dp)
                        .testTag("remote_toggle_overlay_button"),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = buttonColor,
                        contentColor = Color.White
                    )
                ) {
                    if (isTogglingOverlay) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                            color = Color.White
                        )
                        Spacer(Modifier.width(12.dp))
                        Text("Sending command…", style = MaterialTheme.typography.titleMedium)
                    } else {
                        Icon(
                            imageVector = if (overlayActive) Icons.Filled.VisibilityOff else Icons.Filled.CastConnected,
                            contentDescription = null,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        AnimatedContent(
                            targetState = overlayActive,
                            label = "adminTriggerLabel"
                        ) { isShowing ->
                            Column(horizontalAlignment = Alignment.Start) {
                                Text(
                                    text = if (isShowing) "REMOVE OVERLAY NOW" else "DISPLAY IMAGE NOW",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isShowing) {
                                        "Tap to hide overlay on Receiver immediately"
                                    } else {
                                        "Tap to show image over Receiver screen immediately"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.9f)
                                )
                            }
                        }
                    }
                }

                if (!isConnected || !hasImage) {
                    Text(
                        text = when {
                            !hasImage && !isConnected -> "Step 1: Upload an image below. Step 2: Enter code $roomCode on the Receiver phone."
                            !hasImage -> "Upload an image below to enable instant remote display."
                            else -> "Waiting for Receiver phone to connect with code $roomCode."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Upload Image from Admin Card
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Admin Remote Image",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (hasImage && room != null) {
                        Surface(
                            color = StatusActiveEmerald.copy(alpha = 0.16f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = "Synced v${room.imageVersion}",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusActiveEmerald,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(184.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(18.dp)
                        )
                        .clickable(enabled = !isUploadingImage, onClick = onUploadGallery)
                        .testTag("remote_admin_image_preview"),
                    contentAlignment = Alignment.Center
                ) {
                    if (isUploadingImage) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "Compressing & syncing image…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (!localPreviewPath.isNullOrBlank() && File(localPreviewPath).exists()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(File(localPreviewPath))
                                .memoryCacheKey("${localPreviewPath}_${localPreviewUpdatedAt}")
                                .diskCacheKey("${localPreviewPath}_${localPreviewUpdatedAt}")
                                .crossfade(true)
                                .build(),
                            contentDescription = "Admin remote overlay image preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AddPhotoAlternate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(38.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (hasImage) "Image synced on cloud — tap to replace" else "Tap to Upload Image from Admin",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Automatically delivered to the connected Receiver",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onUploadGallery,
                        enabled = !isUploadingImage,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("remote_admin_upload_gallery"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (hasImage) "Change Image" else "Upload Image")
                    }

                    OutlinedButton(
                        onClick = onUploadFiles,
                        enabled = !isUploadingImage,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("remote_admin_upload_files"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = "Pick image from files",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Files")
                    }
                }
            }
        }

        // Log Out & Disconnect button
        LogoutDisconnectButton(
            isBusy = isBusy,
            onClick = onLogoutAndDisconnect
        )
    }
}

@Composable
private fun ReceiverConnectedSection(
    roomCode: String,
    room: RemoteRoom?,
    isLoadingRoom: Boolean,
    canDrawOverlays: Boolean,
    decodedImagePath: String?,
    decodedImageVersion: Long,
    isServiceRunning: Boolean,
    isBusy: Boolean,
    onOpenOverlayPermission: () -> Unit,
    onLogoutAndDisconnect: () -> Unit
) {
    val context = LocalContext.current
    val overlayActive = room?.overlayActive == true
    val adminName = room?.adminDeviceName?.ifBlank { "Admin Device" } ?: "Admin Device"

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // Permission warning if Receiver hasn't allowed overlay yet
        if (!canDrawOverlays) {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Overlay Permission Required",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Text(
                        text = "Allow \"Display over other apps\" so Admin's image can pop up immediately over your screen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Button(
                        onClick = onOpenOverlayPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("remote_receiver_grant_overlay"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Layers,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Allow Display Over Other Apps")
                    }
                }
            }
        }

        // Connection & Live Command Card
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                width = 1.5.dp,
                color = if (overlayActive) MaterialTheme.colorScheme.secondary
                else StatusActiveEmerald.copy(alpha = 0.6f)
            )
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = StatusActiveEmerald,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Connected as Receiver",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = CircleShape
                    ) {
                        Text(
                            text = roomCode,
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = if (isLoadingRoom) {
                        "Syncing connection with Admin…"
                    } else {
                        "Controlled by $adminName. Connection stays active even in the background until you click Log Out."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Surface(
                    color = if (overlayActive) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (overlayActive) Icons.Filled.CastConnected else Icons.Filled.PhoneAndroid,
                            contentDescription = null,
                            tint = if (overlayActive) MaterialTheme.colorScheme.secondary else StatusActiveEmerald,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = if (overlayActive) "DISPLAYING OVERLAY NOW" else "STANDING BY FOR ADMIN",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (overlayActive) {
                                    "Admin will tap again to remove the overlay."
                                } else if (isServiceRunning) {
                                    "Background listener active — ready for instant trigger."
                                } else {
                                    "Waiting for overlay permission & background service."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Received Image Preview Card
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Synced Image from Admin",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(18.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (!decodedImagePath.isNullOrBlank() && File(decodedImagePath).exists()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(File(decodedImagePath))
                                .memoryCacheKey("${decodedImagePath}_${decodedImageVersion}")
                                .diskCacheKey("${decodedImagePath}_${decodedImageVersion}")
                                .crossfade(true)
                                .build(),
                            contentDescription = "Image synced from Admin device",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PhotoLibrary,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(34.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Waiting for Admin to upload an image",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Text(
                    text = "Overlay size, opacity, and position follow your Studio tab preferences.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Log Out & Disconnect button
        LogoutDisconnectButton(
            isBusy = isBusy,
            onClick = onLogoutAndDisconnect
        )
    }
}

@Composable
private fun LogoutDisconnectButton(
    isBusy: Boolean,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = !isBusy,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("remote_logout_button"),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.error
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f))
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.Logout,
            contentDescription = "Log out and disconnect device",
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "Log Out & Disconnect",
            style = MaterialTheme.typography.titleMedium
        )
    }
}
