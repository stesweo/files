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

internal fun Long.toFormattedSize(): String = app.qinfiles.Fs.size(this)

internal object globalClass {
    lateinit var context: Context
    val filesDir get() = context.filesDir
}
