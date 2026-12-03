package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.engine.JunkCategory
import com.example.engine.formatBytes
import com.example.ui.components.AboutShredModal
import com.example.ui.components.AnimatedObsidianNebula
import com.example.ui.components.AppCacheManagerSheet
import com.example.ui.components.PhotoRecoveryGallerySheet
import com.example.ui.components.StoragePulseGauge
import com.example.ui.glass.LiquidGlassBackdropHost
import com.example.ui.glass.LiquidGlassState
import com.example.ui.glass.LiquidGlassSurface
import com.example.ui.glass.OpticsControlsSheet
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.NeonViolet
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.VioletGlow
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.MainViewModel
import com.example.viewmodel.ShredUiState

@Composable
fun MainScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    fun requiredRuntimeMediaPermissions(): Array<String> {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                Manifest.permission.ACCESS_MEDIA_LOCATION
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.ACCESS_MEDIA_LOCATION
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.ACCESS_MEDIA_LOCATION
            )
            else -> arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
        }
    }

    fun checkAllFilesPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            val readOk = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            val writeOk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
            readOk && writeOk
        }
    }

    val runtimeMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.updateStoragePermission(checkAllFilesPermission())
    }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.updateStoragePermission(checkAllFilesPermission())
    }

    val safTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        viewModel.onSafTreeGranted(uri)
    }

    LaunchedEffect(Unit) {
        viewModel.updateStoragePermission(checkAllFilesPermission())
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.updateStoragePermission(checkAllFilesPermission())
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun requestStorageAccess() {
        runtimeMediaLauncher.launch(requiredRuntimeMediaPermissions())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                settingsLauncher.launch(intent)
            } catch (_: Exception) {
                val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                settingsLauncher.launch(fallback)
            }
        }
    }

    fun requestSafAndroidDataOrSdTree() {
        val initialUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Android/data"
            )
        } else null
        safTreeLauncher.launch(initialUri)
    }

    LiquidGlassBackdropHost(
        modifier = modifier.fillMaxSize(),
        backdropContent = {
            LiquidGlassBackdropHost(
                modifier = Modifier.fillMaxSize(),
                backdropContent = {
                    AnimatedObsidianNebula(modifier = Modifier.fillMaxSize())
                },
                overlayContent = {
                    ShredDashboardContent(
                        state = state,
                        onRequestStorageAccess = ::requestStorageAccess,
                        onRequestSafTree = ::requestSafAndroidDataOrSdTree,
                        onOpenOpticsLab = { viewModel.setOpticsLabOpen(true) },
                        onOpenAbout = { viewModel.setAboutOpen(true) },
                        onPulseScan = viewModel::runPulseScanAll,
                        onToggleMilitaryShred = viewModel::setMilitaryShredEnabled,
                        onScanThumbnails = viewModel::scanThumbnails,
                        onShredThumbnails = viewModel::shredThumbnails,
                        onScanJunk = viewModel::scanJunk,
                        onToggleJunkCategory = viewModel::toggleJunkCategory,
                        onSweepJunk = viewModel::sweepJunk,
                        onOpenAppCacheManager = viewModel::openAppCacheManager,
                        onStartRecoveryScan = viewModel::startDeepPhotoRecoveryScan,
                        onOpenRecoveryGallery = viewModel::openRecoveryGallery,
                        onDismissBanner = viewModel::dismissBanner
                    )
                }
            )
        },
        overlayContent = {
            OpticsControlsSheet(
                visible = state.isOpticsLabOpen,
                state = state.glassState,
                onStateChange = viewModel::updateGlassState,
                onReset = viewModel::resetGlassState,
                onDismiss = { viewModel.setOpticsLabOpen(false) }
            )

            AppCacheManagerSheet(
                visible = state.isAppCacheSheetOpen,
                apps = state.installedApps,
                isLoading = state.isLoadingApps,
                glassState = state.glassState,
                onDismiss = viewModel::closeAppCacheManager
            )

            PhotoRecoveryGallerySheet(
                visible = state.isRecoveryGalleryOpen,
                photos = state.recoverablePhotos,
                selectedPaths = state.selectedRecoveryPaths,
                isRestoring = state.isRestoringPhotos,
                restoreProgress = state.restoreProgress,
                glassState = state.glassState,
                onToggleSelect = viewModel::togglePhotoSelection,
                onSelectAll = viewModel::setAllPhotosSelected,
                onRestoreSelected = viewModel::restoreSelectedPhotos,
                onDismiss = viewModel::closeRecoveryGallery
            )

            AboutShredModal(
                visible = state.isAboutOpen,
                glassState = state.glassState,
                onDismiss = { viewModel.setAboutOpen(false) }
            )
        }
    )
}

