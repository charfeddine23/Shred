package com.example.engine

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.SecureRandom
import java.util.Locale

data class DeviceStorageTelemetry(
    val totalBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val usedBytes: Long = 0L
) {
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
}

data class ShreddableItem(
    val file: File,
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val category: String
)

enum class JunkCategory(val label: String) {
    TEMP("Temp Files"),
    LOG("Log Files"),
    CACHE("Cache Bloat"),
    OBSOLETE_APK("Obsolete APKs"),
    EMPTY_DIR("Empty Folders")
}

data class JunkItem(
    val file: File,
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val category: JunkCategory
)

data class ShredProgress(
    val processedCount: Int,
    val totalCount: Int,
    val bytesReclaimed: Long,
    val currentFileName: String,
    val isComplete: Boolean
)

data class InstalledAppInfo(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val isSystemApp: Boolean,
    val icon: Drawable?
)

enum class RecoverableImageFormat(val extension: String, val mimeType: String) {
    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
    WEBP("webp", "image/webp")
}

enum class RecoverySourceType(val label: String) {
    SYSTEM_TRASH("System Trash"),
    APP_CACHE("App Cache"),
    MAGIC_CARVED("Magic Bytes Carved")
}

data class RecoverablePhoto(
    val file: File,
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val format: RecoverableImageFormat,
    val sourceType: RecoverySourceType
)

sealed interface RecoveryScanEvent {
    data class Scanning(
        val scannedDirectories: Int,
        val currentPath: String,
        val discovered: List<RecoverablePhoto>
    ) : RecoveryScanEvent

    data class Completed(
        val scannedDirectories: Int,
        val discovered: List<RecoverablePhoto>
    ) : RecoveryScanEvent
}

data class RestoreProgress(
    val restoredCount: Int,
    val totalCount: Int,
    val destinationDir: String,
    val isComplete: Boolean
)

object StoragePaths {
    fun primaryExternalRoot(): File {
        val envRoot = Environment.getExternalStorageDirectory()
        return if (envRoot != null && envRoot.exists()) {
            envRoot
        } else {
            File("/storage/emulated/0")
        }
    }

    fun recoveredOutputDir(): File {
        val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            ?: File(primaryExternalRoot(), "Pictures")
        return File(picturesDir, "Shred_Recovered")
    }

    fun readStorageTelemetry(root: File = primaryExternalRoot()): DeviceStorageTelemetry {
        return try {
            val target = if (root.exists()) root else Environment.getDataDirectory()
            val stat = StatFs(target.path)
            val total = stat.totalBytes
            val avail = stat.availableBytes
            val used = (total - avail).coerceAtLeast(0L)
            DeviceStorageTelemetry(totalBytes = total, availableBytes = avail, usedBytes = used)
        } catch (_: Exception) {
            DeviceStorageTelemetry()
        }
    }
}

/**
 * Scans `/storage/emulated/0` for `.thumbnails`, `.thumbdata*`, and gallery cache directories,
 * and supports Military Shredding (full zero-fill `0x00` overwrite + `channel.force(true)` +
 * random rename + deletion).
 */
