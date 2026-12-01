package com.mcpegsr.app

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mcpegsr.core.DihModBuilder
import com.mcpegsr.core.GameFiles
import com.mcpegsr.core.GsrConfig
import com.mcpegsr.core.GsrPatcher
import com.mcpegsr.core.MaterialBin
import com.mcpegsr.core.MaterialFormatException
import com.mcpegsr.core.McpackWriter
import com.mcpegsr.core.ShaderLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

class GsrViewModel(app: Application) : AndroidViewModel(app) {

    data class Source(val label: String, val detail: String)

    data class BuildResult(
        val file: File,
        val kind: Kind,
        val lines: List<String>,
        val warnings: List<String>,
        val gpu: GlCheck.Report?,
    ) {
        enum class Kind { MOD, MCPACK }
    }

    data class UiState(
        val minecraft: MinecraftLocator.Installed? = null,
        val leviLauncherInstalled: Boolean = false,
        val source: Source? = null,
        val shaders: List<ShaderLibrary.Entry> = emptyList(),
        val gsrEnabled: Boolean = true,
        val config: GsrConfig = GsrConfig(),
        val renderScale: Float = 0.5f,
        val busy: Boolean = false,
        val error: String? = null,
        val notice: String? = null,
        val build: BuildResult? = null,
        val previewError: String? = null,
    )

    private val prefs = app.getSharedPreferences("gsr", Context.MODE_PRIVATE)
    private val shaders = ShaderLibrary(File(app.filesDir, "shaders"))
    private val _state = MutableStateFlow(
        UiState(config = loadConfig(), gsrEnabled = prefs.getBoolean("gsrEnabled", true), shaders = shaders.list())
    )
    val state: StateFlow<UiState> = _state

    private var material: ByteArray? = null

    init {
        refreshInstalledApps()
    }

    fun refreshInstalledApps() {
        val pm = getApplication<Application>().packageManager
        val levi = try {
            pm.getPackageInfo(LEVILAUNCHER_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        _state.update { it.copy(minecraft = MinecraftLocator.find(pm), leviLauncherInstalled = levi) }
    }

    // ---------------------------------------------------------------- game file (base for GSR)

    fun loadFromInstalled() = runBusy {
        val mc = _state.value.minecraft ?: throw MaterialFormatException("Minecraft is not installed")
        val bytes = MinecraftLocator.readMaterial(mc)
            ?: throw MaterialFormatException(
                "Could not read ${GsrPatcher.MATERIAL_FILE} from the installed Minecraft. Pick the APK or the file manually instead."
            )
        accept(bytes, "Installed Minecraft ${mc.versionName ?: ""}".trim())
    }

    fun loadFromUri(uri: Uri) = runBusy {
        val app = getApplication<Application>()
        val name = displayName(uri) ?: uri.lastPathSegment ?: "file"
        val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
            if (name.endsWith(".material.bin", ignoreCase = true)) input.readBytes()
            else GameFiles.fromZipStream(input) ?: throw MaterialFormatException("No ${GsrPatcher.MATERIAL_FILE} inside $name")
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
            it.copy(source = Source(label, "${mat.name} · format v${mat.version} · $taau TAAU shader(s) · $platforms"), build = null)
        }
    }

    // ---------------------------------------------------------------- shader packs

    fun importShader(uri: Uri) = runBusy {
        val app = getApplication<Application>()
        val name = displayName(uri) ?: uri.lastPathSegment ?: "shader.mcpack"
        val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw MaterialFormatException("Could not open $name")
        val (entry, warnings) = shaders.import(bytes, name)
        val notice = "Added ${entry.name} (${entry.materials.size} material file(s))" +
            if (warnings.isNotEmpty()) "\n" + warnings.joinToString("\n") else ""
        _state.update { it.copy(shaders = shaders.list(), notice = notice, build = null) }
    }

    fun setShaderEnabled(id: String, enabled: Boolean) {
        shaders.setEnabled(id, enabled)
        _state.update { it.copy(shaders = shaders.list(), build = null) }
    }

    fun moveShader(id: String, delta: Int) {
        shaders.move(id, delta)
        _state.update { it.copy(shaders = shaders.list(), build = null) }
    }

    fun deleteShader(id: String) {
        shaders.delete(id)
        _state.update { it.copy(shaders = shaders.list(), build = null) }
    }

    // ---------------------------------------------------------------- GSR settings

    fun setGsrEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("gsrEnabled", enabled).apply()
        _state.update { it.copy(gsrEnabled = enabled, build = null) }
    }

