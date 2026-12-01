package com.mcpegsr.core

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

class GsrPatcherTest {

    @Test
    fun parsesFormatVersions25And26() {
        for (version in listOf(25L, 26L)) {
            val mat = MaterialBin.parse(MaterialFixture.build(version))
            assertEquals(version, mat.version)
            assertEquals("Upscaling", mat.name)
            assertEquals(listOf("Fallback", "TAAU"), mat.passes.map { it.name })
            assertEquals(2 + 2 * 3, mat.shaders.size)
            val taau = mat.shaders.filter { it.passName == "TAAU" && it.stage == "Fragment" }
            assertEquals(setOf("ESSL_310", "Vulkan"), taau.map { it.platform }.toSet())
            assertTrue(taau.first { it.platform == "ESSL_310" }.shader.uniformNames.contains("s_InputFinalColor"))
        }
    }

    @Test
    fun patchReplacesOnlyTaauTextFragments() {
        val original = MaterialFixture.build()
        val result = GsrPatcher.patch(original, GsrConfig())
        val before = MaterialBin.parse(original)
        val after = MaterialBin.parse(result.patched)

        assertEquals(2, result.patchedShaders.size)       // ESSL fragment in both variants
        assertEquals(2, result.skippedShaders.size)       // Vulkan fragment in both variants
        assertTrue(result.warnings.any { it.contains("binary shader format") })
        assertTrue(result.temporal)

        assertEquals(before.shaders.size, after.shaders.size)
        before.shaders.zip(after.shaders).forEach { (b, a) ->
            val shouldPatch = b.passName == "TAAU" && b.stage == "Fragment" && b.platform == "ESSL_310"
            if (shouldPatch) {
                assertTrue(a.shader.codeText.contains(GsrShader.MARKER))
                assertEquals(b.shader.uniformNames, a.shader.uniformNames)
                assertEquals(b.shader.hash, a.shader.hash)
            } else {
                assertArrayEquals("untouched shader changed: $b", b.shader.serialize(), a.shader.serialize())
            }
        }
        // bytes before the first patched blob are identical (header, buffers, uniforms, Fallback pass)
        val firstPatched = before.shaders.first { it.passName == "TAAU" && it.stage == "Fragment" }
        assertArrayEquals(
            original.copyOfRange(0, firstPatched.blobOffset),
            result.patched.copyOfRange(0, firstPatched.blobOffset),
        )
    }

    @Test
    fun bgfxShaderRoundTripsExactly() {
        val mat = MaterialBin.parse(MaterialFixture.build())
        for (s in mat.shaders) {
            val blob = mat.bytes.copyOfRange(s.blobOffset + 4, s.blobEnd)
            assertArrayEquals(blob, s.shader.serialize())
        }
        assertArrayEquals(mat.bytes, mat.withReplacedShaders(emptyMap()))
    }

    @Test
    fun generatedShaderKeepsGameInterface() {
        val src = GsrShader.build(MaterialFixture.TAAU_FRAGMENT_ESSL, GsrConfig()).source
        assertTrue(src.startsWith("#version 310 es\n"))
        assertTrue(src.contains("uniform highp sampler2D s_InputFinalColor;"))
        assertTrue(src.contains("layout(location = 0) out highp vec4 bgfx_FragData0;"))
        assertTrue(src.contains("#define GSR_UV v_texcoord0"))
        assertTrue(src.contains("#define GSR_OUT bgfx_FragData0"))
        assertFalse("helper function must be dropped", src.contains("helper("))
        assertEquals(1, Regex("""void main\(\)""").findAll(src).count())
    }

    @Test
    fun declarationExtractionHandlesCommentsBlocksAndNoVersion() {
        val tricky = """
            // leading comment with uniform word; and semicolon
            precision highp float;
            /* block
               comment */ uniform highp vec4 DisplayResolution, RenderResolution;
            uniform highp vec4 ResolutionRatiosAndFPEpsilon;
            layout(std140) uniform Extra { highp vec4 SubPixelJitterAndValidHistory; highp vec4 Other; };
            uniform highp sampler2D s_InputFinalColor;
            varying highp vec4 v_texcoord0;
            out mediump vec4 fragColor;
            highp float globalTmp;
            float f(float x) { if (x > 0.0) { return x; } return -x; }
            void main() { fragColor = vec4(f(1.0)); }
        """.trimIndent()
        val result = GsrShader.build(tricky, GsrConfig())
        assertFalse(result.temporal) // TAA inputs are missing
        assertTrue(result.warnings.single().contains("Temporal mode disabled"))
        assertFalse(result.source.lineSequence().any { it.trimStart().startsWith("#version") })
        assertTrue(result.source.contains("uniform highp vec4 DisplayResolution, RenderResolution;"))
        assertTrue(result.source.contains("#define GSR_UV v_texcoord0"))
        assertTrue(result.source.contains("#define GSR_OUT fragColor"))
        assertFalse(result.source.contains("globalTmp"))
    }

    @Test
    fun rejectsAlreadyPatchedAndWrongMaterials() {
        val once = GsrPatcher.patch(MaterialFixture.build(), GsrConfig()).patched
        val e = assertThrows(MaterialFormatException::class.java) { GsrPatcher.patch(once, GsrConfig()) }
        assertTrue(e.message!!.contains("already patched"))

        val notTaau = MaterialFixture.build(taauFragment = MaterialFixture.FALLBACK_FRAGMENT_ESSL)
        assertThrows(MaterialFormatException::class.java) { GsrPatcher.patch(notTaau, GsrConfig()) }
    }

