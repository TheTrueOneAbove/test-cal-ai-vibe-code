package com.mcpegsr.core

/**
 * Patches the game's `Upscaling.material.bin`: every GLSL/ESSL fragment shader of the TAAU pass is
 * replaced with Snapdragon GSR. Vertex shaders, other passes and all metadata stay untouched.
 */
object GsrPatcher {
    const val MATERIAL_FILE = "Upscaling.material.bin"
    const val TAAU_PASS = "TAAU"

    class Result(
        val patched: ByteArray,
        val materialVersion: Long,
        val patchedShaders: List<String>,
        /** TAAU fragment shaders we could not patch (binary platforms such as Vulkan SPIR-V). */
        val skippedShaders: List<String>,
        val warnings: List<String>,
        /** One generated source per patched shader, for on-device compile checks. */
        val generatedSources: List<String>,
        val temporal: Boolean,
    )

    fun patch(material: ByteArray, config: GsrConfig): Result {
        val mat = MaterialBin.parse(material)
        val taauFragments = mat.shaders.filter { it.passName == TAAU_PASS && it.stage == "Fragment" }
        if (taauFragments.isEmpty()) {
            val names = mat.passes.joinToString { it.name }
            throw MaterialFormatException(
                "Material \"${mat.name}\" has no $TAAU_PASS fragment shader (passes: $names). Pick $MATERIAL_FILE."
            )
        }

        val replacements = LinkedHashMap<MaterialBin.ShaderEntry, BgfxShader>()
        val patched = ArrayList<String>()
        val skipped = ArrayList<String>()
        val warnings = LinkedHashSet<String>()
        val sources = ArrayList<String>()
        var temporal = config.temporal
        for (entry in taauFragments) {
            if (!entry.isTextShader) {
                skipped += entry.toString()
                continue
            }
            val built = GsrShader.build(entry.shader.codeText, config)
            warnings += built.warnings
            temporal = temporal && built.temporal
            sources += built.source
            replacements[entry] = entry.shader.withCode(built.source.toByteArray(Charsets.UTF_8))
            patched += entry.toString()
        }
        if (replacements.isEmpty()) {
            throw MaterialFormatException(
                "The TAAU pass only contains precompiled shaders (${skipped.joinToString()}); text shaders are required"
            )
        }
        if (skipped.isNotEmpty()) {
            warnings += "Not patched (binary shader format): ${skipped.joinToString()}. " +
                "If the game renders with that backend, GSR will not be active."
        }

        val out = mat.withReplacedShaders(replacements)
        // Re-read our own output: guarantees the file we hand to the game is well formed.
        val check = MaterialBin.parse(out)
        val checkPatched = check.shaders.count { it.shader.codeText.contains(GsrShader.MARKER) }
        if (checkPatched != replacements.size) error("Patched material verification failed")

        return Result(out, mat.version, patched, skipped, warnings.toList(), sources, temporal)
    }
}
