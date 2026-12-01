package com.mcpegsr.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class ShaderLibraryTest {
    private fun pack(name: String, vararg materials: String): ByteArray {
        val zip = ZipBuilder().file("manifest.json", """{"header":{"name":"$name"}}""".toByteArray())
        materials.forEach { zip.file("renderer/materials/$it", MaterialFixture.build()) }
        return zip.build()
    }

    @Test
    fun importToggleReorderDeleteAndPriority() {
        val root = Files.createTempDirectory("shaders").toFile()
        try {
            val lib = ShaderLibrary(root)
            val (a, warnA) = lib.import(pack("Alpha", "RenderChunk.material.bin", "Sky.material.bin"), "alpha.mcpack")
            val (b, _) = lib.import(pack("Beta", "RenderChunk.material.bin"), "beta.zip")
            assertTrue(warnA.isEmpty())
            assertEquals(listOf("Alpha", "Beta"), lib.list().map { it.name })
            assertEquals(listOf("RenderChunk.material.bin", "Sky.material.bin"), lib.list().first().materials)

            // later pack wins in the built mod
            val fakeElf = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1, 0)
            var built = DihModBuilder.build(fakeElf, lib.enabledPacks(), null, "t")
            assertEquals("Beta", built.materials["RenderChunk.material.bin"])

            lib.move(b.id, -1)
            assertEquals(listOf("Beta", "Alpha"), lib.list().map { it.name })
            built = DihModBuilder.build(fakeElf, lib.enabledPacks(), null, "t")
            assertEquals("Alpha", built.materials["RenderChunk.material.bin"])

            lib.setEnabled(a.id, false)
            assertEquals(listOf("Beta"), lib.enabledPacks().map { it.name })
            assertArrayEquals(MaterialFixture.build(), lib.enabledPacks().single().materials["RenderChunk.material.bin"])

            lib.delete(b.id)
            assertEquals(listOf("Alpha"), lib.list().map { it.name })
            assertTrue(lib.enabledPacks().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }
}
