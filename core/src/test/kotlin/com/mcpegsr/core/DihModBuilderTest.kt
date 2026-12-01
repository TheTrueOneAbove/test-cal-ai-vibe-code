package com.mcpegsr.core

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.ByteArrayInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

class DihModBuilderTest {

    private val fakeElf = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1, 0) + ByteArray(64)

    private fun unzip(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                assertEquals("${e.name} must be stored", ZipEntry.STORED, e.method)
                out[e.name] = z.readBytes()
            }
        }
        return out
    }

    private fun shaderPackZip(name: String, root: String = "", extra: Map<String, ByteArray> = emptyMap()): ByteArray {
        val zip = ZipBuilder()
            .file("${root}manifest.json", """{"format_version":2,"header":{"name":"§c$name","uuid":"x","version":[1,0,0]},"modules":[]}""".toByteArray())
            .file("${root}renderer/materials/RenderChunk.material.bin", MaterialFixture.build())
            .file("${root}renderer/materials/Sky.material.bin", MaterialFixture.build(version = 25))
            .file("${root}subpacks/alt/renderer/materials/Clouds.material.bin", MaterialFixture.build())
            .file("${root}textures/blocks/stone.png", byteArrayOf(1, 2, 3))
        extra.forEach { (k, v) -> zip.file(root + k, v) }
        return zip.build()
    }

    @Test
    fun fnvMatchesNativeModReferenceVector() {
        // same vector as mod/test/test_main.cpp
        assertEquals(0xa430d84680aabd0bUL.toLong(), fnv1a64("hello".toByteArray()))
        assertEquals(0xcbf29ce484222325UL.toLong(), fnv1a64(ByteArray(0)))
    }

    @Test
    fun readsShaderPackMaterialsAndName() {
        val pack = ShaderPacks.read(
            shaderPackZip("Newb X Legacy", extra = mapOf("renderer/materials/Broken.material.bin" to byteArrayOf(1, 2, 3))),
            "newb.mcpack",
        )
        assertEquals("Newb X Legacy", pack.name)
        assertEquals(setOf("RenderChunk.material.bin", "Sky.material.bin"), pack.materials.keys)
        assertTrue("subpack variants are ignored", "Clouds.material.bin" !in pack.materials)
        assertTrue(pack.warnings.single().startsWith("skipped Broken.material.bin"))
    }

    @Test
    fun readsPacksWithATopFolderAndSingleMaterials() {
        val nested = ShaderPacks.read(shaderPackZip("Nested", root = "MyShader/"), "nested.zip")
        assertEquals("Nested", nested.name)
        assertEquals(2, nested.materials.size)

        val single = ShaderPacks.read(MaterialFixture.build(), "RenderChunk.material.bin")
        assertEquals(setOf("RenderChunk.material.bin"), single.materials.keys)

        val notShader = ZipBuilder().file("manifest.json", "{}".toByteArray()).file("textures/a.png", ByteArray(3)).build()
        val e = assertThrows(MaterialFormatException::class.java) { ShaderPacks.read(notShader, "textures.mcpack") }
        assertTrue(e.message!!.contains("not a shader pack"))
        assertThrows(MaterialFormatException::class.java) { ShaderPacks.read(ByteArray(10), "junk.zip") }
    }

    @Test
    fun buildsLevipackWithConfigManifestAndMaterials() {
        val vanilla = MaterialFixture.build()
        val gsr = GsrPatcher.patch(vanilla, GsrConfig())
        val packA = ShaderPack("Pack A", mapOf("RenderChunk.material.bin" to byteArrayOf(1), "Sky.material.bin" to byteArrayOf(2)), emptyList())
        val packB = ShaderPack("Pack B", mapOf("RenderChunk.material.bin" to byteArrayOf(3), "Upscaling.material.bin" to byteArrayOf(4)), emptyList())

        val result = DihModBuilder.build(fakeElf, listOf(packA, packB), DihModBuilder.Gsr(gsr.patched, vanilla), "1.1.0")
        val files = unzip(result.levipack)

        assertEquals(
            setOf("manifest.json", "libdihclient.so", "dih.cfg", "README.txt", "LICENSE-SGSR.txt", "materials/",
                "materials/RenderChunk.material.bin", "materials/Sky.material.bin", "materials/Upscaling.material.bin"),
            files.keys,
        )
        assertArrayEquals(fakeElf, files["libdihclient.so"])
        assertArrayEquals("later pack wins", byteArrayOf(3), files["materials/RenderChunk.material.bin"])
        assertArrayEquals(byteArrayOf(2), files["materials/Sky.material.bin"])
        assertArrayEquals("GSR wins over a pack's Upscaling", gsr.patched, files["materials/Upscaling.material.bin"])
        assertEquals(2, result.warnings.size)

        val manifest = JSONObject(String(files["manifest.json"]!!))
        assertEquals("preload-native", manifest.getString("type"))
        assertEquals("libdihclient.so", manifest.getString("entry"))
        assertEquals("1.1.0", manifest.getString("version"))

        // exact line format the native mod parses (see mod/src/asset_override.cpp parseConfig)
        val cfg = String(files["dih.cfg"]!!)
        val expectFnv = String.format("%016x", fnv1a64(vanilla))
        assertTrue(cfg, cfg.lines().contains(
            "override Upscaling.material.bin file=materials/Upscaling.material.bin label=Snapdragon_GSR " +
                "expect_size=${vanilla.size} expect_fnv=$expectFnv"
        ))
        assertTrue(cfg.lines().contains("override RenderChunk.material.bin file=materials/RenderChunk.material.bin label=Pack_B"))
        assertTrue(cfg.lines().contains("override Sky.material.bin file=materials/Sky.material.bin label=Pack_A"))
        assertTrue(cfg.lines().contains("version 1"))
    }

    @Test
    fun shaderPacksOnlyAndValidation() {
        val pack = ShaderPack("Newb", mapOf("RenderChunk.material.bin" to byteArrayOf(9)), emptyList())
        val result = DihModBuilder.build(fakeElf, listOf(pack), null, "1.1.0")
        assertFalse(result.config.contains("expect_"))
        assertThrows(IllegalArgumentException::class.java) { DihModBuilder.build(fakeElf, emptyList(), null, "1") }
        assertThrows(IllegalArgumentException::class.java) { DihModBuilder.build(byteArrayOf(1, 2, 3, 4, 5), listOf(pack), null, "1") }
    }

    /**
     * Writes an installed Dih Client mod (built by the real builder around a host-built native mod)
     * plus the matching "APK assets" for mod/test/run_e2e.sh. Runs only when -Ddih.e2e.lib is set.
     */
    @Test
    fun writeEndToEndFixture() {
        val lib = System.getProperty("dih.e2e.lib").orEmpty()
        val out = System.getProperty("dih.e2e.out").orEmpty()
        assumeTrue("set -Ddih.e2e.lib and -Ddih.e2e.out", lib.isNotBlank() && out.isNotBlank())
        val dir = File(out).apply { deleteRecursively(); mkdirs() }

        val vanilla = MaterialFixture.build()
        val gsr = GsrPatcher.patch(vanilla, GsrConfig())
        val pack = ShaderPacks.read(shaderPackZip("Newb X"), "newb.mcpack")
        val result = DihModBuilder.build(File(lib).readBytes(), listOf(pack), DihModBuilder.Gsr(gsr.patched, vanilla), "e2e")

        val modRoot = File(dir, "mods/dih-client")
        for ((name, data) in unzip(result.levipack)) {
            if (name.endsWith("/")) File(modRoot, name).mkdirs() else File(modRoot, name).apply { parentFile.mkdirs() }.writeBytes(data)
        }
        val assets = File(dir, "assets/renderer/materials").apply { mkdirs() }
        File(assets, "Upscaling.material.bin").writeBytes(vanilla)
        File(assets, "RenderChunk.material.bin").writeBytes("VANILLA-RC".toByteArray())
        File(dir, "expect-upscaling.bin").writeBytes(gsr.patched)
        File(dir, "expect-renderchunk.bin").writeBytes(pack.materials.getValue("RenderChunk.material.bin"))
    }

    @Test
    fun badgeDefineAndShaderCompiles() {
        val src = GsrShader.build(MaterialFixture.TAAU_FRAGMENT_ESSL, GsrConfig(badge = true)).source
        assertTrue(src.contains("#define GSR_BADGE 1"))
        val off = GsrShader.build(MaterialFixture.TAAU_FRAGMENT_ESSL, GsrConfig(badge = false)).source
        assertTrue(off.contains("#define GSR_BADGE 0"))
    }
}
