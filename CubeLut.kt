package com.raffa.realcam

/**
 * Parsed .cube 3D LUT.
 * Data order follows the .cube convention: red changes fastest, then green, then blue.
 */
data class CubeLut(
    val title: String,
    val size: Int,
    val domainMin: FloatArray,
    val domainMax: FloatArray,
    val rgb: FloatArray
) {
    init {
        require(size in 2..64) { "LUT size must be between 2 and 64." }
        require(domainMin.size == 3 && domainMax.size == 3)
        require(rgb.size == size * size * size * 3)
    }

    companion object {
        fun identity(size: Int = 17): CubeLut {
            require(size in 2..64)
            val values = FloatArray(size * size * size * 3)
            var p = 0
            for (b in 0 until size) {
                for (g in 0 until size) {
                    for (r in 0 until size) {
                        values[p++] = r.toFloat() / (size - 1)
                        values[p++] = g.toFloat() / (size - 1)
                        values[p++] = b.toFloat() / (size - 1)
                    }
                }
            }
            return CubeLut(
                title = "Natural",
                size = size,
                domainMin = floatArrayOf(0f, 0f, 0f),
                domainMax = floatArrayOf(1f, 1f, 1f),
                rgb = values
            )
        }
    }
}

object CubeLutParser {
    /**
     * Parses the common 3D .cube format. 1D LUTs and shaper LUTs are rejected
     * deliberately rather than silently producing incorrect colours.
     */
    fun parse(text: String): CubeLut {
        var title = "Imported LUT"
        var size: Int? = null
        var domainMin = floatArrayOf(0f, 0f, 0f)
        var domainMax = floatArrayOf(1f, 1f, 1f)
        val samples = ArrayList<Float>()

        text.lineSequence().forEachIndexed { index, original ->
            val line = original.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachIndexed

            val parts = line.split(Regex("\\s+"))
            when (parts[0].uppercase()) {
                "TITLE" -> {
                    title = line.substringAfter("TITLE", "").trim()
                        .trim('"').ifBlank { "Imported LUT" }
                }
                "LUT_3D_SIZE" -> {
                    require(parts.size == 2) { "Invalid LUT_3D_SIZE at line ${index + 1}." }
                    size = parts[1].toIntOrNull()
                        ?: throw IllegalArgumentException("Invalid LUT size at line ${index + 1}.")
                    require(size in 2..64) { "LUT size must be between 2 and 64." }
                }
                "LUT_1D_SIZE" -> throw IllegalArgumentException("1D LUT files are not supported; use a 3D .cube file.")
                "DOMAIN_MIN", "DOMAIN_MAX" -> {
                    require(parts.size == 4) { "Invalid ${parts[0]} at line ${index + 1}." }
                    val values = parts.drop(1).map {
                        it.toFloatOrNull() ?: throw IllegalArgumentException("Invalid domain value at line ${index + 1}.")
                    }
                    if (parts[0].equals("DOMAIN_MIN", true)) domainMin = values.toFloatArray()
                    else domainMax = values.toFloatArray()
                }
                else -> {
                    // Unknown metadata directives are ignored; numeric triples are LUT samples.
                    if (parts.size == 3) {
                        val triple = parts.map { it.toFloatOrNull() }
                        if (triple.all { it != null }) {
                            triple.forEach { value ->
                                val v = value!!
                                require(v.isFinite()) { "Non-finite LUT value at line ${index + 1}." }
                                samples += v
                            }
                        }
                    }
                }
            }
        }

        val n = size ?: throw IllegalArgumentException("Missing LUT_3D_SIZE.")
        require(samples.size == n * n * n * 3) {
            "Expected ${n * n * n} RGB samples, found ${samples.size / 3}."
        }
        for (i in 0..2) {
            require(domainMax[i] > domainMin[i]) { "DOMAIN_MAX must be greater than DOMAIN_MIN." }
        }

        return CubeLut(title, n, domainMin, domainMax, samples.toFloatArray())
    }
}
