package com.citigen.reader.data.repository

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import java.io.File
import java.util.Locale

enum class AiCompatibilityTier {
    COMPATIBLE,
    TIGHT,
    INCOMPATIBLE,
}

data class DeviceAiProfile(
    val isArm64: Boolean,
    val primaryAbi: String,
    val totalRamBytes: Long,
    val availRamBytes: Long,
    val isLowRamDevice: Boolean,
    val freeStorageBytes: Long,
    val cpuCores: Int,
    val hasArmDotProd: Boolean,
)

data class ModelCompatibilityResult(
    val tier: AiCompatibilityTier,
    val headline: String,
    val detail: String,
    val canDownload: Boolean,
)

object LocalAiCompatibility {
    private const val MB = 1024L * 1024L
    private const val GB = 1024L * 1024L * 1024L

    fun inspectDevice(context: Context): DeviceAiProfile {
        val appContext = context.applicationContext
        val supported64 = Build.SUPPORTED_64_BIT_ABIS.orEmpty()
        val isArm64 = supported64.any { it.equals("arm64-v8a", ignoreCase = true) }
        val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "unknown" }

        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val freeStorage = runCatching {
            StatFs(appContext.filesDir.absolutePath).availableBytes
        }.getOrDefault(0L)

        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val hasDotProd = detectArmDotProd()

        return DeviceAiProfile(
            isArm64 = isArm64,
            primaryAbi = primaryAbi,
            totalRamBytes = memInfo.totalMem,
            availRamBytes = memInfo.availMem,
            isLowRamDevice = am?.isLowRamDevice == true,
            freeStorageBytes = freeStorage,
            cpuCores = cpuCores,
            hasArmDotProd = hasDotProd,
        )
    }

    fun evaluate(
        profile: DeviceAiProfile,
        entry: AiModelCatalogEntry,
        isInstalled: Boolean,
    ): ModelCompatibilityResult {
        // Android reports slightly less than nominal RAM due to kernel/GPU carveouts
        // (e.g. a 6 GB device reports ~5.4–5.8 GB; an 8 GB device reports ~7.3–7.8 GB).
        val (minTotalRamBytes, minRamLabelGb, comfortTotalRamBytes) = when {
            entry.sizeBytes <= 900L * MB -> Triple(3_400L * MB, 4, 5_200L * MB)
            entry.sizeBytes <= 2_100L * MB -> Triple(5_200L * MB, 6, 7_000L * MB)
            else -> Triple(7_000L * MB, 8, 10_500L * MB)
        }
        val requiredStorageBytes = (entry.sizeBytes * 1.25).toLong() + 300L * MB
        val recommendedFreeRamBytes = (entry.sizeBytes * 1.35).toLong() + 350L * MB

        if (!profile.isArm64) {
            return ModelCompatibilityResult(
                tier = AiCompatibilityTier.INCOMPATIBLE,
                headline = "Not compatible",
                detail = "Requires a 64-bit (arm64-v8a) processor. Detected: ${profile.primaryAbi}.",
                canDownload = false,
            )
        }
        if (profile.isLowRamDevice || (profile.totalRamBytes > 0L && profile.totalRamBytes < minTotalRamBytes)) {
            return ModelCompatibilityResult(
                tier = AiCompatibilityTier.INCOMPATIBLE,
                headline = "Not compatible",
                detail = "Needs at least $minRamLabelGb GB RAM (device reports ${formatGb(profile.totalRamBytes)}).",
                canDownload = false,
            )
        }
        if (!isInstalled && profile.freeStorageBytes in 1L until requiredStorageBytes) {
            return ModelCompatibilityResult(
                tier = AiCompatibilityTier.INCOMPATIBLE,
                headline = "Not enough storage",
                detail = "Needs ${formatSize(requiredStorageBytes)} free (${formatSize(profile.freeStorageBytes)} available).",
                canDownload = false,
            )
        }

        val warnings = mutableListOf<String>()
        if (profile.totalRamBytes in 1L until comfortTotalRamBytes) {
            warnings += "Tight RAM — close other apps while using this model"
        } else if (profile.availRamBytes in 1L until recommendedFreeRamBytes) {
            warnings += "Low free RAM right now (${formatGb(profile.availRamBytes)} free)"
        }
        if (!profile.hasArmDotProd || profile.cpuCores < 6) {
            warnings += "Older CPU — responses will generate slowly"
        }

        return if (warnings.isNotEmpty()) {
            ModelCompatibilityResult(
                tier = AiCompatibilityTier.TIGHT,
                headline = "Compatible (tight resources)",
                detail = warnings.joinToString(" · "),
                canDownload = true,
            )
        } else {
            ModelCompatibilityResult(
                tier = AiCompatibilityTier.COMPATIBLE,
                headline = "Compatible",
                detail = "Ready for offline inference on this device.",
                canDownload = true,
            )
        }
    }

    fun deviceSummaryLine(profile: DeviceAiProfile): String {
        val abiPart = if (profile.isArm64) "arm64-v8a" else "${profile.primaryAbi} (unsupported)"
        val ramPart = "${formatGb(profile.totalRamBytes)} RAM (${formatGb(profile.availRamBytes)} free)"
        val storagePart = "${formatSize(profile.freeStorageBytes)} storage free"
        val cpuPart = "${profile.cpuCores} cores"
        return "$abiPart · $ramPart · $storagePart · $cpuPart"
    }

    fun formatGb(bytes: Long): String =
        if (bytes <= 0L) "?" else String.format(Locale.US, "%.1f GB", bytes.toDouble() / GB)

    fun formatSize(bytes: Long): String = when {
        bytes >= GB -> String.format(Locale.US, "%.1f GB", bytes.toDouble() / GB)
        bytes > 0L -> String.format(Locale.US, "%.0f MB", bytes.toDouble() / MB)
        else -> "?"
    }

    private fun detectArmDotProd(): Boolean = runCatching {
        val cpuInfo = File("/proc/cpuinfo")
        if (!cpuInfo.isFile) return true
        val features = cpuInfo.useLines { lines ->
            lines.firstOrNull { it.startsWith("Features", ignoreCase = true) }
        } ?: return true
        val lower = features.lowercase(Locale.ROOT)
        lower.contains("asimddp") || lower.contains("i8mm") || lower.contains("dotprod")
    }.getOrDefault(true)
}
