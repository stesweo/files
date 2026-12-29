package app.qinfiles.prism

import android.content.Context
import kotlinx.serialization.json.Json

// The few things the code taken from Prism File Explorer expects from the rest of that app.

internal val appJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
    isLenient = true
}

internal fun Long.toFormattedSize(): String {
    if (this < 1024) return "$this B"
    val units = listOf("KB", "MB", "GB", "TB")
    var v = this / 1024.0
    var u = 0
    while (v >= 1024 && u < units.lastIndex) {
        v /= 1024
        u++
    }
    return String.format(java.util.Locale.US, if (v < 10) "%.1f %s" else "%.0f %s", v, units[u])
}

internal object globalClass {
    lateinit var context: Context
    val filesDir get() = context.filesDir
}