class SecureShredder(
    private val rootProvider: () -> File = { StoragePaths.primaryExternalRoot() }
) {
    private val random = SecureRandom()
    private val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"

    suspend fun scanThumbnailAndGalleryCaches(): List<ShreddableItem> = withContext(Dispatchers.IO) {
        val root = rootProvider()
        if (!root.exists() || !root.canRead()) return@withContext emptyList()

        val found = mutableListOf<ShreddableItem>()
        val seenPaths = HashSet<String>()

        suspend fun walk(dir: File, inThumbnailZone: Boolean, depth: Int) {
            currentCoroutineContext().ensureActive()
            if (depth > 10 || !dir.isDirectory) return
            val dirName = dir.name.lowercase(Locale.US)
            if (dirName == "shred_recovered") return

            val isThumbFolder = inThumbnailZone ||
                dirName == ".thumbnails" ||
                dirName == ".thumbcache" ||
                dirName == "thumbnails" ||
                dirName == "image_manager_disk_cache" ||
                dirName == "picasso-cache"

            val children = try {
                dir.listFiles()
            } catch (_: SecurityException) {
                null
            } ?: return

            for (child in children) {
                currentCoroutineContext().ensureActive()
                val childNameLower = child.name.lowercase(Locale.US)
                if (child.isDirectory) {
                    walk(child, isThumbFolder, depth + 1)
                } else if (child.isFile) {
                    val isThumbData = childNameLower.startsWith(".thumbdata") ||
                        childNameLower.contains("thumbdata")
                    if (isThumbFolder || isThumbData) {
                        val abs = child.absolutePath
                        if (seenPaths.add(abs)) {
                            found.add(
                                ShreddableItem(
                                    file = child,
                                    name = child.name,
                                    path = abs,
                                    sizeBytes = child.length().coerceAtLeast(0L),
                                    category = if (isThumbData) "Thumbdata Index" else "Thumbnail Cache"
                                )
                            )
                        }
                    }
                }
            }
        }

        walk(root, inThumbnailZone = false, depth = 0)
        found.sortedByDescending { it.sizeBytes }
    }

    fun shredFiles(
        files: List<File>,
        militaryOverwrite: Boolean
    ): Flow<ShredProgress> = flow {
        val total = files.size
        var processed = 0
        var reclaimed = 0L
        val zeroBuffer = if (militaryOverwrite) ByteArray(64 * 1024) { 0x00 } else null

        for (target in files) {
            currentCoroutineContext().ensureActive()
            val fileSize = if (target.exists() && target.isFile) target.length().coerceAtLeast(0L) else 0L
            val deleted = if (militaryOverwrite && target.isFile) {
                militaryZeroFillAndDelete(target, zeroBuffer!!)
            } else {
                safeDelete(target)
            }
            if (deleted) {
                reclaimed += fileSize
                cleanupEmptyParentThumbnailDir(target.parentFile)
            }
            processed++
            emit(
                ShredProgress(
                    processedCount = processed,
                    totalCount = total,
                    bytesReclaimed = reclaimed,
                    currentFileName = target.name,
                    isComplete = processed >= total
                )
            )
        }
        if (total == 0) {
            emit(ShredProgress(0, 0, 0L, "", isComplete = true))
        }
    }.flowOn(Dispatchers.IO)

    fun militaryZeroFillAndDelete(file: File, zeroBuffer: ByteArray = ByteArray(64 * 1024) { 0x00 }): Boolean {
        if (!file.exists()) return false
        if (file.isDirectory) return file.delete()

        try {
            RandomAccessFile(file, "rw").use { raf ->
                val length = raf.length()
                raf.seek(0L)
                var remaining = length
                while (remaining > 0L) {
                    val toWrite = minOf(remaining, zeroBuffer.size.toLong()).toInt()
                    raf.write(zeroBuffer, 0, toWrite)
                    remaining -= toWrite
                }
                raf.channel.force(true)
            }
        } catch (_: Exception) {
            // Fall through to rename/delete if file was locked or read-only
        }

        val parent = file.parentFile
        val scrambled = if (parent != null) {
            val randomName = buildRandomName(16)
            val candidate = File(parent, randomName)
            if (file.renameTo(candidate)) candidate else file
        } else {
            file
        }
        return try {
            scrambled.delete()
        } catch (_: Exception) {
            false
        }
    }

    private fun safeDelete(file: File): Boolean {
        return try {
            file.delete()
        } catch (_: Exception) {
            false
        }
    }

    private fun cleanupEmptyParentThumbnailDir(dir: File?) {
        if (dir == null || !dir.isDirectory) return
        val name = dir.name.lowercase(Locale.US)
        if (name == ".thumbnails" || name == ".thumbcache") {
            val entries = dir.listFiles()
            if (entries != null && entries.isEmpty()) {
                try {
                    dir.delete()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun buildRandomName(length: Int): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(alphabet[random.nextInt(alphabet.length)])
        }
        return sb.toString()
    }
}

/**
 * Scans `.tmp`, `.log`, `.cache`, empty directories, and obsolete `.apk` installers,
 * and enumerates installed applications for one-tap system App Info cache management.
 */
class StorageScannerEngine(
    private val rootProvider: () -> File = { StoragePaths.primaryExternalRoot() }
) {
    suspend fun scanJunkAndEmptyDirs(): List<JunkItem> = withContext(Dispatchers.IO) {
        val root = rootProvider()
        if (!root.exists() || !root.canRead()) return@withContext emptyList()

        val items = mutableListOf<JunkItem>()

        suspend fun walk(dir: File, depth: Int) {
            currentCoroutineContext().ensureActive()
            if (depth > 10 || !dir.isDirectory) return
            val dirName = dir.name.lowercase(Locale.US)
            if (dirName == "shred_recovered" || dirName == ".thumbnails") return

            val children = try {
                dir.listFiles()
            } catch (_: SecurityException) {
                null
            } ?: return

            if (children.isEmpty() && depth > 0 && !isProtectedDirectory(dir)) {
                items.add(
                    JunkItem(
                        file = dir,
                        name = dir.name,
                        path = dir.absolutePath,
                        sizeBytes = 0L,
                        category = JunkCategory.EMPTY_DIR
                    )
                )
                return
            }

            for (child in children) {
                currentCoroutineContext().ensureActive()
                if (child.isDirectory) {
                    walk(child, depth + 1)
                } else if (child.isFile) {
                    val lower = child.name.lowercase(Locale.US)
                    val category = when {
                        lower.endsWith(".tmp") || lower.endsWith(".temp") -> JunkCategory.TEMP
                        lower.endsWith(".log") -> JunkCategory.LOG
                        lower.endsWith(".cache") -> JunkCategory.CACHE
                        lower.endsWith(".apk") -> JunkCategory.OBSOLETE_APK
                        else -> null
                    }
                    if (category != null) {
                        items.add(
                            JunkItem(
                                file = child,
                                name = child.name,
                                path = child.absolutePath,
                                sizeBytes = child.length().coerceAtLeast(0L),
                                category = category
                            )
                        )
                    }
                }
            }
        }

        walk(root, 0)
        items.sortedByDescending { it.sizeBytes }
    }

    fun sweepJunk(
        items: List<JunkItem>,
        militaryOverwrite: Boolean,
        shredder: SecureShredder
    ): Flow<ShredProgress> = shredder.shredFiles(
        files = items.map { it.file },
        militaryOverwrite = militaryOverwrite
    )

    suspend fun loadInstalledApps(context: Context): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val flags = PackageManager.GET_META_DATA
        val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(flags)
        }

        apps.mapNotNull { appInfo ->
            val launchIntent = pm.getLaunchIntentForPackage(appInfo.packageName)
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (isSystem && launchIntent == null) return@mapNotNull null

            val label = try {
                pm.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                appInfo.packageName
            }
            val version = try {
                val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(appInfo.packageName, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(appInfo.packageName, 0)
                }
                pkgInfo.versionName ?: "1.0"
            } catch (_: Exception) {
                "1.0"
            }
            val icon = try {
                pm.getApplicationIcon(appInfo)
            } catch (_: Exception) {
                null
            }

            InstalledAppInfo(
                appName = label,
                packageName = appInfo.packageName,
                versionName = version,
                isSystemApp = isSystem,
                icon = icon
            )
        }.sortedWith(compareBy<InstalledAppInfo> { it.isSystemApp }.thenBy { it.appName.lowercase(Locale.US) })
    }

    private fun isProtectedDirectory(dir: File): Boolean {
        val lower = dir.name.lowercase(Locale.US)
        return lower in setOf(
            "android", "data", "obb", "dcim", "pictures", "download",
            "downloads", "documents", "movies", "music", "alarms",
            "notifications", "ringtones", "podcasts"
        )
    }
}

