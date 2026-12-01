# Dih Client

A Minecraft Bedrock (MCPE) client for Android. Its first feature,
**Snapdragon GSR**, adds **Qualcomm Snapdragon™ Game Super Resolution (SGSR)** to Minecraft Bedrock
Edition's Vibrant Visuals renderer. Minecraft renders the 3D world at a lower resolution (more FPS,
less heat and battery), and GSR upscales it to your screen's resolution with sharp edges.

![Bilinear vs Snapdragon GSR vs GSR + temporal vs native, pixel-art test scene](docs/comparison.png)

*Test scene rendered at 50% resolution, then upscaled. Produced by the quality harness in `tools/`.*

## How it works

Minecraft's Vibrant Visuals pipeline has a render-resolution slider and an upscaler. When
**Upscaling = TAAU**, the game runs the `TAAU` pass of `renderer/materials/Upscaling.material.bin`.
This app replaces that pass's shader with Snapdragon GSR:

1. **Reads your game's own file.** It opens the installed Minecraft APK (or an APK / `.material.bin`
   you pick) and extracts `Upscaling.material.bin`. Mojang's files aren't redistributed. The pack is
   built on your phone from your copy of the game.
2. **Patches only the upscaler.** The RenderDragon `material.bin` is parsed (format versions 22–26),
   and only the GLSL ES fragment shaders of the `TAAU` pass are swapped. Every other byte stays the
   same. The game's own uniform and varying declarations are kept word for word, so the shader
   interface always matches the installed version.
3. **Checks the shader on your GPU.** The generated shader is compiled with your phone's driver
   (Adreno, Mali, …) before the pack is written, so a bad shader can't reach the game.
4. **Builds a `.mcpack`** containing `renderer/materials/Upscaling.material.bin`. Import it with one tap.

### The shader

