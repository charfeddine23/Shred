package com.example

import com.example.engine.JunkCategory
import com.example.engine.PhotoRecoveryEngine
import com.example.engine.RecoverableImageFormat
import com.example.engine.RecoveryScanEvent
import com.example.engine.RecoverySourceType
import com.example.engine.SecureShredder
import com.example.engine.StorageScannerEngine
import com.example.ui.glass.LiquidGlassState
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class ExampleUnitTest {

    @Test
    fun `liquid glass defaults match optical tuning specification`() {
        val def = LiquidGlassState.Default
        assertEquals(24f, def.cornerRadiusDp, 0.001f)
        assertEquals(18f, def.blurRadiusDp, 0.001f)
        assertEquals(0.45f, def.refractionStrength, 0.001f)
        assertEquals(0.75f, def.specularRimAlpha, 0.001f)
        assertEquals(0.42f, def.tintScrimAlpha, 0.001f)
        assertEquals(0.35f, def.accentGlowAlpha, 0.001f)
        assertEquals(0.28f, def.edgeFalloff, 0.001f)
        assertEquals(1.04f, def.lensZoom, 0.001f)
        assertEquals(2.2f, def.refractionCurve, 0.001f)
        assertEquals(0.08f, def.dispersion, 0.001f)
    }

    @Test
    fun `secure shredder scans unlimited depth and zero-fills thumbnail artifacts`() = runBlocking {
        val root = createTempDirectory("shred_test_root").toFile()
        try {
            // 13 levels deep to verify no arbitrary depth cap
            var deepDir = root
            repeat(13) { i ->
                deepDir = File(deepDir, "lvl_$i")
            }
            val thumbsDir = File(deepDir, ".thumbnails").apply { mkdirs() }
            val thumbFile = File(thumbsDir, ".thumbdata4--12345")
            thumbFile.writeBytes(ByteArray(4096) { 0x5A })

            val shredder = SecureShredder(rootsProvider = { listOf(root) })
            val scanned = shredder.scanThumbnailAndGalleryCaches()
            assertEquals(1, scanned.size)
            assertEquals(".thumbdata4--12345", scanned.first().name)

            val events = shredder.shredFiles(scanned.map { it.file }, militaryOverwrite = true).toList()
            assertTrue(events.last().isComplete)
            assertEquals(4096L, events.last().bytesReclaimed)
            assertFalse(thumbFile.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `storage scanner categorizes tmp log cache apk and empty dirs without folder skips`() = runBlocking {
        val root = createTempDirectory("scanner_test_root").toFile()
        try {
            File(root, "debug.log").writeText("trace")
            File(root, "temp.tmp").writeText("tmp")
            File(root, "cache.cache").writeText("cache")
            File(root, "old.apk").writeBytes(ByteArray(512))
            File(root, "unused_empty").mkdirs()

            val scanner = StorageScannerEngine(rootsProvider = { listOf(root) })
            val items = scanner.scanJunkAndEmptyDirs()
            val categories = items.map { it.category }.toSet()

            assertTrue(JunkCategory.LOG in categories)
            assertTrue(JunkCategory.TEMP in categories)
            assertTrue(JunkCategory.CACHE in categories)
            assertTrue(JunkCategory.OBSOLETE_APK in categories)
            assertTrue(JunkCategory.EMPTY_DIR in categories)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `magic bytes carving inspects every file regardless of folder or size`() = runBlocking {
        val jpegHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val webpHeader = "RIFF\u0000\u0000\u0000\u0000WEBP".toByteArray(Charsets.US_ASCII)
        val textHeader = "HELLO WORLD!".toByteArray(Charsets.US_ASCII)

        assertEquals(RecoverableImageFormat.JPEG, PhotoRecoveryEngine.detectMagicBytesFormat(jpegHeader, jpegHeader.size))
        assertEquals(RecoverableImageFormat.PNG, PhotoRecoveryEngine.detectMagicBytesFormat(pngHeader, pngHeader.size))
        assertEquals(RecoverableImageFormat.WEBP, PhotoRecoveryEngine.detectMagicBytesFormat(webpHeader, webpHeader.size))
        assertNull(PhotoRecoveryEngine.detectMagicBytesFormat(textHeader, textHeader.size))

        val root = createTempDirectory("recovery_test_root").toFile()
        val outDir = createTempDirectory("recovery_test_out").toFile()
        try {
            val hiddenFile = File(root, ".hidden_carve_blob")
            val payload = ByteArray(16 * 1024)
            jpegHeader.copyInto(payload)
            hiddenFile.writeBytes(payload)

            val smallNormalFile = File(root, "visible_small.jpg")
            smallNormalFile.writeBytes(jpegHeader + ByteArray(500))

            val engine = PhotoRecoveryEngine(rootsProvider = { listOf(root) }, outputDirProvider = { outDir })
            val events = engine.scanRecoverablePhotos().toList()
            val completed = events.last() as RecoveryScanEvent.Completed

            assertEquals(2, completed.discovered.size)
            assertTrue(completed.discovered.any { it.sourceType == RecoverySourceType.MAGIC_CARVED })
            assertTrue(completed.discovered.any { it.sourceType == RecoverySourceType.STANDARD_STORAGE })
        } finally {
            root.deleteRecursively()
            outDir.deleteRecursively()
        }
    }
}
