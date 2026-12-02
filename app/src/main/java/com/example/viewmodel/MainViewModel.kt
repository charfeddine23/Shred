package com.example.viewmodel

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.engine.DeviceStorageTelemetry
import com.example.engine.InstalledAppInfo
import com.example.engine.JunkCategory
import com.example.engine.JunkItem
import com.example.engine.PhotoRecoveryEngine
import com.example.engine.RecoverablePhoto
import com.example.engine.RecoveryScanEvent
import com.example.engine.RestoreProgress
import com.example.engine.SecureShredder
import com.example.engine.ShredProgress
import com.example.engine.ShreddableItem
import com.example.engine.StoragePaths
import com.example.engine.StorageScannerEngine
import com.example.engine.formatBytes
import com.example.ui.glass.LiquidGlassState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val Context.opticsDataStore by preferencesDataStore(name = "shred_optics_prefs")

data class ShredUiState(
    val glassState: LiquidGlassState = LiquidGlassState.Default,
    val isOpticsLabOpen: Boolean = false,
    val isAboutOpen: Boolean = false,
    val hasStoragePermission: Boolean = false,
    val storageTelemetry: DeviceStorageTelemetry = DeviceStorageTelemetry(),
    val militaryShredEnabled: Boolean = true,

    // Thumbnails & Military Shredder
    val isScanningThumbs: Boolean = false,
    val isShreddingThumbs: Boolean = false,
    val thumbItems: List<ShreddableItem> = emptyList(),
    val thumbScanComplete: Boolean = false,
    val shredProgress: ShredProgress? = null,
    val totalReclaimedSessionBytes: Long = 0L,

    // Cache & Junk Sweeper
    val isScanningJunk: Boolean = false,
    val isSweepingJunk: Boolean = false,
    val junkItems: List<JunkItem> = emptyList(),
    val junkScanComplete: Boolean = false,
    val selectedJunkCategories: Set<JunkCategory> = JunkCategory.entries.toSet(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val isLoadingApps: Boolean = false,
    val isAppCacheSheetOpen: Boolean = false,

    // Deep Photo Recovery
    val isScanningRecovery: Boolean = false,
    val recoveryDirsScanned: Int = 0,
    val recoveryCurrentPath: String = "",
    val recoverablePhotos: List<RecoverablePhoto> = emptyList(),
    val selectedRecoveryPaths: Set<String> = emptySet(),
    val recoveryScanComplete: Boolean = false,
    val isRestoringPhotos: Boolean = false,
    val restoreProgress: RestoreProgress? = null,
    val isRecoveryGalleryOpen: Boolean = false,

    val statusBannerMessage: String? = null
) {
    val thumbTotalBytes: Long
        get() = thumbItems.sumOf { it.sizeBytes }

    val filteredJunkItems: List<JunkItem>
        get() = junkItems.filter { it.category in selectedJunkCategories }

    val filteredJunkTotalBytes: Long
        get() = filteredJunkItems.sumOf { it.sizeBytes }

    val totalReclaimableBytes: Long
        get() = thumbTotalBytes + filteredJunkTotalBytes
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val secureShredder = SecureShredder()
    private val scannerEngine = StorageScannerEngine()
    private val recoveryEngine = PhotoRecoveryEngine()

    private val _uiState = MutableStateFlow(ShredUiState())
    val uiState: StateFlow<ShredUiState> = _uiState.asStateFlow()

    private var recoveryJob: Job? = null
    private var persistOpticsJob: Job? = null

    init {
        loadSavedOptics()
        refreshTelemetry()
    }

    private object OpticsKeys {
        val CORNER_RADIUS = floatPreferencesKey("corner_radius")
        val BLUR_RADIUS = floatPreferencesKey("blur_radius")
        val REFRACTION = floatPreferencesKey("refraction")
        val SPECULAR_RIM = floatPreferencesKey("specular_rim")
        val TINT_SCRIM = floatPreferencesKey("tint_scrim")
        val ACCENT_GLOW = floatPreferencesKey("accent_glow")
        val EDGE_FALLOFF = floatPreferencesKey("edge_falloff")
        val LENS_ZOOM = floatPreferencesKey("lens_zoom")
        val REFRACTION_CURVE = floatPreferencesKey("refraction_curve")
        val DISPERSION = floatPreferencesKey("dispersion")
    }

    private fun loadSavedOptics() {
        viewModelScope.launch {
            try {
                val prefs = getApplication<Application>().opticsDataStore.data.first()
                val def = LiquidGlassState.Default
                val restored = LiquidGlassState(
                    cornerRadiusDp = prefs[OpticsKeys.CORNER_RADIUS] ?: def.cornerRadiusDp,
                    blurRadiusDp = prefs[OpticsKeys.BLUR_RADIUS] ?: def.blurRadiusDp,
                    refractionStrength = prefs[OpticsKeys.REFRACTION] ?: def.refractionStrength,
                    specularRimAlpha = prefs[OpticsKeys.SPECULAR_RIM] ?: def.specularRimAlpha,
                    tintScrimAlpha = prefs[OpticsKeys.TINT_SCRIM] ?: def.tintScrimAlpha,
                    accentGlowAlpha = prefs[OpticsKeys.ACCENT_GLOW] ?: def.accentGlowAlpha,
                    edgeFalloff = prefs[OpticsKeys.EDGE_FALLOFF] ?: def.edgeFalloff,
                    lensZoom = prefs[OpticsKeys.LENS_ZOOM] ?: def.lensZoom,
                    refractionCurve = prefs[OpticsKeys.REFRACTION_CURVE] ?: def.refractionCurve,
                    dispersion = prefs[OpticsKeys.DISPERSION] ?: def.dispersion
                )
                _uiState.update { it.copy(glassState = restored) }
            } catch (_: Exception) {
            }
        }
    }

    private fun saveOptics(state: LiquidGlassState) {
        persistOpticsJob?.cancel()
        persistOpticsJob = viewModelScope.launch {
            try {
                getApplication<Application>().opticsDataStore.edit { prefs ->
                    prefs[OpticsKeys.CORNER_RADIUS] = state.cornerRadiusDp
                    prefs[OpticsKeys.BLUR_RADIUS] = state.blurRadiusDp
                    prefs[OpticsKeys.REFRACTION] = state.refractionStrength
                    prefs[OpticsKeys.SPECULAR_RIM] = state.specularRimAlpha
                    prefs[OpticsKeys.TINT_SCRIM] = state.tintScrimAlpha
                    prefs[OpticsKeys.ACCENT_GLOW] = state.accentGlowAlpha
                    prefs[OpticsKeys.EDGE_FALLOFF] = state.edgeFalloff
                    prefs[OpticsKeys.LENS_ZOOM] = state.lensZoom
                    prefs[OpticsKeys.REFRACTION_CURVE] = state.refractionCurve
                    prefs[OpticsKeys.DISPERSION] = state.dispersion
                }
            } catch (_: Exception) {
            }
        }
    }

    fun updateGlassState(newState: LiquidGlassState) {
        _uiState.update { it.copy(glassState = newState) }
        saveOptics(newState)
    }

    fun resetGlassState() {
        val defaults = LiquidGlassState.Default
        _uiState.update {
            it.copy(
                glassState = defaults,
                statusBannerMessage = "Optics Lab parameters reset to optical defaults"
            )
        }
        saveOptics(defaults)
    }

    fun setOpticsLabOpen(open: Boolean) {
        _uiState.update { it.copy(isOpticsLabOpen = open) }
    }

    fun setAboutOpen(open: Boolean) {
        _uiState.update { it.copy(isAboutOpen = open) }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    fun updateStoragePermission(granted: Boolean) {
        val previouslyGranted = _uiState.value.hasStoragePermission
        _uiState.update { it.copy(hasStoragePermission = granted) }
        refreshTelemetry()
        if (granted && !previouslyGranted) {
            runPulseScanAll()
        }
    }

    fun refreshTelemetry() {
        val telemetry = StoragePaths.readStorageTelemetry()
        _uiState.update { it.copy(storageTelemetry = telemetry) }
    }

    fun setMilitaryShredEnabled(enabled: Boolean) {
        _uiState.update { it.copy(militaryShredEnabled = enabled) }
    }

    fun runPulseScanAll() {
        refreshTelemetry()
        scanThumbnails()
        scanJunk()
    }

    fun scanThumbnails() {
        if (_uiState.value.isScanningThumbs || _uiState.value.isShreddingThumbs) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningThumbs = true, shredProgress = null) }
            val items = secureShredder.scanThumbnailAndGalleryCaches()
            _uiState.update {
                it.copy(
                    isScanningThumbs = false,
                    thumbItems = items,
                    thumbScanComplete = true
                )
            }
        }
    }

    fun shredThumbnails() {
        val currentItems = _uiState.value.thumbItems
        if (currentItems.isEmpty() || _uiState.value.isShreddingThumbs) return
        val military = _uiState.value.militaryShredEnabled
        viewModelScope.launch {
            _uiState.update { it.copy(isShreddingThumbs = true) }
            secureShredder.shredFiles(currentItems.map { it.file }, militaryOverwrite = military)
                .catch { e ->
                    _uiState.update {
                        it.copy(
                            isShreddingThumbs = false,
                            statusBannerMessage = "Shredding interrupted: ${e.message ?: "Unknown error"}"
                        )
                    }
                }
                .collect { progress ->
                    _uiState.update { state ->
                        if (progress.isComplete) {
                            state.copy(
                                isShreddingThumbs = false,
                                shredProgress = progress,
                                thumbItems = emptyList(),
                                totalReclaimedSessionBytes = state.totalReclaimedSessionBytes + progress.bytesReclaimed,
                                statusBannerMessage = "${if (military) "Zero-fill shredded" else "Deleted"} ${progress.processedCount} thumbnail artifacts (${formatBytes(progress.bytesReclaimed)})"
                            )
                        } else {
                            state.copy(shredProgress = progress)
                        }
                    }
                }
            refreshTelemetry()
        }
    }

    fun scanJunk() {
        if (_uiState.value.isScanningJunk || _uiState.value.isSweepingJunk) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningJunk = true) }
            val items = scannerEngine.scanJunkAndEmptyDirs()
            _uiState.update {
                it.copy(
                    isScanningJunk = false,
                    junkItems = items,
                    junkScanComplete = true
                )
            }
        }
    }

    fun toggleJunkCategory(category: JunkCategory) {
        _uiState.update { state ->
            val updated = state.selectedJunkCategories.toMutableSet()
            if (!updated.add(category)) {
                updated.remove(category)
            }
            state.copy(selectedJunkCategories = updated)
        }
    }

    fun sweepJunk() {
        val targets = _uiState.value.filteredJunkItems
        if (targets.isEmpty() || _uiState.value.isSweepingJunk) return
        val military = _uiState.value.militaryShredEnabled
        viewModelScope.launch {
            _uiState.update { it.copy(isSweepingJunk = true) }
            scannerEngine.sweepJunk(targets, militaryOverwrite = military, shredder = secureShredder)
                .catch { e ->
                    _uiState.update {
                        it.copy(
                            isSweepingJunk = false,
                            statusBannerMessage = "Sweep error: ${e.message ?: "Unknown"}"
                        )
                    }
                }
                .collect { progress ->
                    if (progress.isComplete) {
                        val remaining = _uiState.value.junkItems.filterNot { it in targets }
                        _uiState.update { state ->
                            state.copy(
                                isSweepingJunk = false,
                                junkItems = remaining,
                                totalReclaimedSessionBytes = state.totalReclaimedSessionBytes + progress.bytesReclaimed,
                                statusBannerMessage = "Swept ${progress.processedCount} junk entries (${formatBytes(progress.bytesReclaimed)})"
                            )
                        }
                        refreshTelemetry()
                    }
                }
        }
    }

    fun openAppCacheManager() {
        _uiState.update { it.copy(isAppCacheSheetOpen = true) }
        if (_uiState.value.installedApps.isEmpty() && !_uiState.value.isLoadingApps) {
            viewModelScope.launch {
                _uiState.update { it.copy(isLoadingApps = true) }
                val apps = scannerEngine.loadInstalledApps(getApplication())
                _uiState.update {
                    it.copy(
                        isLoadingApps = false,
                        installedApps = apps
                    )
                }
            }
        }
    }

    fun closeAppCacheManager() {
        _uiState.update { it.copy(isAppCacheSheetOpen = false) }
    }

    fun startDeepPhotoRecoveryScan() {
        recoveryJob?.cancel()
        recoveryJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanningRecovery = true,
                    recoveryScanComplete = false,
                    recoveryDirsScanned = 0,
                    recoveryCurrentPath = "",
                    recoverablePhotos = emptyList(),
                    selectedRecoveryPaths = emptySet(),
                    restoreProgress = null
                )
            }
            recoveryEngine.scanRecoverablePhotos()
                .catch { e ->
                    _uiState.update {
                        it.copy(
                            isScanningRecovery = false,
                            statusBannerMessage = "Recovery scan error: ${e.message ?: "Access denied"}"
                        )
                    }
                }
                .collect { event ->
                    when (event) {
                        is RecoveryScanEvent.Scanning -> {
                            _uiState.update {
                                it.copy(
                                    recoveryDirsScanned = event.scannedDirectories,
                                    recoveryCurrentPath = event.currentPath,
                                    recoverablePhotos = event.discovered
                                )
                            }
                        }
                        is RecoveryScanEvent.Completed -> {
                            _uiState.update {
                                it.copy(
                                    isScanningRecovery = false,
                                    recoveryScanComplete = true,
                                    recoveryDirsScanned = event.scannedDirectories,
                                    recoverablePhotos = event.discovered,
                                    selectedRecoveryPaths = event.discovered.map { p -> p.path }.toSet(),
                                    statusBannerMessage = if (event.discovered.isNotEmpty()) {
                                        "Carved & located ${event.discovered.size} recoverable photos"
                                    } else {
                                        "Deep carve complete — no hidden or trashed photos found"
                                    }
                                )
                            }
                        }
                    }
                }
        }
    }

    fun openRecoveryGallery() {
        _uiState.update { it.copy(isRecoveryGalleryOpen = true) }
    }

    fun closeRecoveryGallery() {
        _uiState.update { it.copy(isRecoveryGalleryOpen = false) }
    }

    fun togglePhotoSelection(path: String) {
        _uiState.update { state ->
            val next = state.selectedRecoveryPaths.toMutableSet()
            if (!next.add(path)) {
                next.remove(path)
            }
            state.copy(selectedRecoveryPaths = next)
        }
    }

    fun setAllPhotosSelected(selectAll: Boolean) {
        _uiState.update { state ->
            state.copy(
                selectedRecoveryPaths = if (selectAll) {
                    state.recoverablePhotos.map { it.path }.toSet()
                } else {
                    emptySet()
                }
            )
        }
    }

    fun restoreSelectedPhotos() {
        val state = _uiState.value
        val toRestore = state.recoverablePhotos.filter { it.path in state.selectedRecoveryPaths }
        if (toRestore.isEmpty() || state.isRestoringPhotos) return

        viewModelScope.launch {
            _uiState.update { it.copy(isRestoringPhotos = true) }
            recoveryEngine.restorePhotos(getApplication(), toRestore)
                .catch { e ->
                    _uiState.update {
                        it.copy(
                            isRestoringPhotos = false,
                            statusBannerMessage = "Restore failed: ${e.message ?: "Write error"}"
                        )
                    }
                }
                .collect { progress ->
                    _uiState.update { current ->
                        if (progress.isComplete) {
                            current.copy(
                                isRestoringPhotos = false,
                                restoreProgress = progress,
                                statusBannerMessage = "Restored ${progress.restoredCount} photos to Pictures/Shred_Recovered"
                            )
                        } else {
                            current.copy(restoreProgress = progress)
                        }
                    }
                }
        }
    }
}
