package com.example.engine

import android.app.ActivityManager
import android.content.Context
import com.example.domain.model.SystemResourceInfo

object SystemMonitor {
    fun inspect(context: Context, modePreference: String = "AUTO"): SystemResourceInfo {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val totalMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(2048L)
        val availMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(512L)
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)

        val resolvedMode = when (modePreference) {
            "LIGHTWEIGHT_8GB" -> "LIGHTWEIGHT_8GB"
            "OPTIMIZED_16GB" -> "OPTIMIZED_16GB"
            else -> if (totalMb >= 10_000L && cores >= 6) "OPTIMIZED_16GB" else "LIGHTWEIGHT_8GB"
        }

        val chunkSize = if (resolvedMode == "OPTIMIZED_16GB") 5000 else 1000
        val maxMlRows = if (resolvedMode == "OPTIMIZED_16GB") 5000 else 1500

        return SystemResourceInfo(
            totalRamMb = totalMb,
            availableRamMb = availMb,
            cpuCores = cores,
            activeMode = resolvedMode,
            chunkSize = chunkSize,
            maxMlRows = maxMlRows
        )
    }
}
