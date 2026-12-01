package com.mcpegsr.core

import java.io.File
import kotlin.system.exitProcess

/**
 * Desktop command line, same patcher as the Android app:
 *
 *   java -jar mcpe-gsr-cli.jar <Upscaling.material.bin | minecraft.apk | folder> <output.mcpack|.material.bin>
 *       [--spatial] [--no-edge-direction] [--sharpness=2.0] [--threshold=8] [--weight=0.1] [--split]
 *       [--dump-shader=gsr.frag]
 */
fun main(args: Array<String>) {
    val positional = args.filter { !it.startsWith("--") }
    if (positional.size != 2) {
        System.err.println(
            """
            |Usage: mcpe-gsr <Upscaling.material.bin | minecraft.apk | folder> <output.mcpack | output.material.bin>
            |  --spatial              GSR only, no temporal accumulation
            |  --no-edge-direction    use the cheaper SGSR weights
            |  --sharpness=<1..2>     SGSR edge sharpness (default 2.0)
            |  --threshold=<n>        SGSR edge threshold in 1/255 (default 8)
            |  --weight=<0..1>        new-frame weight in temporal mode (default 0.1)
            |  --split                left half bilinear, right half GSR
            |  --dump-shader=<file>   also write the generated GLSL
            """.trimMargin()
        )
        exitProcess(2)
    }
    fun opt(name: String) = args.firstOrNull { it.startsWith("--$name=") }?.substringAfter('=')
    val config = GsrConfig(
        temporal = "--spatial" !in args,
        useEdgeDirection = "--no-edge-direction" !in args,
        edgeSharpness = opt("sharpness")?.toFloat() ?: 2f,
        edgeThreshold255 = opt("threshold")?.toFloat() ?: 8f,
        currentWeight = opt("weight")?.toFloat() ?: 0.1f,
        debugSplit = "--split" in args,
    )
    try {
        val input = GameFiles.load(File(positional[0]))
        val result = GsrPatcher.patch(input, config)
        val output = File(positional[1])
        if (output.name.endsWith(".material.bin")) {
            output.writeBytes(result.patched)
        } else {
            output.writeBytes(McpackWriter.write(result.patched, config, McpackWriter.timeBasedVersion(), null))
        }
        opt("dump-shader")?.let { File(it).writeText(result.generatedSources.first()) }
        println("Material format v${result.materialVersion}")
        result.patchedShaders.forEach { println("  patched  $it") }
        result.skippedShaders.forEach { println("  skipped  $it") }
        result.warnings.forEach { println("  warning: $it") }
        println("Wrote $output")
    } catch (e: MaterialFormatException) {
        System.err.println("Error: ${e.message}")
        exitProcess(1)
    }
}
