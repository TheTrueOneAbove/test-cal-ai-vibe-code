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
                GsrScreen(vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshMinecraft()
    }
}

@Composable
private fun GsrScreen(vm: GsrViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.loadFromUri(uri)
    }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val file = state.pack?.file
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
            "Minecraft Bedrock client. Feature: Snapdragon GSR, Qualcomm's Game Super Resolution upscaler for Vibrant Visuals. " +
                "Render the world at a lower resolution for more FPS and let GSR rebuild sharp edges.",
            color = Color(0xFFB8C2CC),
        )

        GameCard(state, onInstalled = vm::loadFromInstalled, onPick = { pickFile.launch(arrayOf("*/*")) })
        SettingsCard(state.config, vm::updateConfig, vm::resetConfig)
        PreviewCard(state, vm)
        BuildCard(state, vm, onSaveAs = { saveAs.launch("Snapdragon_GSR.mcpack") })
        HowToCard()
        Text(
            "Snapdragon GSR © Qualcomm Innovation Center, Inc. (BSD-3-Clause). Not affiliated with Mojang, " +
                "Microsoft or Qualcomm. Snapdragon is a trademark of Qualcomm Incorporated.",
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
private fun Hint(text: String) = Text(text, fontSize = 13.sp, color = Color(0xFF9AA5B1))

@Composable
private fun GameCard(state: GsrViewModel.UiState, onInstalled: () -> Unit, onPick: () -> Unit) = Section("1 · Game file") {
    val mc = state.minecraft
    if (mc != null) {
        Hint("Minecraft ${mc.versionName ?: ""} is installed (${mc.apks.size} APK file(s)).")
    } else {
        Hint("Minecraft (com.mojang.minecraftpe) was not found. Pick its APK, or Upscaling.material.bin extracted from it.")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = onInstalled, enabled = mc != null && !state.busy) { Text("Use installed game") }
        OutlinedButton(onClick = onPick, enabled = !state.busy) { Text("Pick APK / file") }
    }
    state.source?.let {
        Text("✔ ${it.label}", color = Color(0xFF7BD88F), fontWeight = FontWeight.Medium)
        Text(it.detail, fontSize = 12.sp, color = Color(0xFF9AA5B1), fontFamily = FontFamily.Monospace)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsCard(config: GsrConfig, onChange: (GsrConfig) -> Unit, onReset: () -> Unit) = Section("2 · GSR settings") {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = config.temporal, onClick = { onChange(config.copy(temporal = true)) }, label = { Text("GSR + temporal") })
        FilterChip(selected = !config.temporal, onClick = { onChange(config.copy(temporal = false)) }, label = { Text("GSR only") })
    }
    Hint(
        if (config.temporal) "Recommended. GSR rebuilds each frame, then the game's TAA history smooths out shimmering."
        else "Pure single-pass SGSR, exactly as Qualcomm ships it. Sharper, but edges may shimmer because the game jitters the camera."
    )
    LabeledSlider("Edge sharpness", config.edgeSharpness, 1f..2f, "%.2f") { onChange(config.copy(edgeSharpness = it)) }
    LabeledSlider("Edge threshold (/255)", config.edgeThreshold255, 2f..16f, "%.0f") {
        onChange(config.copy(edgeThreshold255 = it.roundToHalf()))
    }
    if (config.temporal) {
        LabeledSlider("New-frame weight", config.currentWeight, 0.05f..0.3f, "%.2f") { onChange(config.copy(currentWeight = it)) }
    }
    SwitchRow("Edge-direction weights", config.useEdgeDirection) { onChange(config.copy(useEdgeDirection = it)) }
    SwitchRow("Split screen (left: bilinear)", config.debugSplit) { onChange(config.copy(debugSplit = it)) }
    TextButton(onClick = onReset) { Text("Reset to defaults") }
}