    @Test
    fun corruptInputFailsCleanly() {
        val good = MaterialFixture.build()
        for (cut in listOf(0, 7, 40, good.size / 2, good.size - 1)) {
            assertThrows(MaterialFormatException::class.java) { MaterialBin.parse(good.copyOfRange(0, cut)) }
        }
        val badVersion = good.copyOf().also { it[8 + 4 + MaterialBin.DEFINITION.length] = 99 }
        val e = assertThrows(MaterialFormatException::class.java) { MaterialBin.parse(badVersion) }
        assertTrue(e.message!!.contains("version 99"))
    }

    @Test
    fun mcpackContainsManifestAndMaterial() {
        val result = GsrPatcher.patch(MaterialFixture.build(), GsrConfig(temporal = false, debugSplit = true))
        val pack = McpackWriter.write(result.patched, GsrConfig(temporal = false, debugSplit = true), 42, "1.26.66")
        val entries = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(pack)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                entries[e.name] = zip.readBytes()
            }
        }
        assertEquals(setOf("manifest.json", "renderer/materials/Upscaling.material.bin", "pack_icon.png", "LICENSE-SGSR.txt"), entries.keys)
        assertArrayEquals(result.patched, entries["renderer/materials/Upscaling.material.bin"])
        val manifest = JSONObject(String(entries["manifest.json"]!!))
        assertEquals(2, manifest.getInt("format_version"))
        val header = manifest.getJSONObject("header")
        assertEquals(McpackWriter.PACK_UUID, header.getString("uuid"))
        assertEquals(42, header.getJSONArray("version").getInt(2))
        assertTrue(header.getString("description").contains("split screen"))
        assertEquals("resources", manifest.getJSONArray("modules").getJSONObject(0).getString("type"))
    }

    @Test
    fun findsMaterialInsideApk() {
        val apk = File.createTempFile("fake", ".apk")
        try {
            java.util.zip.ZipOutputStream(apk.outputStream()).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("assets/resource_packs/vanilla/renderer/materials/Upscaling.material.bin"))
                zip.write(byteArrayOf(1, 2, 3)); zip.closeEntry()
                zip.putNextEntry(java.util.zip.ZipEntry("assets/renderer/materials/Upscaling.material.bin"))
                zip.write(MaterialFixture.build()); zip.closeEntry()
            }
            val bytes = GameFiles.fromApk(apk)
            assertNotNull(bytes)
            assertEquals("Upscaling", MaterialBin.parse(bytes!!).name)
            assertArrayEquals(bytes, GameFiles.fromZipStream(apk.inputStream()))
        } finally {
            apk.delete()
        }
    }

    @Test
    fun cliPatchesMaterialAndWritesPack() {
        val dir = kotlin.io.path.createTempDirectory("gsr-cli").toFile()
        try {
            val input = File(dir, "Upscaling.material.bin").apply { writeBytes(MaterialFixture.build()) }
            val pack = File(dir, "out.mcpack")
            val shader = File(dir, "gsr.frag")
            main(arrayOf(input.path, pack.path, "--spatial", "--sharpness=1.5", "--dump-shader=${shader.path}"))
            val names = ZipInputStream(pack.inputStream()).use { z ->
                generateSequence { z.nextEntry }.map { it.name }.toList()
            }
            assertTrue(names.contains("renderer/materials/Upscaling.material.bin"))
            val src = shader.readText()
            assertTrue(src.contains("#define GSR_TEMPORAL 0"))
            assertTrue(src.contains("#define GSR_EDGE_SHARPNESS 1.500000"))

            val bin = File(dir, "patched.material.bin")
            main(arrayOf(input.path, bin.path))
            assertEquals(2, MaterialBin.parse(bin.readBytes()).shaders.count { it.shader.codeText.contains(GsrShader.MARKER) })
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- shader compiles with the Khronos reference compiler (skipped if not installed) ----

    private fun glslang(): String? = listOf("/usr/bin/glslangValidator", "/usr/local/bin/glslangValidator")
        .firstOrNull { File(it).canExecute() }

    private fun assertCompiles(source: String, label: String) {
        val tool = glslang()
        assumeTrue("glslangValidator not installed", tool != null)
        val f = File.createTempFile("gsr", ".frag")
        try {
            f.writeText(source)
            val p = ProcessBuilder(tool, "-S", "frag", f.path).redirectErrorStream(true).start()
            val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
            assertTrue("timeout", p.waitFor(60, TimeUnit.SECONDS))
            assertEquals("$label failed to compile:\n$out", 0, p.exitValue())
        } finally {
            f.delete()
        }
    }

    @Test
    fun allConfigurationsCompileAsEssl310And300() {
        val configs = listOf(
            GsrConfig(),
            GsrConfig(temporal = false),
            GsrConfig(useEdgeDirection = false),
            GsrConfig(debugSplit = true, edgeSharpness = 1.3f, edgeThreshold255 = 4f, currentWeight = 0.2f),
        )
        for (cfg in configs) {
            val src = GsrShader.build(MaterialFixture.TAAU_FRAGMENT_ESSL, cfg).source
            assertCompiles(src, "$cfg (310 es)")
            assertCompiles(src.replaceFirst("#version 310 es", "#version 300 es"), "$cfg (300 es)")
        }
    }

    /** Optional: run against a real decompiled TAAU shader, -Dgsr.vanillaTaau=/path/TAAU.Fragment.glsl */
    @Test
    fun realGameShaderIfProvided() {
        val path = System.getProperty("gsr.vanillaTaau")
        assumeTrue("no vanilla shader provided", !path.isNullOrBlank() && File(path).isFile)
        val result = GsrShader.build(File(path).readText(), GsrConfig())
        assertTrue(result.temporal)
        assertTrue(result.warnings.isEmpty())
        assertCompiles(result.source, "real TAAU")
    }
}
