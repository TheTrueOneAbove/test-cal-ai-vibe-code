package com.mcpegsr.app

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mcpegsr.core.GameFiles
import com.mcpegsr.core.GsrConfig
import com.mcpegsr.core.GsrPatcher
import com.mcpegsr.core.MaterialBin
import com.mcpegsr.core.MaterialFormatException
import com.mcpegsr.core.McpackWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class GsrViewModel(app: Application) : AndroidViewModel(app) {

    data class Source(val label: String, val detail: String)

    data class PackResult(
        val file: File,
        val patchedCount: Int,
        val warnings: List<String>,
        val gpu: GlCheck.Report,
    )

    data class UiState(
        val minecraft: MinecraftLocator.Installed? = null,
        val source: Source? = null,
        val config: GsrConfig = GsrConfig(),
        val renderScale: Float = 0.5f,
        val busy: Boolean = false,
        val error: String? = null,
        val pack: PackResult? = null,
        val previewError: String? = null,
    )

    private val prefs = app.getSharedPreferences("gsr", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(UiState(config = loadConfig()))
    val state: StateFlow<UiState> = _state

    private var material: ByteArray? = null

    init {
        refreshMinecraft()
    }

    fun refreshMinecraft() {
        _state.update { it.copy(minecraft = MinecraftLocator.find(getApplication<Application>().packageManager)) }
    }

    fun loadFromInstalled() = runBusy {
        val mc = _state.value.minecraft ?: throw MaterialFormatException("Minecraft is not installed")
        val bytes = MinecraftLocator.readMaterial(mc)
            ?: throw MaterialFormatException(
                "Could not read ${GsrPatcher.MATERIAL_FILE} from the installed Minecraft. " +
                    "Pick the APK or the file manually instead."
            )
        accept(bytes, "Installed Minecraft ${mc.versionName ?: ""}".trim())
    }

    fun loadFromUri(uri: Uri) = runBusy {
        val app = getApplication<Application>()
        val name = displayName(uri) ?: uri.lastPathSegment ?: "file"
        val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
            if (name.endsWith(".material.bin", ignoreCase = true)) input.readBytes()
            else GameFiles.fromZipStream(input)
                ?: throw MaterialFormatException("No ${GsrPatcher.MATERIAL_FILE} inside $name")
        } ?: throw MaterialFormatException("Could not open $name")
        accept(bytes, name)
    }

    private fun accept(bytes: ByteArray, label: String) {
        val mat = MaterialBin.parse(bytes)
        val taau = mat.shaders.count { it.passName == GsrPatcher.TAAU_PASS && it.stage == "Fragment" }
        if (mat.name != "Upscaling" || taau == 0) {
            throw MaterialFormatException("\"${mat.name}\" is not the Upscaling material (no TAAU pass)")
        }
        val platforms = mat.shaders.map { it.platform }.distinct().joinToString()
        material = bytes
        _state.update {
            it.copy(
                source = Source(label, "${mat.name} · format v${mat.version} · $taau TAAU shader(s) · $platforms"),
                pack = null,
            )
        }
    }

    fun updateConfig(config: GsrConfig) {
        _state.update { it.copy(config = config, pack = null) }
        saveConfig(config)
    }

    fun updateRenderScale(scale: Float) = _state.update { it.copy(renderScale = scale) }

    fun resetConfig() = updateConfig(GsrConfig())

    fun reportPreviewError(message: String) = _state.update { it.copy(previewError = message) }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun buildPack() = runBusy {
        val bytes = material ?: throw MaterialFormatException("Load Minecraft's ${GsrPatcher.MATERIAL_FILE} first")
        val config = _state.value.config
        val result = GsrPatcher.patch(bytes, config)
        val gpu = GlCheck.compileFragmentShaders(result.generatedSources)
        if (!gpu.ok) {
            throw MaterialFormatException("The GSR shader did not compile on ${gpu.renderer}:\n${gpu.log}")
        }
        val dir = File(getApplication<Application>().cacheDir, "packs").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "Snapdragon_GSR.mcpack")
        file.writeBytes(
            McpackWriter.write(result.patched, config, McpackWriter.timeBasedVersion(), _state.value.minecraft?.versionName)
        )
        _state.update { it.copy(pack = PackResult(file, result.patchedShaders.size, result.warnings, gpu)) }
    }

    private fun runBusy(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.Default) { block() }
            } catch (e: MaterialFormatException) {
                _state.update { it.copy(error = e.message) }
            } catch (e: Exception) {
                _state.update { it.copy(error = "${e.javaClass.simpleName}: ${e.message}") }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    private fun displayName(uri: Uri): String? =
        getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun loadConfig(): GsrConfig {
        val d = GsrConfig()
        return GsrConfig(
            edgeThreshold255 = prefs.getFloat("threshold", d.edgeThreshold255),
            edgeSharpness = prefs.getFloat("sharpness", d.edgeSharpness),
            useEdgeDirection = prefs.getBoolean("edgeDir", d.useEdgeDirection),
            temporal = prefs.getBoolean("temporal", d.temporal),
            currentWeight = prefs.getFloat("weight", d.currentWeight),
            currentWeightMotion = prefs.getFloat("weightMotion", d.currentWeightMotion),
            debugSplit = prefs.getBoolean("split", d.debugSplit),
        )
    }

    private fun saveConfig(c: GsrConfig) {
        prefs.edit()
            .putFloat("threshold", c.edgeThreshold255)
            .putFloat("sharpness", c.edgeSharpness)
            .putBoolean("edgeDir", c.useEdgeDirection)
            .putBoolean("temporal", c.temporal)
            .putFloat("weight", c.currentWeight)
            .putFloat("weightMotion", c.currentWeightMotion)
            .putBoolean("split", c.debugSplit)
            .apply()
    }
}