@Composable
private fun ShredDashboardContent(
    state: ShredUiState,
    onRequestStorageAccess: () -> Unit,
    onRequestSafTree: () -> Unit,
    onOpenOpticsLab: () -> Unit,
    onOpenAbout: () -> Unit,
    onPulseScan: () -> Unit,
    onToggleMilitaryShred: (Boolean) -> Unit,
    onScanThumbnails: () -> Unit,
    onShredThumbnails: () -> Unit,
    onScanJunk: () -> Unit,
    onToggleJunkCategory: (JunkCategory) -> Unit,
    onSweepJunk: () -> Unit,
    onOpenAppCacheManager: () -> Unit,
    onStartRecoveryScan: () -> Unit,
    onOpenRecoveryGallery: () -> Unit,
    onDismissBanner: () -> Unit
) {
    val scrollState = rememberScrollState()
    val glass = state.glassState

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            ShredTopBar(
                hasPermission = state.hasStoragePermission,
                volumesCount = state.storageTelemetry.mountedVolumesCount,
                onOpenAbout = onOpenAbout,
                onOpenOpticsLab = onOpenOpticsLab
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                AnimatedVisibility(visible = state.statusBannerMessage != null) {
                    state.statusBannerMessage?.let { msg ->
                        LiquidGlassSurface(
                            state = glass,
                            accentColor = ElectricCyan,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onDismissBanner() }
                                .testTag("status_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ElectricCyan,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "DISMISS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkMuted
                                )
                            }
                        }
                    }
                }

                PermissionOnboardingCard(
                    hasAllFilesPermission = state.hasStoragePermission,
                    safTreeCount = state.safTreeCount,
                    glassState = glass,
                    onGrantAccess = onRequestStorageAccess,
                    onGrantSafTree = onRequestSafTree
                )

                StoragePulseGauge(
                    telemetry = state.storageTelemetry,
                    reclaimableBytes = state.totalReclaimableBytes,
                    reclaimedSessionBytes = state.totalReclaimedSessionBytes,
                    isScanning = state.isScanningThumbs || state.isScanningJunk,
                    glassState = glass,
                    onPulseScan = onPulseScan
                )

                ThumbnailShredderCard(
                    state = state,
                    glassState = glass,
                    onToggleMilitary = onToggleMilitaryShred,
                    onScan = onScanThumbnails,
                    onShred = onShredThumbnails
                )

                CacheJunkSweeperCard(
                    state = state,
                    glassState = glass,
                    onScan = onScanJunk,
                    onToggleCategory = onToggleJunkCategory,
                    onSweep = onSweepJunk,
                    onOpenAppCacheManager = onOpenAppCacheManager
                )

                DeepPhotoRecoveryCard(
                    state = state,
                    glassState = glass,
                    onStartScan = onStartRecoveryScan,
                    onOpenGallery = onOpenRecoveryGallery
                )

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ShredTopBar(
    hasPermission: Boolean,
    volumesCount: Int,
    onOpenAbout: () -> Unit,
    onOpenOpticsLab: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displaySmall,
                    color = InkPrimary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (hasPermission) ElectricCyan.copy(alpha = 0.16f)
                            else WarningAmber.copy(alpha = 0.16f)
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (hasPermission) "FULL I/O · ${volumesCount}V" else "LIMITED",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasPermission) ElectricCyan else WarningAmber
                    )
                }
            }
            Text(
                text = stringResource(R.string.app_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = InkSecondary
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = onOpenAbout,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
                    .testTag("about_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = "About Shred and developer credits",
                    tint = InkSecondary
                )
            }

            Button(
                onClick = onOpenOpticsLab,
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonViolet.copy(alpha = 0.88f),
                    contentColor = InkPrimary
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("optics_lab_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Open Optics Lab shader tuner",
                    tint = ElectricCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.optics_lab),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun PermissionOnboardingCard(
    hasAllFilesPermission: Boolean,
    safTreeCount: Int,
    glassState: LiquidGlassState,
    onGrantAccess: () -> Unit,
    onGrantSafTree: () -> Unit
) {
    val accent = if (hasAllFilesPermission) ElectricCyan else WarningAmber
    LiquidGlassSurface(
        state = glassState,
        accentColor = accent,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("permission_onboarding_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (hasAllFilesPermission) Icons.Rounded.VerifiedUser else Icons.Rounded.LockOpen,
                        contentDescription = null,
                        tint = accent
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = if (hasAllFilesPermission) {
                            "Unrestricted Storage Active"
                        } else {
                            stringResource(R.string.storage_access_required)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                    Text(
                        text = if (hasAllFilesPermission) {
                            "All volumes unlocked · $safTreeCount SAF tree(s) linked"
                        } else {
                            "MANAGE_EXTERNAL_STORAGE + Media + SAF Tree"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = accent
                    )
                }
            }

            if (!hasAllFilesPermission) {
                Text(
                    text = stringResource(R.string.storage_access_rationale),
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Button(
                    onClick = onGrantAccess,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WarningAmber,
                        contentColor = ObsidianDeep
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("grant_storage_permission_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.grant_storage_access),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            OutlinedButton(
                onClick = onGrantSafTree,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("grant_saf_tree_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.CreateNewFolder,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Unlock Protected Folder (Android/data or SD)",
                    color = ElectricCyan,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun ThumbnailShredderCard(
    state: ShredUiState,
    glassState: LiquidGlassState,
    onToggleMilitary: (Boolean) -> Unit,
    onScan: () -> Unit,
    onShred: () -> Unit
) {
    LiquidGlassSurface(
        state = glassState,
        accentColor = ElectricCyan,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("thumbnail_shredder_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ElectricCyan.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteForever,
                            contentDescription = "Thumbnails & Military Shredder",
                            tint = ElectricCyan
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Thumbnails & Military Shredder",
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = "Unlimited-depth scan across all mounted volumes",
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .clickable { onToggleMilitary(!state.militaryShredEnabled) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = if (state.militaryShredEnabled) ElectricCyan else InkMuted,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.military_shred_label),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = InkPrimary
                        )
                        Text(
                            text = "0x00 overwrite + fsync + random rename",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkMuted
                        )
                    }
                }
                Switch(
                    checked = state.militaryShredEnabled,
                    onCheckedChange = onToggleMilitary,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianDeep,
                        checkedTrackColor = ElectricCyan
                    ),
                    modifier = Modifier.testTag("military_shred_switch")
                )
            }

            Text(
                text = when {
                    state.isScanningThumbs -> "Scanning every storage volume at full depth..."
                    state.thumbItems.isNotEmpty() ->
                        "${state.thumbItems.size} thumbnail artifacts (${formatBytes(state.thumbTotalBytes)}) ready to shred"
                    state.thumbScanComplete -> "Clean — 0 thumbnail cache artifacts detected"
                    else -> "Tap Scan to locate hidden .thumbnails and .thumbdata files"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = InkSecondary
            )

            if (state.isShreddingThumbs && state.shredProgress != null) {
                val p = state.shredProgress
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = {
                            if (p.totalCount > 0) p.processedCount.toFloat() / p.totalCount.toFloat() else 0f
                        },
                        color = ElectricCyan,
                        trackColor = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Shredding ${p.processedCount}/${p.totalCount}: ${p.currentFileName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onScan,
                    enabled = !state.isScanningThumbs && !state.isShreddingThumbs,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("scan_thumbnails_button")
                ) {
                    Text(
                        text = if (state.isScanningThumbs) "Scanning..." else "Scan Thumbs",
                        color = ElectricCyan
                    )
                }
                Button(
                    onClick = onShred,
                    enabled = state.thumbItems.isNotEmpty() && !state.isShreddingThumbs,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = ObsidianDeep
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("shred_thumbnails_button")
                ) {
                    Text(
                        text = if (state.militaryShredEnabled) "Zero-Fill Shred" else "Delete Now",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CacheJunkSweeperCard(
    state: ShredUiState,
    glassState: LiquidGlassState,
    onScan: () -> Unit,
    onToggleCategory: (JunkCategory) -> Unit,
    onSweep: () -> Unit,
    onOpenAppCacheManager: () -> Unit
) {
    LiquidGlassSurface(
        state = glassState,
        accentColor = VioletGlow,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cache_junk_sweeper_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(VioletGlow.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CleaningServices,
                        contentDescription = "Cache & Junk Sweeper",
                        tint = VioletGlow
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Cache & Junk Sweeper",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                    Text(
                        text = ".tmp · .log · .cache · empty dirs · obsolete .apk",
                        style = MaterialTheme.typography.labelSmall,
                        color = VioletGlow
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                JunkCategory.entries.forEach { category ->
                    val count = state.junkItems.count { it.category == category }
                    val selected = category in state.selectedJunkCategories
                    FilterChip(
                        selected = selected,
                        onClick = { onToggleCategory(category) },
                        label = {
                            Text(
                                text = if (state.junkScanComplete) "${category.label} ($count)" else category.label,
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NeonViolet.copy(alpha = 0.38f),
                            selectedLabelColor = InkPrimary,
                            containerColor = Color.White.copy(alpha = 0.06f),
                            labelColor = InkSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            selectedBorderColor = VioletGlow,
                            borderColor = Color.White.copy(alpha = 0.12f)
                        )
                    )
                }
            }

            Text(
                text = when {
                    state.isScanningJunk -> "Sweeping every directory across all storage roots..."
                    state.filteredJunkItems.isNotEmpty() ->
                        "${state.filteredJunkItems.size} selected items (${formatBytes(state.filteredJunkTotalBytes)})"
                    state.junkScanComplete -> "No residual junk matching active filters"
                    else -> "Scan storage for stale logs, temp fragments, and unused APKs"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = InkSecondary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onScan,
                    enabled = !state.isScanningJunk && !state.isSweepingJunk,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("scan_junk_button")
                ) {
                    Text(
                        text = if (state.isScanningJunk) "Scanning..." else "Scan Junk",
                        color = VioletGlow
                    )
                }
                Button(
                    onClick = onSweep,
                    enabled = state.filteredJunkItems.isNotEmpty() && !state.isSweepingJunk,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonViolet,
                        contentColor = InkPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("sweep_junk_button")
                ) {
                    Text(
                        text = if (state.isSweepingJunk) "Sweeping..." else "Sweep Junk",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            OutlinedButton(
                onClick = onOpenAppCacheManager,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("open_app_cache_manager_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Apps,
                    contentDescription = null,
                    tint = VioletGlow,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Open App Cache Manager",
                    color = InkPrimary,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun DeepPhotoRecoveryCard(
    state: ShredUiState,
    glassState: LiquidGlassState,
    onStartScan: () -> Unit,
    onOpenGallery: () -> Unit
) {
    LiquidGlassSurface(
        state = glassState,
        accentColor = WarningAmber,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("deep_photo_recovery_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(WarningAmber.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoFixHigh,
                        contentDescription = "Deep Photo Recovery",
                        tint = WarningAmber
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Exhaustive File & Photo Carving",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                    Text(
                        text = "Inspects EVERY file on all volumes (zero exclusions)",
                        style = MaterialTheme.typography.labelSmall,
                        color = WarningAmber
                    )
                }
            }

            if (state.isScanningRecovery) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        color = WarningAmber,
                        trackColor = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Scanned ${state.recoveryFilesScanned} files across ${state.recoveryDirsScanned} dirs · ${state.recoverablePhotos.size} found",
                        style = MaterialTheme.typography.labelSmall,
                        color = WarningAmber
                    )
                    if (state.recoveryCurrentPath.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = InkMuted,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = state.recoveryCurrentPath,
                                style = MaterialTheme.typography.labelSmall,
                                color = InkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = when {
                        state.recoverablePhotos.isNotEmpty() ->
                            "Inspected ${state.recoveryFilesScanned} files · Located ${state.recoverablePhotos.size} images across trash, caches & carved sectors"
                        state.recoveryScanComplete ->
                            "Exhaustive scan complete (${state.recoveryFilesScanned} files across ${state.recoveryDirsScanned} dirs) — 0 images found"
                        else ->
                            "Scans literally every file on internal storage, SD/OTG mounts, and granted SAF folders for JPEG/PNG/WEBP magic bytes"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onStartScan,
                    enabled = !state.isScanningRecovery,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("start_deep_recovery_button")
                ) {
                    Text(
                        text = if (state.isScanningRecovery) "Carving..." else "Scan All Files",
                        color = WarningAmber
                    )
                }
                Button(
                    onClick = onOpenGallery,
                    enabled = state.recoverablePhotos.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WarningAmber,
                        contentColor = ObsidianDeep
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("open_recovery_gallery_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Inspect (${state.recoverablePhotos.size})",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
