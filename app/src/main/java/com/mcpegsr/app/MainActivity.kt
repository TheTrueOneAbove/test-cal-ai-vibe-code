package com.mcpegsr.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mcpegsr.core.GsrConfig
import java.io.File
import java.util.Locale

private val Accent = Color(0xFFE23C32)
private val Good = Color(0xFF7BD88F)
private val Muted = Color(0xFF9AA5B1)
private val Warn = Color(0xFFE8C15A)

class MainActivity : ComponentActivity() {
    private val vm: GsrViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent,
                    secondary = Color(0xFF5CAA3C),
                    background = Color(0xFF101418),
                    surface = Color(0xFF101418),
                    surfaceVariant = Color(0xFF1B2229),
                )
            ) {
                DihScreen(vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshInstalledApps()
    }
}

@Composable
private fun DihScreen(vm: GsrViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val pickGame = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.loadFromUri(uri)
    }
    val pickShader = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importShader(uri)
    }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val file = state.build?.file
        if (uri != null && file != null) copyTo(context, file, uri)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Dih Client", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color.White)
        Text(
            "Minecraft Bedrock client for Android. Adds RenderDragon shader support and Snapdragon GSR " +
                "upscaling to Minecraft, running through LeviLauncher.",
            color = Color(0xFFB8C2CC),
        )

        LauncherCard(state)
        GameCard(state, onInstalled = vm::loadFromInstalled, onPick = { pickGame.launch(arrayOf("*/*")) })
        ShadersCard(state, vm, onImport = { pickShader.launch(arrayOf("*/*")) })
        GsrCard(state, vm)
        PreviewCard(state, vm)
        BuildCard(state, vm, onSaveAs = { state.build?.file?.let { saveAs.launch(it.name) } })
        HowToCard()
        Text(
            "Snapdragon GSR © Qualcomm Innovation Center, Inc. (BSD-3-Clause). Not affiliated with Mojang, Microsoft, " +
                "Qualcomm or LiteLDev. Snapdragon is a trademark of Qualcomm Incorporated.",
            fontSize = 11.sp, color = Color(0xFF7A8590),
        )
    }

    if (state.busy) {
        Box(Modifier.fillMaxSize().background(Color(0x88000000)), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Accent)
        }
    }
    state.error?.let { msg ->
        AlertDialog(
            onDismissRequest = vm::dismissError,
            confirmButton = { TextButton(onClick = vm::dismissError) { Text("OK") } },
            title = { Text("Something went wrong") },
            text = { Text(msg) },
        )
    }
    state.notice?.let { msg ->
        AlertDialog(
            onDismissRequest = vm::dismissNotice,
            confirmButton = { TextButton(onClick = vm::dismissNotice) { Text("OK") } },
            title = { Text("Shader pack added") },
            text = { Text(msg) },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
            content()
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, fontSize = 13.sp, color = Muted)

@Composable
private fun LauncherCard(state: GsrViewModel.UiState) = Section("LeviLauncher") {
    val context = LocalContext.current
    if (state.leviLauncherInstalled) {
        Text("✔ LeviLauncher is installed", color = Good, fontWeight = FontWeight.Medium)
        Hint("Dih Client builds a mod that LeviLauncher loads into Minecraft. Play through LeviLauncher.")
    } else {
        Hint(
            "Dih Client runs inside Minecraft as a LeviLauncher mod. Install LeviLauncher (free, open source) and " +
                "keep the Play Store Minecraft installed."
        )
        OutlinedButton(onClick = { openUrl(context, GsrViewModel.LEVILAUNCHER_URL) }) { Text("Get LeviLauncher") }
    }
}

@Composable
private fun GameCard(state: GsrViewModel.UiState, onInstalled: () -> Unit, onPick: () -> Unit) = Section("1 · Game file (for GSR)") {
    val mc = state.minecraft
    if (mc != null) {
        Hint("Minecraft ${mc.versionName ?: ""} is installed. GSR is built from this version's own upscaler.")
    } else {
        Hint("Minecraft (com.mojang.minecraftpe) was not found. Pick its APK, or Upscaling.material.bin extracted from it.")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = onInstalled, enabled = mc != null && !state.busy) { Text("Use installed game") }
        OutlinedButton(onClick = onPick, enabled = !state.busy) { Text("Pick APK / file") }
    }
    state.source?.let {
        Text("✔ ${it.label}", color = Good, fontWeight = FontWeight.Medium)
        Text(it.detail, fontSize = 12.sp, color = Muted, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun ShadersCard(state: GsrViewModel.UiState, vm: GsrViewModel, onImport: () -> Unit) = Section("2 · Shaders") {
    Hint(
        "Import RenderDragon shader packs (.mcpack or .zip with renderer/materials/*.material.bin, e.g. Newb). " +
            "Packs lower in the list win when two replace the same file."
    )
    Button(onClick = onImport, enabled = !state.busy) { Text("Import shader pack") }
    if (state.shaders.isEmpty()) Hint("No shader packs yet.")
    state.shaders.forEachIndexed { index, s ->
        if (index > 0) HorizontalDivider(color = Color(0xFF2A333C))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.name, color = Color.White, fontWeight = FontWeight.Medium)
                Text("${s.materials.size} file(s): ${s.materials.joinToString { it.removeSuffix(".material.bin") }}",
                    fontSize = 12.sp, color = Muted, maxLines = 2)
            }
            Switch(checked = s.enabled, onCheckedChange = { vm.setShaderEnabled(s.id, it) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { vm.moveShader(s.id, -1) }, enabled = index > 0) { Text("↑ Up") }
            TextButton(onClick = { vm.moveShader(s.id, +1) }, enabled = index < state.shaders.lastIndex) { Text("↓ Down") }
            TextButton(onClick = { vm.deleteShader(s.id) }) { Text("Remove", color = Accent) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GsrCard(state: GsrViewModel.UiState, vm: GsrViewModel) = Section("3 · Snapdragon GSR") {
    val config = state.config
    SwitchRow("Include GSR upscaler", state.gsrEnabled) { vm.setGsrEnabled(it) }
    Hint("Qualcomm Game Super Resolution replaces Minecraft's TAAU upscaler (Vibrant Visuals).")
    if (!state.gsrEnabled) return@Section
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = config.temporal, onClick = { vm.updateConfig(config.copy(temporal = true)) }, label = { Text("GSR + temporal") })
        FilterChip(selected = !config.temporal, onClick = { vm.updateConfig(config.copy(temporal = false)) }, label = { Text("GSR only") })
    }
    Hint(
        if (config.temporal) "Recommended. GSR rebuilds each frame, then the game's TAA history smooths out shimmering."
        else "Pure single-pass SGSR, exactly as Qualcomm ships it. Sharper, but edges may shimmer because the game jitters the camera."
    )
    LabeledSlider("Edge sharpness", config.edgeSharpness, 1f..2f, "%.2f") { vm.updateConfig(config.copy(edgeSharpness = it)) }
    LabeledSlider("Edge threshold (/255)", config.edgeThreshold255, 2f..16f, "%.0f") {
        vm.updateConfig(config.copy(edgeThreshold255 = Math.round(it * 2f) / 2f))
    }
    if (config.temporal) {
        LabeledSlider("New-frame weight", config.currentWeight, 0.05f..0.3f, "%.2f") { vm.updateConfig(config.copy(currentWeight = it)) }
    }
    SwitchRow("Edge-direction weights", config.useEdgeDirection) { vm.updateConfig(config.copy(useEdgeDirection = it)) }
    SwitchRow("Show \"DIH GSR\" badge in game", config.badge) { vm.updateConfig(config.copy(badge = it)) }
    SwitchRow("Split screen (left: bilinear)", config.debugSplit) { vm.updateConfig(config.copy(debugSplit = it)) }
    Row {
        TextButton(onClick = vm::resetConfig) { Text("Reset to defaults") }
        TextButton(onClick = vm::buildMcpack, enabled = state.source != null && !state.busy) { Text("Export GSR .mcpack") }
    }
}

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, fmt: String, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color.White)
            Text(String.format(Locale.ROOT, fmt, value), color = Muted, fontFamily = FontFamily.Monospace)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color.White, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewCard(state: GsrViewModel.UiState, vm: GsrViewModel) = Section("GSR preview on this GPU") {
    Hint("Test scene rendered at ${(state.renderScale * 100).toInt()}% and upscaled with your settings, magnified 3×.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (s in listOf(0.5f, 0.67f, 0.75f)) {
            FilterChip(selected = state.renderScale == s, onClick = { vm.updateRenderScale(s) }, label = { Text("${(s * 100).toInt()}%") })
        }
    }
    Box(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(10.dp))) {
        GsrPreviewView(state.config, state.renderScale, zoom = 3, onError = vm::reportPreviewError)
        Text("Bilinear", Modifier.align(Alignment.BottomStart).padding(8.dp), color = Color.White, fontSize = 12.sp)
        Text("Snapdragon GSR", Modifier.align(Alignment.BottomEnd).padding(8.dp), color = Color.White, fontSize = 12.sp)
    }
    state.previewError?.let { Text(it, color = Accent, fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
}

@Composable
private fun GsrPreviewView(config: GsrConfig, renderScale: Float, zoom: Int, onError: (String) -> Unit) {
    val renderer = remember { GsrPreviewRenderer(onError) }
    var view by remember { mutableStateOf<GLSurfaceView?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> view?.onPause()
                Lifecycle.Event.ON_RESUME -> view?.onResume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            GLSurfaceView(ctx).apply {
                setEGLContextClientVersion(3)
                setRenderer(renderer)
                renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                view = this
            }
        },
        update = {
            renderer.update(config, renderScale, zoom)
            it.requestRender()
        },
    )
}

@Composable
private fun BuildCard(state: GsrViewModel.UiState, vm: GsrViewModel, onSaveAs: () -> Unit) = Section("4 · Build the Dih Client mod") {
    val context = LocalContext.current
    val enabledShaders = state.shaders.count { it.enabled }
    Hint(
        "Includes: " + listOfNotNull(
            if (state.gsrEnabled) "Snapdragon GSR" else null,
            if (enabledShaders > 0) "$enabledShaders shader pack(s)" else null,
        ).ifEmpty { listOf("nothing yet") }.joinToString(" + ")
    )
    Button(onClick = vm::buildMod, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
        Text(if (state.build?.kind == GsrViewModel.BuildResult.Kind.MOD) "Rebuild mod" else "Build mod for LeviLauncher")
    }

    state.build?.let { b ->
        Text("✔ ${b.file.name} · ${b.file.length() / 1024} KB", color = Good, fontWeight = FontWeight.Medium)
        b.lines.forEach { Text(it, fontSize = 12.sp, color = Muted, fontFamily = FontFamily.Monospace) }
        b.gpu?.let { gpu ->
            Text(
                "GPU check: ${gpu.renderer} · ${gpu.log}" +
                    if (gpu.isAdreno) "\nSnapdragon / Adreno GPU: GSR is tuned for this hardware." else "",
                fontSize = 12.sp, color = Muted, fontFamily = FontFamily.Monospace,
            )
        }
        b.warnings.forEach { Text("⚠ $it", fontSize = 12.sp, color = Warn) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (b.kind == GsrViewModel.BuildResult.Kind.MOD) {
                Button(onClick = { openWith(context, b.file, GsrViewModel.LEVILAUNCHER_PACKAGE, "application/zip") }) {
                    Text("Add to LeviLauncher")
                }
            } else {
                Button(onClick = { openWith(context, b.file, MinecraftLocator.PACKAGE, "application/octet-stream") }) {
                    Text("Import to Minecraft")
                }
            }
            OutlinedButton(onClick = { share(context, b.file) }) { Text("Share") }
            OutlinedButton(onClick = onSaveAs) { Text("Save…") }
        }
    }
}

@Composable
private fun HowToCard() = Section("How to play with Dih Client") {
    val steps = listOf(
        "Install LeviLauncher and keep the Play Store Minecraft installed (LeviLauncher needs your own copy).",
        "Here: load the game file, import shader packs, set up GSR, then Build mod.",
        "Tap Add to LeviLauncher. If nothing opens: Save… the .levipack, then in LeviLauncher open Mods → Import and pick it.",
        "In LeviLauncher make sure \"Dih Client\" is enabled, then start Minecraft from LeviLauncher.",
        "For GSR: Settings → Video → turn on Vibrant Visuals, set Upscaling to TAAU, lower the resolution slider (50–75%).",
        "Proof it works: the \"DIH GSR\" badge appears in the top-left corner; Split screen shows bilinear vs GSR side by side.",
        "Shaders that replace the classic renderer (like Newb) show up with Vibrant Visuals off.",
        "After a Minecraft update, rebuild the mod here. GSR is skipped automatically if it no longer matches the game.",
    )
    steps.forEachIndexed { i, s ->
        Row {
            Text("${i + 1}.", color = Accent, modifier = Modifier.width(22.dp))
            Spacer(Modifier.size(4.dp))
            Text(s, fontSize = 14.sp, color = Color(0xFFD5DCE3))
        }
    }
}

private fun packUri(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.files", file)

private fun openWith(context: Context, file: File, targetPackage: String, mime: String) {
    val uri = packUri(context, file)
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newRawUri(file.name, uri)
    try {
        context.startActivity(Intent(intent).setPackage(targetPackage))
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(Intent.createChooser(intent, "Open ${file.name} with"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No app can open ${file.name}. Use Save… instead.", Toast.LENGTH_LONG).show()
        }
    }
}

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, url, Toast.LENGTH_LONG).show()
    }
}

private fun share(context: Context, file: File) {
    val uri = packUri(context, file)
    val intent = Intent(Intent.ACTION_SEND)
        .setType("application/octet-stream")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newRawUri(file.name, uri)
    context.startActivity(Intent.createChooser(intent, "Share ${file.name}"))
}

private fun copyTo(context: Context, file: File, uri: Uri) {
    runCatching {
        context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
    }.onSuccess {
        Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show()
    }.onFailure {
        Toast.makeText(context, "Save failed: ${it.message}", Toast.LENGTH_LONG).show()
    }
}
