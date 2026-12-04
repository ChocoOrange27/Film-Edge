package io.github.chocoorange27.filmedge.data

import io.github.chocoorange27.filmedge.core.Catalog
import io.github.chocoorange27.filmedge.core.FilmSettings
import io.github.chocoorange27.filmedge.core.FilmSettingsRules
import io.github.chocoorange27.filmedge.core.TestResources
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

/** Atomic persistence, corruption recovery and the recipe cap. */
class PreferencesStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    companion object {
        private lateinit var catalog: Catalog

        @JvmStatic
        @BeforeClass
        fun load() {
            catalog = Catalog.parse(TestResources.readCatalog())
        }
    }

    private fun store(file: File = File(folder.root, "preferences.json")) =
        PreferencesStore(file, catalog)

    private fun recipe(name: String, settings: FilmSettings = FilmSettingsRules.defaults) =
        FilmRecipe(UUID.randomUUID().toString(), name, settings)

    // ---------------------------------------------------------------- defaults

    @Test
    fun aMissingFileYieldsTheDefaults() {
        val prefs = store().snapshot()
        assertEquals(FilmSettingsRules.defaults, prefs.settings)
        assertTrue(prefs.presets.isEmpty())
        assertFalse(prefs.quickPreview)
        assertEquals(ExportDestinationMode.GALLERY, prefs.exportMode)
        assertNull(prefs.customTreeUri)
        assertNull(prefs.customTreeLabel)
    }

    // ------------------------------------------------------------ round trips

    @Test
    fun updatesArePersistedAndReloaded() = runTest {
        val file = File(folder.root, "preferences.json")
        val settings = FilmSettingsRules.defaults.copy(
            format = "120_6x6",
            stockId = "fujifilm_velvia_100",
            frameSeed = 77,
            edgeText = "MY ROLL",
        )
        store(file).update { it.copy(settings = settings, quickPreview = true) }

        val reloaded = store(file).snapshot()
        assertEquals(settings, reloaded.settings)
        assertTrue(reloaded.quickPreview)
    }

    @Test
    fun writesLeaveNoTemporaryFileBehind() = runTest {
        val file = File(folder.root, "preferences.json")
        val s = store(file)
        repeat(5) { index -> s.update { it.copy(quickPreview = index % 2 == 0) } }
        val leftovers = folder.root.listFiles().orEmpty().filter { it.name.endsWith(".tmp") }
        assertTrue("temporary files left: $leftovers", leftovers.isEmpty())
        assertTrue(file.isFile)
    }

    @Test
    fun updateReturnsTheCleanedValue() = runTest {
        val result = store().update {
            it.copy(settings = FilmSettingsRules.defaults.copy(format = "not_a_format", zoom = 99.0))
        }
        // clean() re-normalises, so an invalid format falls back and zoom clamps.
        assertEquals("135", result.settings.format)
        assertEquals(3.0, result.settings.zoom, 0.0)
    }

    // ------------------------------------------------------------- corruption

    @Test
    fun corruptJsonDegradesToTheDefaults() {
        val file = File(folder.root, "preferences.json")
        file.writeText("{ this is not json")
        val prefs = store(file).snapshot()
        assertEquals(FilmSettingsRules.defaults, prefs.settings)
        assertTrue(prefs.presets.isEmpty())
    }

    @Test
    fun anEmptyFileDegradesToTheDefaults() {
        val file = File(folder.root, "preferences.json")
        file.writeText("")
        assertEquals(FilmSettingsRules.defaults, store(file).snapshot().settings)
    }

    @Test
    fun anOversizedFileIsIgnored() {
        val file = File(folder.root, "preferences.json")
        file.writeText("x".repeat(1_000_001))
        assertEquals(FilmSettingsRules.defaults, store(file).snapshot().settings)
    }

    @Test
    fun aValidFileJustUnderTheCapStillLoads() {
        val file = File(folder.root, "preferences.json")
        val store = store(file)
        runTest { store.update { it.copy(quickPreview = true) } }
        assertTrue(file.length() < 1_000_000L)
        assertTrue(store(file).snapshot().quickPreview)
    }

    // ---------------------------------------------------------------- recipes

    @Test
    fun recipesRoundTripWithTheirSettings() = runTest {
        val file = File(folder.root, "preferences.json")
        val settings = FilmSettingsRules.defaults.copy(stockId = "kodak_tmax_100", frameSeed = 9)
        store(file).update { it.copy(presets = listOf(recipe("黑白", settings))) }

        val reloaded = store(file).snapshot()
        assertEquals(1, reloaded.presets.size)
        assertEquals("黑白", reloaded.presets[0].name)
        assertEquals(settings, reloaded.presets[0].settings)
    }

    @Test
    fun aHundredRecipesAreKeptAndTheRestDropped() = runTest {
        val recipes = (1..150).map { recipe("配方 $it") }
        val prefs = store().update { it.copy(presets = recipes) }
        assertEquals(100, prefs.presets.size)
        // take(MAX_PRESETS) keeps the first hundred in order.
        assertEquals("配方 1", prefs.presets.first().name)
        assertEquals("配方 100", prefs.presets.last().name)
    }

    @Test
    fun aBlankNameIsDropped() = runTest {
        val prefs = store().update { it.copy(presets = listOf(recipe("   "), recipe("保留"))) }
        assertEquals(1, prefs.presets.size)
        assertEquals("保留", prefs.presets[0].name)
    }

    @Test
    fun aLongNameIsTrimmedToForty() = runTest {
        val prefs = store().update { it.copy(presets = listOf(recipe("  " + "x".repeat(80) + "  "))) }
        assertEquals(40, prefs.presets[0].name.length)
    }

    @Test
    fun aBlankIdIsRegenerated() = runTest {
        val prefs = store().update { it.copy(presets = listOf(FilmRecipe("", "无 id", FilmSettingsRules.defaults))) }
        assertTrue(prefs.presets[0].id.isNotBlank())
    }

    @Test
    fun aRecipeWithInvalidSettingsIsRenormalised() = runTest {
        val bad = FilmSettingsRules.defaults.copy(format = "nope", stockId = "nope", zoom = 42.0)
        val prefs = store().update { it.copy(presets = listOf(recipe("坏配方", bad))) }
        assertEquals("135", prefs.presets[0].settings.format)
        assertEquals("kodak_portra_400", prefs.presets[0].settings.stockId)
        assertEquals(3.0, prefs.presets[0].settings.zoom, 0.0)
    }

    @Test
    fun deletingARecipeRemovesIt() = runTest {
        val file = File(folder.root, "preferences.json")
        val s = store(file)
        val a = recipe("A")
        val b = recipe("B")
        s.update { it.copy(presets = listOf(a, b)) }
        s.update { prefs -> prefs.copy(presets = prefs.presets.filterNot { it.id == a.id }) }
        val reloaded = store(file).snapshot()
        assertEquals(1, reloaded.presets.size)
        assertEquals("B", reloaded.presets[0].name)
    }

    // ------------------------------------------------------- SAF destination

    @Test
    fun aCustomSafFolderRoundTrips() = runTest {
        val file = File(folder.root, "preferences.json")
        val uri = "content://com.android.externalstorage.documents/tree/primary%3APictures"
        store(file).update {
            it.copy(
                exportMode = ExportDestinationMode.CUSTOM_SAF,
                customTreeUri = uri,
                customTreeLabel = "Pictures",
            )
        }
        val reloaded = store(file).snapshot()
        assertEquals(ExportDestinationMode.CUSTOM_SAF, reloaded.exportMode)
        assertEquals(uri, reloaded.customTreeUri)
        assertEquals("Pictures", reloaded.customTreeLabel)
    }

    @Test
    fun customSafWithoutAUriFallsBackToTheGallery() = runTest {
        val prefs = store().update {
            it.copy(exportMode = ExportDestinationMode.CUSTOM_SAF, customTreeUri = null)
        }
        assertEquals(ExportDestinationMode.GALLERY, prefs.exportMode)
        assertNull(prefs.customTreeUri)
    }

    @Test
    fun aBlankOrNulUriIsRejected() = runTest {
        assertNull(store().update { it.copy(customTreeUri = "   ") }.customTreeUri)
        assertNull(store().update { it.copy(customTreeUri = "content://x\u0000y") }.customTreeUri)
    }

    @Test
    fun aLongLabelIsTrimmed() = runTest {
        val prefs = store().update { it.copy(customTreeLabel = "y".repeat(300)) }
        assertEquals(120, prefs.customTreeLabel?.length)
    }

    // ------------------------------------------------------------- settings

    @Test
    fun persistedSettingsSurviveAFreshStore() = runTest {
        val file = File(folder.root, "preferences.json")
        val settings = FilmSettingsRules.defaults.copy(
            cropX = 0.25,
            cropY = -0.5,
            zoom = 1.75,
            rotation = 2,
            dateEnabled = true,
            dateStyle = "dots",
        )
        store(file).update { it.copy(settings = settings) }
        val reloaded = store(file).snapshot()
        assertEquals(0.25, reloaded.settings.cropX, 0.0)
        assertEquals(-0.5, reloaded.settings.cropY, 0.0)
        assertEquals(1.75, reloaded.settings.zoom, 0.0)
        assertEquals(2, reloaded.settings.rotation)
        assertTrue(reloaded.settings.dateEnabled)
        assertEquals("dots", reloaded.settings.dateStyle)
    }

    @Test
    fun anUnknownFieldInTheFileIsIgnored() {
        val file = File(folder.root, "preferences.json")
        // ignoreUnknownKeys lets a newer file load: the key is dropped and the
        // absent `settings` falls back to the defaults.
        file.writeText("""{"quickPreview":true,"somethingNew":42}""")
        val prefs = store(file).snapshot()
        assertTrue(prefs.quickPreview)
        assertEquals(FilmSettingsRules.defaults, prefs.settings)
    }

    @Test
    fun aPartialSettingsObjectDegradesToTheDefaults() {
        val file = File(folder.root, "preferences.json")
        // FilmSettings has no per-field defaults, so a partial object fails to
        // decode and the whole file degrades rather than throwing.
        file.writeText("""{"quickPreview":true,"settings":{}}""")
        val prefs = store(file).snapshot()
        assertEquals(FilmSettingsRules.defaults, prefs.settings)
        assertFalse(prefs.quickPreview)
    }
}
