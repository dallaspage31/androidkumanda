package com.kumandan.tv.ui

import android.content.Context
import android.os.Environment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class UsbDiscoveredFile(
    val file: File,
    val displayLabel: String
)

object UsbFlashHelper {

    fun discoverCandidateRoots(context: Context): List<File> {
        val roots = linkedSetOf<File>()

        // 1. Mounted external/USB volumes under /storage (excluding emulated and self)
        val storageDir = File("/storage")
        storageDir.listFiles()?.forEach { child ->
            if (child.isDirectory &&
                child.name != "emulated" &&
                child.name != "self" &&
                child.canRead()
            ) {
                roots.add(child)
            }
        }

        // 2. Derived volume roots from getExternalFilesDirs
        try {
            context.getExternalFilesDirs(null).forEach { appExt ->
                if (appExt != null) {
                    val path = appExt.absolutePath
                    val marker = "/Android/data/"
                    val idx = path.indexOf(marker)
                    val volRoot = if (idx > 0) File(path.substring(0, idx)) else appExt
                    if (volRoot.exists() && volRoot.canRead()) {
                        roots.add(volRoot)
                    }
                    if (appExt.exists() && appExt.canRead()) {
                        roots.add(appExt)
                    }
                }
            }
        } catch (_: Throwable) {
        }

        // 3. Classic Download folder fallback
        try {
            @Suppress("DEPRECATION")
            val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (dl != null && dl.exists() && dl.canRead()) {
                roots.add(dl)
            }
        } catch (_: Throwable) {
        }

        return roots.toList()
    }

    fun findFiles(context: Context, extensionLower: String, maxDepth: Int = 2): List<UsbDiscoveredFile> {
        val found = linkedMapOf<String, UsbDiscoveredFile>()
        for (root in discoverCandidateRoots(context)) {
            scanDir(root, root.name, extensionLower, depth = 0, maxDepth = maxDepth, out = found)
        }
        return found.values.sortedByDescending { it.file.lastModified() }
    }

    private fun scanDir(
        dir: File,
        rootLabel: String,
        extensionLower: String,
        depth: Int,
        maxDepth: Int,
        out: MutableMap<String, UsbDiscoveredFile>
    ) {
        if (depth > maxDepth || !dir.isDirectory || !dir.canRead()) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (out.size >= 40) return
            if (child.isFile && child.name.lowercase(Locale.US).endsWith(extensionLower)) {
                val sizeKb = (child.length() / 1024L).coerceAtLeast(1L)
                val rel = child.parentFile?.name?.let { p ->
                    if (depth == 0) child.name else "$p/${child.name}"
                } ?: child.name
                out[child.absolutePath] = UsbDiscoveredFile(
                    file = child,
                    displayLabel = "[$rootLabel] $rel (${sizeKb} KB)"
                )
            } else if (child.isDirectory && depth < maxDepth && !child.name.startsWith(".")) {
                if (child.name == "Android" && depth == 0) {
                    // Only recurse into Android/data/com.kumandan.tv/files rather than all app caches
                    val own = File(child, "data/com.kumandan.tv/files")
                    if (own.exists() && own.canRead()) {
                        scanDir(own, rootLabel, extensionLower, depth + 1, maxDepth, out)
                    }
                } else {
                    scanDir(child, rootLabel, extensionLower, depth + 1, maxDepth, out)
                }
            }
        }
    }

    fun writeBackupToBestLocation(context: Context, jsonText: String): Result<File> {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val fileName = "kumandan-yedek-$stamp.json"

        val writeDirs = mutableListOf<File>()
        // Try USB root first if directly writable, then external files dirs (works on mounted USB without special root permission), then Downloads/filesDir
        val storageDir = File("/storage")
        storageDir.listFiles()?.forEach { child ->
            if (child.isDirectory && child.name != "emulated" && child.name != "self" && child.canWrite()) {
                writeDirs.add(child)
            }
        }
        try {
            val extDirs = context.getExternalFilesDirs(null).filterNotNull().reversed()
            writeDirs.addAll(extDirs)
        } catch (_: Throwable) {
        }
        try {
            @Suppress("DEPRECATION")
            val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (dl != null) writeDirs.add(dl)
        } catch (_: Throwable) {
        }
        writeDirs.add(context.filesDir)

        var lastError: Throwable? = null
        for (dir in writeDirs) {
            try {
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, fileName)
                outFile.writeText(jsonText, Charsets.UTF_8)
                return Result.success(outFile)
            } catch (t: Throwable) {
                lastError = t
            }
        }
        return Result.failure(lastError ?: IllegalStateException("Yazılabilir depolama bulunamadı."))
    }
}
