package com.mcpegsr.core

import java.util.Locale

/** User-tunable GSR settings, baked into the shader as #defines. */
data class GsrConfig(
    /** SGSR edge detection threshold, in 1/255 units. Qualcomm: 8 for mobile, 4 for VR. */
    val edgeThreshold255: Float = 8f,
    /** SGSR edge sharpness, Qualcomm recommends [1.0, 2.0]. */
    val edgeSharpness: Float = 2f,
    /** Use the edge-direction aware weights (slightly more cost, better edges). */
    val useEdgeDirection: Boolean = true,
    /** Blend GSR output with the game's TAA history (removes jitter shimmer). */
    val temporal: Boolean = true,
    /** Weight of the new frame when the camera is still (lower = smoother, more ghosting). */
    val currentWeight: Float = 0.1f,
    /** Weight of the new frame under motion. */
    val currentWeightMotion: Float = 0.25f,
    /** Left half of the screen shows plain bilinear upscaling for comparison. */
    val debugSplit: Boolean = false,
    /** Draw a small "DIH GSR" badge in the corner so it is obvious GSR is the active upscaler. */
    val badge: Boolean = true,
) {
    fun validated(): GsrConfig = copy(
        edgeThreshold255 = edgeThreshold255.coerceIn(1f, 32f),
        edgeSharpness = edgeSharpness.coerceIn(1f, 2f),
        currentWeight = currentWeight.coerceIn(0.02f, 1f),
        currentWeightMotion = currentWeightMotion.coerceIn(0.02f, 1f),
    )

    fun toDefines(): List<String> {
        val c = validated()
        fun f(v: Float) = String.format(Locale.ROOT, "%.6f", v)
        return listOf(
            "GSR_EDGE_THRESHOLD (${f(c.edgeThreshold255)} / 255.0)",
            "GSR_EDGE_SHARPNESS ${f(c.edgeSharpness)}",
            "GSR_USE_EDGE_DIRECTION ${if (c.useEdgeDirection) 1 else 0}",
            "GSR_TEMPORAL ${if (c.temporal) 1 else 0}",
            "GSR_CURRENT_WEIGHT ${f(c.currentWeight)}",
            "GSR_CURRENT_WEIGHT_MOTION ${f(c.currentWeightMotion)}",
            "GSR_DEBUG_SPLIT ${if (c.debugSplit) 1 else 0}",
            "GSR_BADGE ${if (c.badge) 1 else 0}",
        )
    }
}

/**
 * Builds the GSR fragment shader for a given game shader. The game's own `#version`, `#extension`,
 * `precision`, `uniform`, `in` and `out` declarations are kept verbatim so the shader interface
 * (names, types, precision, locations) is exactly what the engine binds; only the code changes.
 */
object GsrShader {
    class Result(val source: String, val temporal: Boolean, val warnings: List<String>)

    val REQUIRED = listOf(
        "s_InputFinalColor", "DisplayResolution", "RenderResolution",
        "ResolutionRatiosAndFPEpsilon", "SubPixelJitterAndValidHistory",
    )
    val REQUIRED_TEMPORAL = listOf(
        "s_InputTAAHistory", "s_InputBufferMotionVectors", "TAAUpscalingParameters", "RecipDisplayResolution",
    )

    /** Marker placed in generated shaders, used to recognise already patched files. */
    const val MARKER = "MCPE GSR"