    fun updateConfig(config: GsrConfig) {
        _state.update { it.copy(config = config, build = null) }
        saveConfig(config)
    }

    fun resetConfig() = updateConfig(GsrConfig())
    fun updateRenderScale(scale: Float) = _state.update { it.copy(renderScale = scale) }
    fun reportPreviewError(message: String) = _state.update { it.copy(previewError = message) }
    fun dismissError() = _state.update { it.copy(error = null) }
    fun dismissNotice() = _state.update { it.copy(notice = null) }

    // ---------------------------------------------------------------- build

    /** Builds dih-client.levipack: the native mod + enabled shader packs + GSR. */
    fun buildMod() = runBusy {
        val s = _state.value
        val packs = shaders.enabledPacks()
        val lines = ArrayList<String>()
        val warnings = ArrayList<String>()
        var gpu: GlCheck.Report? = null

        var gsr: DihModBuilder.Gsr? = null
        if (s.gsrEnabled) {
            val vanilla = material ?: throw MaterialFormatException(
                "GSR is on: load the game file in step 1 first (or turn GSR off to install only shaders)"
            )
            val patch = GsrPatcher.patch(vanilla, s.config)
            gpu = GlCheck.compileFragmentShaders(patch.generatedSources)
            if (!gpu.ok) throw MaterialFormatException("The GSR shader did not compile on ${gpu.renderer}:\n${gpu.log}")
            warnings += patch.warnings
            gsr = DihModBuilder.Gsr(patch.patched, vanilla)
        }
        if (gsr == null && packs.isEmpty()) throw MaterialFormatException("Turn on GSR or at least one shader pack first")

        val app = getApplication<Application>()
        val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "dev"
        val result = DihModBuilder.build(nativeModLibrary(), packs, gsr, version)
        warnings += result.warnings
        result.materials.forEach { (name, label) -> lines += "$name  ←  $label" }

        val file = outputFile(DihModBuilder.MOD_FILE_NAME)
        file.writeBytes(result.levipack)
        _state.update { it.copy(build = BuildResult(file, BuildResult.Kind.MOD, lines, warnings, gpu)) }
    }

    /** Old route: GSR only, as a resource pack for MaterialBinLoader-patched Minecraft. */
    fun buildMcpack() = runBusy {
        val vanilla = material ?: throw MaterialFormatException("Load the game file in step 1 first")
        val config = _state.value.config
        val patch = GsrPatcher.patch(vanilla, config)
        val gpu = GlCheck.compileFragmentShaders(patch.generatedSources)
        if (!gpu.ok) throw MaterialFormatException("The GSR shader did not compile on ${gpu.renderer}:\n${gpu.log}")
        val file = outputFile("Snapdragon_GSR.mcpack")
        file.writeBytes(McpackWriter.write(patch.patched, config, McpackWriter.timeBasedVersion(), _state.value.minecraft?.versionName))
        _state.update {
            it.copy(build = BuildResult(file, BuildResult.Kind.MCPACK, listOf("Upscaling.material.bin  ←  Snapdragon GSR"), patch.warnings, gpu))
        }
    }

    private fun outputFile(name: String): File {
        val dir = File(getApplication<Application>().cacheDir, "packs").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        return File(dir, name)
    }

    /** The arm64 native mod is built into this APK (lib/arm64-v8a/libdihclient.so). */
    private fun nativeModLibrary(): ByteArray {
        val info = getApplication<Application>().applicationInfo
        File(info.nativeLibraryDir ?: "", DihModBuilder.ENTRY).takeIf { it.canRead() }?.let { return it.readBytes() }
        val apks = listOfNotNull(info.sourceDir) + (info.splitSourceDirs?.toList() ?: emptyList())
        for (apk in apks) {
            ZipFile(apk).use { zip ->
                zip.getEntry("lib/arm64-v8a/${DihModBuilder.ENTRY}")?.let { e -> return zip.getInputStream(e).use { it.readBytes() } }
            }
        }
        throw MaterialFormatException("This Dih Client build has no arm64 mod library (it only runs on 64-bit ARM phones)")
    }

    private fun runBusy(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.Default) { block() }
            } catch (e: MaterialFormatException) {
                _state.update { it.copy(error = e.message) }
            } catch (e: IllegalArgumentException) {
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
            badge = prefs.getBoolean("badge", d.badge),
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
            .putBoolean("badge", c.badge)
            .apply()
    }

    companion object {
        const val LEVILAUNCHER_PACKAGE = "org.levimc.launcher"
        const val LEVILAUNCHER_URL = "https://github.com/LiteLDev/LeviLauncher-Android/releases"
    }
}
