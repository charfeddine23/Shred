package com.example.engine

import android.content.ContentResolver
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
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
    val usedBytes: Long = 0L,
    val mountedVolumesCount: Int = 1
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
    MAGIC_CARVED("Magic Bytes Carved"),
    STANDARD_STORAGE("Device Storage")
}

data class RecoverablePhoto(
    val file: File?,
    val contentUri: Uri? = null,
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val format: RecoverableImageFormat,
    val sourceType: RecoverySourceType
) {
    val modelData: Any
        get() = contentUri ?: file ?: path
}

sealed interface RecoveryScanEvent {
    data class Scanning(
        val scannedDirectories: Int,
        val scannedFiles: Int,
        val currentPath: String,
        val discovered: List<RecoverablePhoto>
    ) : RecoveryScanEvent

    data class Completed(
        val scannedDirectories: Int,
        val scannedFiles: Int,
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

    /**
     * Discovers EVERY readable storage root on the device without exception:
     * primary internal storage, secondary SD cards, USB OTG drives, `/storage` mounts,
     * `/mnt` mounts, and app-accessible external/data directories.
     */
    fun allStorageRoots(context: Context? = null): List<File> {
        val candidates = mutableListOf<File>()

        Environment.getExternalStorageDirectory()?.let { candidates.add(it) }
        candidates.add(File("/storage/emulated/0"))
        candidates.add(File("/sdcard"))

        // Query StorageManager volumes (internal, SD card, USB OTG)
        if (context != null) {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            sm?.storageVolumes?.forEach { volume ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    volume.directory?.let { candidates.add(it) }
                } else {
                    try {
                        val method = volume.javaClass.getMethod("getPathFile")
                        (method.invoke(volume) as? File)?.let { candidates.add(it) }
                    } catch (_: Exception) {
                    }
                }
            }
            context.getExternalFilesDirs(null)?.filterNotNull()?.forEach { extDir ->
                // Walk up from /Android/data/<pkg>/files if readable
                extDir.parentFile?.parentFile?.parentFile?.parentFile?.let { candidates.add(it) }
                candidates.add(extDir)
            }
            context.externalCacheDirs?.filterNotNull()?.forEach { candidates.add(it) }
        }

        // Enumerate /storage/* (SD cards, USB drives, multi-user emulated) and /mnt/*
        listOf(File("/storage"), File("/mnt")).forEach { mountParent ->
            try {
                mountParent.listFiles()?.forEach { child ->
                    val lower = child.name.lowercase(Locale.US)
                    if (child.isDirectory && lower != "self") {
                        if (lower == "emulated") {
                            child.listFiles()?.forEach { userRoot ->
                                if (userRoot.isDirectory) candidates.add(userRoot)
                            }
                        } else {
                            candidates.add(child)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        // Deduplicate by canonical path while keeping every readable root
        val seenCanonical = HashSet<String>()
        val result = mutableListOf<File>()
        for (dir in candidates) {
            try {
                if (dir.exists() && dir.isDirectory && dir.canRead()) {
                    val canonical = dir.canonicalPath
                    if (seenCanonical.add(canonical)) {
                        result.add(dir)
                    }
                }
            } catch (_: Exception) {
            }
        }
        return result
    }

    fun recoveredOutputDir(): File {
        val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            ?: File(primaryExternalRoot(), "Pictures")
        return File(picturesDir, "Shred_Recovered")
    }

    fun readStorageTelemetry(context: Context? = null): DeviceStorageTelemetry {
        val roots = allStorageRoots(context).ifEmpty { listOf(primaryExternalRoot()) }
        var total = 0L
        var avail = 0L
        var counted = 0
        for (root in roots) {
            try {
                val stat = StatFs(root.path)
                total += stat.totalBytes
                avail += stat.availableBytes
                counted++
            } catch (_: Exception) {
            }
        }
        if (total == 0L) {
            return try {
                val stat = StatFs(Environment.getDataDirectory().path)
                val t = stat.totalBytes
                val a = stat.availableBytes
                DeviceStorageTelemetry(t, a, (t - a).coerceAtLeast(0L), 1)
            } catch (_: Exception) {
                DeviceStorageTelemetry()
            }
        }
        val used = (total - avail).coerceAtLeast(0L)
        return DeviceStorageTelemetry(
            totalBytes = total,
            availableBytes = avail,
            usedBytes = used,
            mountedVolumesCount = counted.coerceAtLeast(1)
        )
    }
}

/**
 * Helper to walk any user-granted SAF DocumentTree URI (such as Android/data, Android/obb,
 * or external SD cards on Android 11+) using fast DocumentsContract cursor queries.
 */
internal data class SafDocumentEntry(
    val treeUri: Uri,
    val documentUri: Uri,
    val name: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val mimeType: String
)

internal suspend fun walkSafTree(
    resolver: ContentResolver,
    treeUri: Uri,
    onFile: suspend (SafDocumentEntry) -> Unit
) {
    val rootDocId = try {
        DocumentsContract.getTreeDocumentId(treeUri)
    } catch (_: Exception) {
        return
    }
    val stack = ArrayDeque<String>()
    val visitedIds = HashSet<String>()
    stack.add(rootDocId)

    val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED
    )

    while (stack.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        val parentId = stack.removeFirst()
        if (!visitedIds.add(parentId)) continue
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        try {
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "unknown" else "unknown"
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        stack.add(docId)
                    } else {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        onFile(
                            SafDocumentEntry(
                                treeUri = treeUri,
                                documentUri = docUri,
                                name = name,
                                sizeBytes = size,
                                lastModified = mod,
                                mimeType = mime
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }
    }
}

/**
 * Recursively scans ALL storage volumes at unlimited depth (cycle-guarded via canonical paths)
 * for `.thumbnails`, `.thumbdata*`, and gallery cache directories, and supports Military Shredding
 * (full `0x00` overwrite + `channel.force(true)` + random rename + delete).
 */
class SecureShredder(
    private val rootsProvider: () -> List<File> = { StoragePaths.allStorageRoots() }
) {

    private val random = SecureRandom()
    private val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"

    suspend fun scanThumbnailAndGalleryCaches(): List<ShreddableItem> = withContext(Dispatchers.IO) {
        val roots = rootsProvider()
        val found = mutableListOf<ShreddableItem>()
        val seenFilePaths = HashSet<String>()
        val visitedDirs = HashSet<String>()

        suspend fun walk(dir: File, inThumbnailZone: Boolean) {
            currentCoroutineContext().ensureActive()
            if (!dir.isDirectory) return
            val canonicalDir = try {
                dir.canonicalPath
            } catch (_: Exception) {
                dir.absolutePath
            }
            if (!visitedDirs.add(canonicalDir)) return

            val dirName = dir.name.lowercase(Locale.US)
            val isThumbFolder = inThumbnailZone ||
                dirName == ".thumbnails" ||
                dirName == ".thumbcache" ||
                dirName == "thumbnails" ||
                dirName == "thumb" ||
                dirName == "thumbs" ||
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
                    walk(child, isThumbFolder)
                } else if (child.isFile) {
                    val isThumbData = childNameLower.startsWith(".thumbdata") ||
                        childNameLower.contains("thumbdata")
                    if (isThumbFolder || isThumbData) {
                        val abs = child.absolutePath
                        if (seenFilePaths.add(abs)) {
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

        for (root in roots) {
            walk(root, inThumbnailZone = false)
        }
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
 * Scans EVERY directory across ALL mounted storage roots (unlimited depth, zero folder exclusions)
 * for `.tmp`, `.log`, `.cache`, empty directories, and obsolete `.apk` files, plus installed apps.
 */
class StorageScannerEngine(
    private val rootsProvider: () -> List<File> = { StoragePaths.allStorageRoots() }
) {

    suspend fun scanJunkAndEmptyDirs(): List<JunkItem> = withContext(Dispatchers.IO) {
        val roots = rootsProvider()
        val items = mutableListOf<JunkItem>()
        val seenFiles = HashSet<String>()
        val visitedDirs = HashSet<String>()

        suspend fun walk(dir: File, isRootLevel: Boolean) {
            currentCoroutineContext().ensureActive()
            if (!dir.isDirectory) return
            val canonicalDir = try {
                dir.canonicalPath
            } catch (_: Exception) {
                dir.absolutePath
            }
            if (!visitedDirs.add(canonicalDir)) return

            val children = try {
                dir.listFiles()
            } catch (_: SecurityException) {
                null
            } ?: return

            if (children.isEmpty() && !isRootLevel && !isTopLevelSystemFolder(dir)) {
                if (seenFiles.add(dir.absolutePath)) {
                    items.add(
                        JunkItem(
                            file = dir,
                            name = dir.name,
                            path = dir.absolutePath,
                            sizeBytes = 0L,
                            category = JunkCategory.EMPTY_DIR
                        )
                    )
                }
                return
            }

            for (child in children) {
                currentCoroutineContext().ensureActive()
                if (child.isDirectory) {
                    walk(child, isRootLevel = false)
                } else if (child.isFile) {
                    val lower = child.name.lowercase(Locale.US)
                    val category = when {
                        lower.endsWith(".tmp") || lower.endsWith(".temp") -> JunkCategory.TEMP
                        lower.endsWith(".log") -> JunkCategory.LOG
                        lower.endsWith(".cache") -> JunkCategory.CACHE
                        lower.endsWith(".apk") -> JunkCategory.OBSOLETE_APK
                        else -> null
                    }
                    if (category != null && seenFiles.add(child.absolutePath)) {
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

        for (root in roots) {
            walk(root, isRootLevel = true)
        }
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

        apps.map { appInfo ->
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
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

    private fun isTopLevelSystemFolder(dir: File): Boolean {
        val lower = dir.name.lowercase(Locale.US)
        return lower in setOf(
            "android", "data", "obb", "dcim", "pictures", "download",
            "downloads", "documents", "movies", "music", "alarms",
            "notifications", "ringtones", "podcasts"
        )
    }
}

/**
 * Exhaustive Deep Photo Recovery engine:
 * - Walks EVERY readable storage root and granted SAF Document Tree without depth limits or folder exclusions
 * - Inspects EVERY file on the phone (>= 12 bytes) using Magic Bytes Carving
 *   (`FF D8 FF` JPEG, `89 50 4E 47` PNG, `52 49 46 46 ... WEBP` WEBP)
 * - Classifies findings into System Trash, App Cache, Magic Bytes Carved, and Device Storage
 * - Supports batch restore to `/Pictures/Shred_Recovered`.
 */
class PhotoRecoveryEngine(
    private val rootsProvider: () -> List<File> = { StoragePaths.allStorageRoots() },
    private val outputDirProvider: () -> File = { StoragePaths.recoveredOutputDir() }
) {

    companion object {
        const val MIN_HEADER_BYTES = 12L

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

    fun scanRecoverablePhotos(
        context: Context? = null,
        safTreeUris: List<Uri> = emptyList()
    ): Flow<RecoveryScanEvent> = flow {
        val roots = rootsProvider()
        val discovered = mutableListOf<RecoverablePhoto>()
        val seenPaths = HashSet<String>()
        val visitedDirs = HashSet<String>()
        val headerBuffer = ByteArray(16)
        var dirsScanned = 0
        var filesScanned = 0

        suspend fun walk(dir: File, inTrash: Boolean, inAppCache: Boolean) {
            currentCoroutineContext().ensureActive()
            if (!dir.isDirectory) return
            val canonicalDir = try {
                dir.canonicalPath
            } catch (_: Exception) {
                dir.absolutePath
            }
            if (!visitedDirs.add(canonicalDir)) return

            val dirName = dir.name.lowercase(Locale.US)
            dirsScanned++
            val nowInTrash = inTrash ||
                dirName == ".trash" ||
                dirName.startsWith(".trash") ||
                dirName == ".recycle" ||
                dirName == "recycle" ||
                dirName == ".bin"

            val nowInCache = inAppCache ||
                dirName == ".thumbnails" ||
                dirName == ".thumbcache" ||
                dirName == ".shared" ||
                dirName == "cache" ||
                dirName == "image_manager_disk_cache" ||
                dirName.startsWith(".")

            if (dirsScanned % 10 == 0) {
                emit(
                    RecoveryScanEvent.Scanning(
                        scannedDirectories = dirsScanned,
                        scannedFiles = filesScanned,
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
                    walk(child, nowInTrash, nowInCache)
                } else if (child.isFile) {
                    filesScanned++
                    val fileSize = child.length()
                    if (fileSize < MIN_HEADER_BYTES) continue

                    val detectedFormat = inspectMagicBytes(child, headerBuffer)
                    if (detectedFormat != null) {
                        val absPath = child.absolutePath
                        if (seenPaths.add(absPath)) {
                            val nameLower = child.name.lowercase(Locale.US)
                            val isTrashedFile = nowInTrash || nameLower.startsWith(".trashed-")
                            val hasStandardImageExt = nameLower.endsWith(".jpg") ||
                                nameLower.endsWith(".jpeg") ||
                                nameLower.endsWith(".png") ||
                                nameLower.endsWith(".webp")

                            val sourceType = when {
                                isTrashedFile -> RecoverySourceType.SYSTEM_TRASH
                                !hasStandardImageExt || child.name.startsWith(".") -> RecoverySourceType.MAGIC_CARVED
                                nowInCache -> RecoverySourceType.APP_CACHE
                                else -> RecoverySourceType.STANDARD_STORAGE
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

                    if (filesScanned % 150 == 0) {
                        emit(
                            RecoveryScanEvent.Scanning(
                                scannedDirectories = dirsScanned,
                                scannedFiles = filesScanned,
                                currentPath = child.absolutePath,
                                discovered = discovered.toList()
                            )
                        )
                    }
                }
            }
        }

        for (root in roots) {
            walk(root, inTrash = false, inAppCache = false)
        }

        // Also scan any user-granted SAF document trees (e.g. Android/data, Android/obb, SD cards)
        if (context != null && safTreeUris.isNotEmpty()) {
            val resolver = context.contentResolver
            for (treeUri in safTreeUris) {
                currentCoroutineContext().ensureActive()
                walkSafTree(resolver, treeUri) { entry ->
                    filesScanned++
                    if (entry.sizeBytes >= MIN_HEADER_BYTES || entry.sizeBytes == 0L) {
                        val format = inspectUriMagicBytes(resolver, entry.documentUri, headerBuffer)
                        if (format != null) {
                            val key = entry.documentUri.toString()
                            if (seenPaths.add(key)) {
                                val nameLower = entry.name.lowercase(Locale.US)
                                val hasStdExt = nameLower.endsWith(".jpg") ||
                                    nameLower.endsWith(".jpeg") ||
                                    nameLower.endsWith(".png") ||
                                    nameLower.endsWith(".webp")
                                val sourceType = when {
                                    nameLower.startsWith(".trashed-") -> RecoverySourceType.SYSTEM_TRASH
                                    !hasStdExt || entry.name.startsWith(".") -> RecoverySourceType.MAGIC_CARVED
                                    else -> RecoverySourceType.APP_CACHE
                                }
                                discovered.add(
                                    RecoverablePhoto(
                                        file = null,
                                        contentUri = entry.documentUri,
                                        name = entry.name,
                                        path = key,
                                        sizeBytes = entry.sizeBytes,
                                        lastModified = entry.lastModified,
                                        format = format,
                                        sourceType = sourceType
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        val sorted = discovered.sortedByDescending { it.lastModified }
        emit(RecoveryScanEvent.Completed(dirsScanned, filesScanned, sorted))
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
        val resolver = context.contentResolver

        for (photo in photos) {
            currentCoroutineContext().ensureActive()
            val cleanBase = photo.name
                .removePrefix(".")
                .substringBeforeLast('.')
                .replace(Regex("[^A-Za-z0-9_-]"), "_")
                .take(28)
                .ifBlank { "carved" }
            val destName = "shred_${cleanBase}_${System.currentTimeMillis()}_${restored}.${photo.format.extension}"
            val destFile = File(outputDir, destName)

            try {
                if (photo.file != null && photo.file.exists() && photo.file.canRead()) {
                    FileInputStream(photo.file).use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output, bufferSize = 32 * 1024)
                        }
                    }
                    restoredPaths.add(destFile.absolutePath)
                } else if (photo.contentUri != null) {
                    resolver.openInputStream(photo.contentUri)?.use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output, bufferSize = 32 * 1024)
                        }
                    }
                    if (destFile.exists()) {
                        restoredPaths.add(destFile.absolutePath)
                    }
                }
            } catch (_: Exception) {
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

    private fun inspectUriMagicBytes(
        resolver: ContentResolver,
        uri: Uri,
        buffer: ByteArray
    ): RecoverableImageFormat? {
        return try {
            resolver.openInputStream(uri)?.use { input ->
                val read = input.read(buffer, 0, 12)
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
