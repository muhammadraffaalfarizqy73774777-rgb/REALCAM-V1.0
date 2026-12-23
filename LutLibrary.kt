package com.raffa.realcam

import android.net.Uri
import android.content.ContentResolver
import java.io.BufferedReader
import java.io.InputStreamReader

enum class LutPreset(val displayName: String) {
    NATURAL("Natural"),
    CINEMATIC("Cinematic"),
    VINTAGE("Vintage"),
    BLACK_AND_WHITE("Black & White")
}

data class LutEntry(
    val id: String,
    val name: String,
    val lut: CubeLut,
    val isBuiltIn: Boolean
)

/**
 * In-memory LUT catalogue. Imported .cube files are parsed before being added.
 * Presets other than Natural are intentionally placeholders until their approved
 * colour looks are finalized; they currently use the identity LUT to avoid
 * pretending an effect is active when it is not.
 */
class LutLibrary {
    private val entries = LinkedHashMap<String, LutEntry>()

    init {
        val neutral = CubeLut.identity()
        entries["natural"] = LutEntry("natural", "Natural", neutral, true)
        entries["cinematic"] = LutEntry("cinematic", "Cinematic (look pending)", neutral, true)
        entries["vintage"] = LutEntry("vintage", "Vintage (look pending)", neutral, true)
        entries["bw"] = LutEntry("bw", "Black & White (look pending)", neutral, true)
    }

    fun all(): List<LutEntry> = entries.values.toList()

    fun get(id: String): LutEntry? = entries[id]

    fun addCube(id: String, displayName: String, lut: CubeLut) {
        require(id.isNotBlank()) { "LUT id cannot be empty." }
        entries[id] = LutEntry(id, displayName, lut, false)
    }

    fun importCube(
        resolver: ContentResolver,
        uri: Uri,
        id: String,
        displayName: String
    ): LutEntry {
        val input = resolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Unable to open selected LUT file.")
        val text = input.bufferedReader(Charsets.UTF_8).use(BufferedReader::readText)
        val parsed = CubeLutParser.parse(text)
        addCube(id, displayName, parsed)
        return entries.getValue(id)
    }

    fun removeImported(id: String): Boolean {
        val entry = entries[id] ?: return false
        if (entry.isBuiltIn) return false
        entries.remove(id)
        return true
    }
}
