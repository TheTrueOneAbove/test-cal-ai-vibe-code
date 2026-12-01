package com.mcpegsr.core

import java.io.File
import java.util.Properties
import java.util.UUID

/**
 * Imported shader packs, stored in the app's private files:
 * `shaders/<id>/pack.properties` (name, enabled, order) and `shaders/<id>/materials/`.
 */
class ShaderLibrary(private val root: File) {

    data class Entry(val id: String, val name: String, val materials: List<String>, val enabled: Boolean, val order: Int)

    init {
        root.mkdirs()
    }

    fun list(): List<Entry> = (root.listFiles() ?: emptyArray())
        .filter { it.isDirectory }
        .mapNotNull { dir -> readEntry(dir) }
        .sortedBy { it.order }

    /** Parses and stores a pack. Returns the entry and any warnings about skipped files. */
    fun import(bytes: ByteArray, fileName: String): Pair<Entry, List<String>> {
        val pack = ShaderPacks.read(bytes, fileName)
        val id = UUID.randomUUID().toString().take(8)
        val dir = File(root, id)
        val mats = File(dir, "materials").apply { mkdirs() }
        pack.materials.forEach { (name, data) -> File(mats, name).writeBytes(data) }
        val order = (list().maxOfOrNull { it.order } ?: 0) + 1
        writeProps(dir, pack.name, enabled = true, order = order)
        return readEntry(dir)!! to pack.warnings
    }

    fun setEnabled(id: String, enabled: Boolean) = update(id) { it.copy(enabled = enabled) }

    /** Moves a pack up (-1) or down (+1); packs lower in the list win conflicts. */
    fun move(id: String, delta: Int) {
        val entries = list().toMutableList()
        val i = entries.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in entries.indices) return
        entries.add(j, entries.removeAt(i))
        entries.forEachIndexed { index, e -> writeProps(File(root, e.id), e.name, e.enabled, index + 1) }
    }

    fun delete(id: String) {
        File(root, id).deleteRecursively()
    }

    /** Enabled packs in priority order (later wins). */
    fun enabledPacks(): List<ShaderPack> = list().filter { it.enabled }.map { e ->
        val mats = File(root, "${e.id}/materials")
        ShaderPack(e.name, e.materials.associateWith { File(mats, it).readBytes() }, emptyList())
    }

    private fun update(id: String, change: (Entry) -> Entry) {
        val e = list().firstOrNull { it.id == id } ?: return
        val n = change(e)
        writeProps(File(root, id), n.name, n.enabled, n.order)
    }

    private fun readEntry(dir: File): Entry? {
        val propsFile = File(dir, "pack.properties")
        if (!propsFile.isFile) return null
        val p = Properties().apply { propsFile.inputStream().use { load(it) } }
        val mats = File(dir, "materials").list()?.filter { it.endsWith(".material.bin") }?.sorted() ?: emptyList()
        return Entry(
            id = dir.name,
            name = p.getProperty("name", dir.name),
            materials = mats,
            enabled = p.getProperty("enabled", "true").toBoolean(),
            order = p.getProperty("order", "0").toIntOrNull() ?: 0,
        )
    }

    private fun writeProps(dir: File, name: String, enabled: Boolean, order: Int) {
        val p = Properties()
        p.setProperty("name", name)
        p.setProperty("enabled", enabled.toString())
        p.setProperty("order", order.toString())
        File(dir, "pack.properties").outputStream().use { p.store(it, "Dih Client shader pack") }
    }
}