private fun Float.roundToHalf() = Math.round(this * 2f) / 2f

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, fmt: String, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color.White)
            Text(String.format(Locale.ROOT, fmt, value), color = Color(0xFF9AA5B1), fontFamily = FontFamily.Monospace)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color.White)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewCard(state: GsrViewModel.UiState, vm: GsrViewModel) = Section("Preview on this GPU") {
    Hint("Test scene rendered at ${(state.renderScale * 100).toInt()}% and upscaled with your settings, magnified 3×.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (s in listOf(0.5f, 0.67f, 0.75f)) {
            FilterChip(selected = state.renderScale == s, onClick = { vm.updateRenderScale(s) }, label = { Text("${(s * 100).toInt()}%") })
        }
    }
    Box(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(10.dp))) {
        GsrPreviewView(state.config, state.renderScale, zoom = 3, onError = vm::reportPreviewError)
        Text("Bilinear", Modifier.align(Alignment.TopStart).padding(8.dp), color = Color.White, fontSize = 12.sp)
        Text("Snapdragon GSR", Modifier.align(Alignment.TopEnd).padding(8.dp), color = Color.White, fontSize = 12.sp)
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
private fun BuildCard(state: GsrViewModel.UiState, vm: GsrViewModel, onSaveAs: () -> Unit) = Section("3 · Build the pack") {
    val context = LocalContext.current
    Button(
        onClick = vm::buildPack,
        enabled = state.source != null && !state.busy,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(if (state.pack == null) "Build GSR resource pack" else "Rebuild") }
    if (state.source == null) Hint("Load the game file first (step 1).")

    state.pack?.let { pack ->
        Text("✔ ${pack.file.name} · ${pack.file.length() / 1024} KB", color = Color(0xFF7BD88F), fontWeight = FontWeight.Medium)
        Text(
            "GPU: ${pack.gpu.renderer}\n${pack.gpu.log}" +
                if (pack.gpu.isAdreno) "\nSnapdragon / Adreno GPU detected — GSR is tuned for this hardware." else "",
            fontSize = 12.sp, color = Color(0xFF9AA5B1), fontFamily = FontFamily.Monospace,
        )
        pack.warnings.forEach { Text("⚠ $it", fontSize = 12.sp, color = Color(0xFFE8C15A)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { openInMinecraft(context, pack.file) }) { Text("Import") }
            OutlinedButton(onClick = { share(context, pack.file) }) { Text("Share") }
            OutlinedButton(onClick = onSaveAs) { Text("Save…") }
        }
    }
}

@Composable
private fun HowToCard() = Section("How to use it in Minecraft") {
    val steps = listOf(
        "Minecraft only loads custom shaders (.material.bin) with a shader loader: a MaterialBinLoader-patched " +
            "Minecraft / launcher on Android, or BetterRenderDragon on Windows. Vanilla Minecraft ignores them.",
        "Tap Import and activate \"$PACK\" in Settings → Global Resources. If the import does not start, " +
            "tap Save… and open the saved .mcpack from your Files app.",
        "Settings → Video: turn on Vibrant Visuals, set Upscaling to TAAU (GSR replaces the TAAU upscaler).",
        "Lower the resolution / render scale slider (50–75%) to gain FPS. GSR does the upscaling.",
        "Turn on Split screen above and rebuild to compare bilinear (left) and GSR (right) in game.",
        "After a Minecraft update, rebuild the pack from the new game version.",
    )
    steps.forEachIndexed { i, s ->
        Row {
            Text("${i + 1}.", color = Accent, modifier = Modifier.size(width = 22.dp, height = 20.dp))
            Spacer(Modifier.size(4.dp))
            Text(s, fontSize = 14.sp, color = Color(0xFFD5DCE3))
        }
    }
}

private const val PACK = "Snapdragon GSR Upscaler"

private fun packUri(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.files", file)

private fun openInMinecraft(context: Context, file: File) {
    val uri = packUri(context, file)
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "application/octet-stream")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // ClipData carries the read grant through the chooser as well
    intent.clipData = ClipData.newRawUri(file.name, uri)
    try {
        context.startActivity(Intent(intent).setPackage(MinecraftLocator.PACKAGE))
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(Intent.createChooser(intent, "Open the pack with"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No app can open .mcpack files", Toast.LENGTH_LONG).show()
        }
    }
}

private fun share(context: Context, file: File) {
    val uri = packUri(context, file)
    val intent = Intent(Intent.ACTION_SEND)
        .setType("application/octet-stream")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newRawUri(file.name, uri)
    context.startActivity(Intent.createChooser(intent, "Share GSR pack"))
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
