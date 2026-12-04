package io.github.chocoorange27.filmedge.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Catalog(
    val source: String,
    val revision: String,
    val license: String,
    val formats: List<FilmFormat>,
    val stocks: List<FilmStock>,
    val faces: Faces,
) {
    fun format(id: String): FilmFormat? = formats.firstOrNull { it.id == id }

    fun stock(id: String): FilmStock? = stocks.firstOrNull { it.id == id }

    companion object {
        val json: Json = Json {
            ignoreUnknownKeys = true
        }

        fun parse(text: String): Catalog = json.decodeFromString(text)
    }
}

@Serializable
data class FilmFormat(
    val id: String,
    val label: String,
    val film: Double,
    val across: Double,
    val along: Double,
    val perforated: Boolean,
    val families: List<String>,
    val group: String,
)

@Serializable
data class FilmStock(
    val id: String,
    val name: String,
    val shortName: String = "",
    val kind: String,
    val use: String,
    val type: String = "",
    val iso: Int = 0,
    val swatch: String = "",
    val look: StockLook,
    val edgeWords: List<String>,
)

@Serializable
data class StockLook(
    val k135: String,
    val k120: String,
    val ink135: List<Double>,
    val ink120: List<Double>,
    val dx: Int? = null,
    val code: String? = null,
    val nameBlocks: Boolean = false,
    val lightNumbers: Boolean = false,
    val stripes: Boolean = false,
)

/**
 * The bundled dot-matrix and matrix glyph tables.
 *
 * `names`, `numbers`, `small` and `matrix57` are keyed by character; `names`
 * and `matrix57` also hold punctuation entries. The remaining tables are plain
 * arrays. `faces.tack` is only read for its `#` cells, so its declared row type
 * is a string.
 */
@Serializable
data class Faces(
    val names: Map<String, List<String>>,
    val numbers: Map<String, List<String>>,
    val small: Map<String, List<String>>,
    val matrix57: Map<String, List<Int>>,
    val namesRoman2: List<String>,
    val namesRoman3: List<String>,
    val tinyTable: List<List<String>>,
    val arrow: List<String>,
    val tack: List<String>,
)
