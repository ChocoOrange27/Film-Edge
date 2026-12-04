package io.github.chocoorange27.filmedge.data

import io.github.chocoorange27.filmedge.core.Catalog
import io.github.chocoorange27.filmedge.core.FilmSettings
import io.github.chocoorange27.filmedge.core.FilmSettingsRules
import io.github.chocoorange27.filmedge.core.toInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
enum class ExportDestinationMode {
    GALLERY,
    CUSTOM_SAF,
}

@Serializable
data class FilmRecipe(
    val id: String,
    val name: String,
    val settings: FilmSettings,
)

@Serializable
data class AppPreferences(
    val settings: FilmSettings = FilmSettingsRules.defaults,
    val presets: List<FilmRecipe> = emptyList(),
    val quickPreview: Boolean = false,
    val exportMode: ExportDestinationMode = ExportDestinationMode.GALLERY,
    val customTreeUri: String? = null,
    val customTreeLabel: String? = null,
)

/**
 * Atomic JSON preference store mirroring `src/preferences.cjs`.
 *
 * All updates are serialized behind a mutex and written via a sibling temp file
 * followed by rename so a crash or overlapping save never corrupts recipes or
 * export folder selections.
 */
class PreferencesStore(
    private val file: File,
    private val catalog: Catalog,
) {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    @Volatile
    private var current: AppPreferences = loadSync()

    fun snapshot(): AppPreferences = current

    private fun loadSync(): AppPreferences {
        if (!file.isFile || file.length() > MAX_FILE_BYTES) {
            return clean(AppPreferences())
        }
        return runCatching {
            val raw = file.readText(Charsets.UTF_8)
            clean(json.decodeFromString<AppPreferences>(raw))
        }.getOrElse { clean(AppPreferences()) }
    }

    suspend fun update(transform: (AppPreferences) -> AppPreferences): AppPreferences =
        mutex.withLock {
            val next = clean(transform(current))
            withContext(Dispatchers.IO) {
                file.parentFile?.mkdirs()
                val tmp = File(file.parentFile, "${file.name}.${UUID.randomUUID()}.tmp")
                try {
                    tmp.writeText(json.encodeToString(next), Charsets.UTF_8)
                    if (!tmp.renameTo(file)) {
                        tmp.copyTo(file, overwrite = true)
                        tmp.delete()
                    }
                    current = next
                } finally {
                    if (tmp.exists()) tmp.delete()
                }
            }
            next
        }

    private fun clean(raw: AppPreferences): AppPreferences {
        val cleanSettings = FilmSettingsRules.normalize(raw.settings.toInput(), catalog)
        val cleanPresets = raw.presets
            .take(MAX_PRESETS)
            .filter { it.name.isNotBlank() }
            .map { recipe ->
                FilmRecipe(
                    id = recipe.id.ifBlank { UUID.randomUUID().toString() }.take(80),
                    name = recipe.name.trim().take(40),
                    settings = FilmSettingsRules.normalize(recipe.settings.toInput(), catalog),
                )
            }
        val cleanUri = raw.customTreeUri?.takeIf { it.isNotBlank() && !it.contains('\u0000') }
        val mode = if (raw.exportMode == ExportDestinationMode.CUSTOM_SAF && cleanUri != null) {
            ExportDestinationMode.CUSTOM_SAF
        } else {
            ExportDestinationMode.GALLERY
        }
        return AppPreferences(
            settings = cleanSettings,
            presets = cleanPresets,
            quickPreview = raw.quickPreview,
            exportMode = mode,
            customTreeUri = cleanUri,
            customTreeLabel = raw.customTreeLabel?.take(120),
        )
    }

    companion object {
        private const val MAX_PRESETS = 100
        private const val MAX_FILE_BYTES = 1_000_000L
    }
}