/**
 * Asynchronous Deep Photo Recovery engine:
 * - Scans hidden system trash (`.Trash`, `.trashed-*`, `.recycle`) and app caches
 * - Performs Magic Bytes Carving (`FF D8 FF` JPEG, `89 50 4E 47` PNG, `52 49 46 46` WEBP)
 *   on extensionless/hidden files larger than 15KB
 * - Supports batch restore to `/Pictures/Shred_Recovered` with MediaScanner registration.
 */
class PhotoRecoveryEngine(
    private val rootProvider: () -> File = { StoragePaths.primaryExternalRoot() },
    private val outputDirProvider: () -> File = { StoragePaths.recoveredOutputDir() }
) {
    companion object {
        const val MIN_CARVE_SIZE_BYTES = 15L * 1024L

        fun detectMagicBytesFormat(header: ByteArray, length: Int): RecoverableImageFormat? {
            if (length >= 3 &&
                header[0] == 0xFF.toByte() &&
                header[1] == 0xD8.toByte() &&
                header[2] == 0xFF.toByte()
            ) {
                return RecoverableImageFormat.JPEG
            }
            if (length >= 4 &&
                header[0] == 0x89.toByte() &&
                header[1] == 0x50.toByte() &&
                header[2] == 0x4E.toByte() &&
                header[3] == 0x47.toByte()
            ) {
                return RecoverableImageFormat.PNG
            }
            if (length >= 12 &&
                header[0] == 0x52.toByte() &&
                header[1] == 0x49.toByte() &&
                header[2] == 0x46.toByte() &&
                header[3] == 0x46.toByte() &&
                header[8] == 0x57.toByte() &&
                header[9] == 0x45.toByte() &&
                header[10] == 0x42.toByte() &&
                header[11] == 0x50.toByte()
            ) {
                return RecoverableImageFormat.WEBP
            }
            return null
        }
    }

    fun scanRecoverablePhotos(): Flow<RecoveryScanEvent> = flow {
        val root = rootProvider()
        if (!root.exists() || !root.canRead()) {
            emit(RecoveryScanEvent.Completed(0, emptyList()))
            return@flow
        }

        val discovered = mutableListOf<RecoverablePhoto>()
        val seenPaths = HashSet<String>()
        val headerBuffer = ByteArray(16)
        var dirsScanned = 0

        suspend fun walk(dir: File, inTrash: Boolean, inAppCache: Boolean, depth: Int) {
            currentCoroutineContext().ensureActive()
            if (depth > 9 || !dir.isDirectory) return

            val dirName = dir.name.lowercase(Locale.US)
            if (dirName == "shred_recovered") return

            dirsScanned++
            val nowInTrash = inTrash ||
                dirName == ".trash" ||
                dirName.startsWith(".trash") ||
                dirName == ".recycle" ||
                dirName == "recycle" ||
                dirName == ".bin"

            val nowInCache = inAppCache ||
                dirName == ".thumbnails" ||
                dirName == ".shared" ||
                dirName == "cache" ||
                dirName == "image_manager_disk_cache" ||
                dirName.startsWith(".")

            if (dirsScanned % 12 == 0) {
                emit(
                    RecoveryScanEvent.Scanning(
                        scannedDirectories = dirsScanned,
                        currentPath = dir.absolutePath,
                        discovered = discovered.toList()
                    )
                )
            }

            val children = try {
                dir.listFiles()
            } catch (_: SecurityException) {
                null
            } ?: return

            for (child in children) {
                currentCoroutineContext().ensureActive()
                if (child.isDirectory) {
                    walk(child, nowInTrash, nowInCache, depth + 1)
                } else if (child.isFile) {
                    val fileSize = child.length()
                    if (fileSize <= MIN_CARVE_SIZE_BYTES) continue

                    val nameLower = child.name.lowercase(Locale.US)
                    val isTrashedFile = nowInTrash || nameLower.startsWith(".trashed-")
                    val hasExtension = child.name.substringAfterLast('.', "")
                        .takeIf { it.isNotEmpty() && child.name.contains('.') } != null
                    val isHiddenOrExtensionless = !hasExtension ||
                        child.name.startsWith(".") ||
                        nameLower.endsWith(".tmp") ||
                        nameLower.endsWith(".bin") ||
                        nameLower.endsWith(".dat") ||
                        nameLower.endsWith(".0")

                    if (isTrashedFile || nowInCache || isHiddenOrExtensionless) {
                        val detectedFormat = inspectMagicBytes(child, headerBuffer)
                        if (detectedFormat != null) {
                            val absPath = child.absolutePath
                            if (seenPaths.add(absPath)) {
                                val sourceType = when {
                                    isTrashedFile -> RecoverySourceType.SYSTEM_TRASH
                                    !hasExtension || child.name.startsWith(".") -> RecoverySourceType.MAGIC_CARVED
                                    else -> RecoverySourceType.APP_CACHE
                                }
                                discovered.add(
                                    RecoverablePhoto(
                                        file = child,
                                        name = child.name,
                                        path = absPath,
                                        sizeBytes = fileSize,
                                        lastModified = child.lastModified(),
                                        format = detectedFormat,
                                        sourceType = sourceType
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        walk(root, inTrash = false, inAppCache = false, depth = 0)
        val sorted = discovered.sortedByDescending { it.lastModified }
        emit(RecoveryScanEvent.Completed(dirsScanned, sorted))
    }.flowOn(Dispatchers.IO)

    fun restorePhotos(
        context: Context,
        photos: List<RecoverablePhoto>
    ): Flow<RestoreProgress> = flow {
        val outputDir = outputDirProvider()
        if (!outputDir.exists()) {
            outputDir.mkdirs()
        }

        val total = photos.size
        var restored = 0
        val restoredPaths = mutableListOf<String>()

        for (photo in photos) {
            currentCoroutineContext().ensureActive()
            if (photo.file.exists() && photo.file.canRead()) {
                val cleanBase = photo.name
                    .removePrefix(".")
                    .substringBeforeLast('.')
                    .replace(Regex("[^A-Za-z0-9_-]"), "_")
                    .take(28)
                    .ifBlank { "carved" }
                val destName = "shred_${cleanBase}_${System.currentTimeMillis()}_${restored}.${photo.format.extension}"
                val destFile = File(outputDir, destName)

                try {
                    FileInputStream(photo.file).use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output, bufferSize = 32 * 1024)
                        }
                    }
                    restoredPaths.add(destFile.absolutePath)
                } catch (_: Exception) {
                }
            }
            restored++
            emit(
                RestoreProgress(
                    restoredCount = restored,
                    totalCount = total,
                    destinationDir = outputDir.absolutePath,
                    isComplete = restored >= total
                )
            )
        }

        if (restoredPaths.isNotEmpty()) {
            MediaScannerConnection.scanFile(
                context.applicationContext,
                restoredPaths.toTypedArray(),
                null,
                null
            )
        }
        if (total == 0) {
            emit(RestoreProgress(0, 0, outputDir.absolutePath, isComplete = true))
        }
    }.flowOn(Dispatchers.IO)

    private fun inspectMagicBytes(file: File, buffer: ByteArray): RecoverableImageFormat? {
        return try {
            FileInputStream(file).use { fis ->
                val read = fis.read(buffer, 0, 12)
                detectMagicBytesFormat(buffer, read)
            }
        } catch (_: Exception) {
            null
        }
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unitIdx = 0
    while (value >= 1024.0 && unitIdx < units.lastIndex) {
        value /= 1024.0
        unitIdx++
    }
    return if (unitIdx == 0) {
        "${bytes} B"
    } else {
        String.format(Locale.US, "%.1f %s", value, units[unitIdx])
    }
}