`core/src/main/resources/gsr/sgsr_bedrock_body.glsl` is a port of Qualcomm's official
[`sgsr1_shader_mobile_edge_direction.frag`](https://github.com/SnapdragonStudios/snapdragon-gsr)
(BSD-3-Clause). The 12-tap Lanczos-like filter, edge voting, edge-direction weights and sharpening
are unchanged. The Bedrock integration adds:

- **texelFetch sampling.** The game's input can be point-sampled and can live in part of a larger
  texture, so the four `textureGather` calls become the same 12 explicit taps.
- **Jitter compensation.** In TAAU mode the game jitters the camera every frame. GSR samples at the
  un-jittered position, using the same mapping as the vanilla TAAU.
- **HDR handling.** Bedrock upscales before tonemapping, but SGSR is tuned for 0–1 input. Filtering
  runs in an invertible Reinhard space and the result is converted back.
- **Optional temporal accumulation (default).** The GSR result is blended with the game's TAA history.
  It uses the game's motion vectors and variance clipping, which removes jitter shimmer.

### Measured quality (tools/quality-harness, PSNR vs 4×4 supersampled native, higher is better)

| Scenario | Bilinear | GSR | GSR + temporal | Vanilla TAAU¹ |
|---|---|---|---|---|
| 67% render scale, single frame | 35.7 dB | **37.8 dB** | **37.8 dB** | 36.5 dB |
| 50% render scale, single frame | 33.3 dB | 33.5 dB | 33.5 dB | 33.7 dB |
| 50%, 32 jittered frames, static | 32.6 dB | 31.7 dB | 35.8 dB | 35.9 dB |
| 50%, 32 jittered frames, panning | 31.4 dB | 33.0 dB | **37.9 dB** | 37.3 dB |

¹ The game's own TAAU, measured with its decompiled shader locally. It isn't included in this repo.

## Requirements and limits

- **A shader loader is required.** Vanilla Minecraft ignores `.material.bin` files in resource packs.
  You need a client that loads them: on Android, Minecraft patched with
  [MaterialBinLoader](https://github.com/ddf8196/MaterialBinLoader) (as used by RenderDragon shaders
  like Newb). On Windows, BetterRenderDragon.
- **Vibrant Visuals must be supported and on**, with **Upscaling = TAAU**. GSR only replaces the
  TAAU upscaler. The *Bilinear* option doesn't use this shader.
- **OpenGL ES rendering only.** The app patches GLSL ES shaders. If a material also has precompiled
  shaders for another backend (for example Vulkan SPIR-V), those are left as they are and the app
  shows a warning.
- **Rebuild after each Minecraft update.** The material format and shader interface can change between
  versions. Unknown formats are rejected with an error, never written half-patched.
- It hasn't yet been tested inside a running Minecraft. The patcher was tested against synthetic
  `material.bin` files that follow the documented format, and the shader against the decompiled
  vanilla TAAU interface. Please report what you see in game.

## Using the app

1. Install the APK from the latest GitHub Release (`Dih-Client.apk`), or from the Actions build artifact.
2. **1 · Game file**: tap *Use installed game*, or *Pick APK / file* for a patched client or an
   extracted `Upscaling.material.bin`.
3. **2 · GSR settings**:
   - *GSR + temporal* (recommended) or *GSR only* (pure single-pass SGSR, as Qualcomm ships it).
   - *Edge sharpness* 1.0–2.0 (Qualcomm default 2.0), *Edge threshold* (default 8/255 for mobile).
   - *New-frame weight*: lower is smoother with more ghosting, higher is more responsive.
   - *Split screen*: left half bilinear, right half GSR, so you can compare in game.
   - The live **preview** runs the exact generated shader on your GPU.
4. **3 · Build the pack**, then **Import**. Minecraft opens and imports it.
5. In Minecraft: activate *Snapdragon GSR Upscaler* in **Settings → Global Resources**. In
   **Settings → Video**, enable Vibrant Visuals, set **Upscaling: TAAU**, and lower the resolution slider
   (50–75%).

## Troubleshooting

- **"Import failed" / pack does not load (v1.0.0 only).** v1.0.0 wrote pack versions such as
  `[1, 0, 481617]`, but Minecraft only accepts version numbers up to 65535, so it rejected the
  manifest. Update to v1.0.1 or newer and rebuild the pack.
- **Import does not start.** Tap *Save…* and open the saved `.mcpack` from your Files app.
- **Pack loads but nothing changes.** Check that you're using a shader-loader client, Vibrant Visuals
  is on, and *Upscaling* is set to *TAAU*. *Split screen* makes the effect obvious.
- **Anything else.** Turn on *Settings → Creator → Content Log GUI* in Minecraft and include the
  messages it shows when you report the problem.

## Desktop CLI

The same patcher is available as a jar (`mcpe-gsr-cli.jar` in Releases, or `./gradlew :core:cliJar`):

```
java -jar mcpe-gsr-cli.jar <minecraft.apk | Upscaling.material.bin | folder> out.mcpack
    [--spatial] [--no-edge-direction] [--sharpness=2.0] [--threshold=8] [--weight=0.1] [--split]
    [--dump-shader=gsr.frag]
```

Write `out.material.bin` instead of `.mcpack` to get just the patched material.

## Building from source

```
./gradlew :core:test            # patcher + shader tests (shader compile tests need glslangValidator)
./gradlew :app:assembleDebug    # Android app -> app/build/outputs/apk/debug/
./gradlew :core:cliJar          # desktop CLI  -> core/build/libs/mcpe-gsr-cli.jar
node tools/quality-harness/run.cjs out/   # GSR vs bilinear quality report + PNGs (needs Playwright)
```

Project layout:

| Path | What |
|---|---|
| `core/` | Pure Kotlin: `material.bin` parser/patcher, GSR shader builder, `.mcpack` writer, CLI |
| `core/src/main/resources/gsr/` | The GSR shader body, preview scene, pack icon, SGSR license |
| `app/` | Android app (Jetpack Compose): game detection, settings, GPU check, live preview |
| `tools/quality-harness/` | Headless-Chromium (WebGL2) harness that scores the shader |

Optional: `./gradlew :core:test -Dgsr.vanillaTaau=/path/to/TAAU.Fragment.glsl` also builds and
compiles the GSR shader against a real decompiled game shader, for example from
[mcbe-shader-codebase](https://github.com/veka0/mcbe-shader-codebase).

## Credits

- Snapdragon Game Super Resolution © 2023-2025 Qualcomm Innovation Center, Inc., BSD-3-Clause.
  The full notice ships inside every generated pack (`LICENSE-SGSR.txt`).
- `material.bin` layout as documented by [lazurite](https://github.com/veka0/lazurite).
- Not affiliated with or endorsed by Mojang, Microsoft or Qualcomm. Snapdragon is a trademark of
  Qualcomm Incorporated. Minecraft is a trademark of Mojang Synergies AB.