    val body: String by lazy {
        val stream = GsrShader::class.java.getResourceAsStream("/gsr/sgsr_bedrock_body.glsl")
            ?: error("GSR shader resource missing from the build")
        stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    fun build(original: String, config: GsrConfig): Result {
        if (original.contains(MARKER)) {
            throw MaterialFormatException("This material is already patched with GSR. Use the game's original file.")
        }
        val warnings = ArrayList<String>()
        val decl = extractDeclarations(original)

        val versionLine = decl.directives.firstOrNull { it.startsWith("#version") }
        if (versionLine != null) {
            val v = Regex("""#\s*version\s+(\d+)""").find(versionLine)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            if (v < 300) throw MaterialFormatException("Shader uses GLSL version $v; GSR needs GLSL ES 3.0 or newer")
        }

        val declared = decl.declarations.flatMap { declaredNames(it) }.toSet()
        val missing = REQUIRED.filter { it !in declared }
        if (missing.isNotEmpty()) {
            throw MaterialFormatException("Game shader does not declare ${missing.joinToString()}; not the TAAU upscaler?")
        }
        var temporal = config.temporal
        val missingTemporal = REQUIRED_TEMPORAL.filter { it !in declared }
        if (temporal && missingTemporal.isNotEmpty()) {
            warnings += "Temporal mode disabled: game shader lacks ${missingTemporal.joinToString()}"
            temporal = false
        }

        val ins = decl.declarations.filter { it.startsWithQualifier("in") || it.startsWithQualifier("varying") }
        val uv = pickName(ins, Regex("""\bvec[24]\b"""), preferred = "v_texcoord0")
            ?: throw MaterialFormatException("Could not find the texture coordinate input of the game shader")
        val outs = decl.declarations.filter { it.startsWithQualifier("out") }
        val out = pickName(outs, Regex("""\bvec4\b"""), preferred = "bgfx_FragData0")
            ?: throw MaterialFormatException("Could not find the color output of the game shader")

        val sb = StringBuilder()
        if (versionLine != null) sb.append(versionLine).append('\n')
        decl.directives.filter { it.startsWith("#extension") }.forEach { sb.append(it).append('\n') }
        sb.append("// ").append(MARKER).append(": Snapdragon Game Super Resolution for Minecraft Bedrock\n")
        if (decl.declarations.none { it.startsWithQualifier("precision") && Regex("""\bfloat\b""").containsMatchIn(it) }) {
            sb.append("precision mediump float;\n")
        }
        decl.declarations.forEach { sb.append(it).append('\n') }
        sb.append("#define GSR_UV ").append(uv).append('\n')
        sb.append("#define GSR_OUT ").append(out).append('\n')
        config.copy(temporal = temporal).toDefines().forEach { sb.append("#define ").append(it).append('\n') }
        sb.append(body)
        return Result(sb.toString(), temporal, warnings)
    }

    private fun String.startsWithQualifier(q: String): Boolean {
        val s = replace(Regex("""^layout\s*\([^)]*\)\s*"""), "")
        return Regex("""^(?:(?:flat|smooth|noperspective|centroid|invariant|highp|mediump|lowp)\s+)*$q\b""").containsMatchIn(s)
    }

    private fun pickName(decls: List<String>, type: Regex, preferred: String): String? {
        val candidates = decls.filter { type.containsMatchIn(it) }.flatMap { declaredNames(it) }
        return candidates.firstOrNull { it == preferred } ?: candidates.firstOrNull()
    }

    /** Names declared by a single global declaration statement (handles `a, b[2]` lists and blocks). */
    internal fun declaredNames(decl: String): List<String> {
        val braceStart = decl.indexOf('{')
        if (braceStart >= 0) {
            // interface block: member names plus optional instance name
            val inner = decl.substring(braceStart + 1, decl.lastIndexOf('}'))
            return inner.split(';').mapNotNull { m -> lastIdentifier(m) } +
                listOfNotNull(lastIdentifier(decl.substring(decl.lastIndexOf('}') + 1)))
        }
        val stmt = decl.trimEnd(';').replace(Regex("""^layout\s*\([^)]*\)\s*"""), "")
        if (stmt.startsWith("precision")) return emptyList()
        // the first item's name is the last identifier before the first comma
        return stmt.split(',').mapNotNull { lastIdentifier(it) }
    }

    private fun lastIdentifier(s: String): String? =
        Regex("""([A-Za-z_][A-Za-z0-9_]*)\s*(?:\[[^\]]*\])?\s*$""").find(s.trim())?.groupValues?.get(1)

    internal class Declarations(val directives: List<String>, val declarations: List<String>)

    private val KEEP_QUALIFIERS = Regex(
        """^(?:layout\s*\(|precision\b|uniform\b|in\b|out\b|varying\b|flat\b|smooth\b|noperspective\b|centroid\b)"""
    )

    /**
     * Splits the top level of a GLSL source into `#version`/`#extension` directives and the global
     * interface declarations we want to keep. Function definitions and other code are dropped.
     */
    internal fun extractDeclarations(source: String): Declarations {
        val src = stripComments(source.replace("\r\n", "\n"))
        val directives = ArrayList<String>()
        val decls = ArrayList<String>()
        val stmt = StringBuilder()
        var i = 0
        var atLineStart = true
        while (i < src.length) {
            val c = src[i]
            if (atLineStart && stmt.isBlank() && c == '#') {
                // preprocessor directive at top level: keep #version and #extension only
                val end = src.indexOf('\n', i).let { if (it < 0) src.length else it }
                val line = src.substring(i, end).trim()
                val normalized = line.replace(Regex("""^#\s+"""), "#")
                if (normalized.startsWith("#version") || normalized.startsWith("#extension")) directives += normalized
                i = end
                continue
            }
            if (c == '\n') atLineStart = true else if (!c.isWhitespace()) atLineStart = false
            when (c) {
                ';' -> {
                    stmt.append(c)
                    addDeclaration(stmt.toString(), decls)
                    stmt.setLength(0)
                    i++
                }
                '{' -> {
                    // find matching brace
                    var depth = 0
                    var j = i
                    while (j < src.length) {
                        if (src[j] == '{') depth++
                        if (src[j] == '}') { depth--; if (depth == 0) break }
                        j++
                    }
                    val head = stmt.toString().trim()
                    if (head.contains(')') && !Regex("""^(layout|uniform|in|out|buffer)\b""").containsMatchIn(head)) {
                        // function definition: drop it entirely
                        stmt.setLength(0)
                        i = j + 1
                    } else {
                        // block (interface block / struct): keep through the terminating ';'
                        val semi = src.indexOf(';', j).let { if (it < 0) src.length - 1 else it }
                        stmt.append(src, i, semi + 1)
                        addDeclaration(stmt.toString(), decls)
                        stmt.setLength(0)
                        i = semi + 1
                    }
                }
                else -> {
                    stmt.append(c)
                    i++
                }
            }
        }
        return Declarations(directives, decls)
    }

    private fun addDeclaration(raw: String, out: MutableList<String>) {
        val s = raw.trim().replace(Regex("""\s+"""), " ")
        if (KEEP_QUALIFIERS.containsMatchIn(s)) out += s
    }

    private fun stripComments(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s.startsWith("//", i)) {
                while (i < s.length && s[i] != '\n') i++
            } else if (s.startsWith("/*", i)) {
                val end = s.indexOf("*/", i + 2)
                // keep line structure so directives stay at line starts
                val chunk = if (end < 0) s.substring(i) else s.substring(i, end + 2)
                chunk.forEach { if (it == '\n') sb.append('\n') }
                sb.append(' ')
                i = if (end < 0) s.length else end + 2
            } else {
                sb.append(s[i]); i++
            }
        }
        return sb.toString()
    }
}
