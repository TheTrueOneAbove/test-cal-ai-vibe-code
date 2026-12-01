# Dih Client

A Minecraft Bedrock (MCPE) client for Android. It adds two things to Minecraft:

- **Shader support.** Load RenderDragon shader packs (`.material.bin` shaders such as Newb).
- **Snapdragon GSR.** Qualcomm's Game Super Resolution upscaler replaces Minecraft's TAAU upscaler in
  Vibrant Visuals. The game renders the world at a lower resolution (more FPS, less heat and
  battery), and GSR upscales it to your screen with sharp edges.

Dih Client is two parts. The **app** is where you import shader packs and set up GSR. The
**Dih Client mod** is a native mod that the app builds and that runs inside Minecraft through
[LeviLauncher for Android](https://github.com/LiteLDev/LeviLauncher-Android), which runs your own
Play Store copy of Minecraft.

![Bilinear vs Snapdragon GSR vs GSR + temporal vs native, pixel-art test scene](docs/comparison.png)

*Test scene rendered at 50% resolution, then upscaled. Produced by the quality harness in `tools/`.*

## How to play with Dih Client

1. Install **LeviLauncher for Android** and keep the **Play Store Minecraft** installed.
2. Install `Dih-Client.apk` from the latest GitHub Release (64-bit ARM phones).
3. In Dih Client:
   - **1 · Game file**: tap *Use installed game*. GSR is built from your game version's own upscaler.
   - **2 · Shaders**: *Import shader pack* (an `.mcpack`/`.zip` containing
     `renderer/materials/*.material.bin`). Packs lower in the list win when two replace the same file.
   - **3 · Snapdragon GSR**: choose the mode and sharpness. Leave *Show "DIH GSR" badge* on.
   - **4 · Build the Dih Client mod**, then **Add to LeviLauncher**. If nothing opens, tap *Save…*,
     then in LeviLauncher go to Mods → Import and pick `dih-client.levipack`.
4. In LeviLauncher, make sure **Dih Client** is enabled, then start Minecraft from LeviLauncher.
5. For GSR: in **Settings → Video**, turn on **Vibrant Visuals**, set **Upscaling: TAAU**, and lower
   the resolution slider (50–75%). Shaders that replace the classic renderer (like Newb) show with
   Vibrant Visuals off.

### How do I know it's working?

- **"DIH GSR" badge.** The GSR shader draws a small badge in the top-left corner of the game. If
  you see it, GSR is the upscaler running.
- **Split screen.** Turn it on in the GSR settings and rebuild. The left half of the screen uses plain
  bilinear upscaling, the right half GSR, with a line between them.
- **Status file.** Each launch, the mod writes `dih_status.txt` into its folder in LeviLauncher. It
  lists which game functions were hooked and which files were served or skipped, and why. The
  same lines go to logcat under the tag `DihClient`.
- **FPS.** LeviLauncher's built-in FPS display shows the gain when you lower the resolution slider.

## How it works

### The mod (`mod/`)

LeviLauncher loads Minecraft's `libminecraftpe.so`, then loads each enabled native mod and calls its
`PLMod_Load`. This happens before the game has read any of its shader files. At that point the Dih
Client mod redirects the game library's calls to Android's asset API (`AAssetManager_open`,
`AAsset_read`, `AAsset_getBuffer`, and so on) by rewriting its import table (GOT). Every
read of `renderer/materials/<name>.material.bin` listed in `dih.cfg` is then served from the mod's
`materials/` folder. Everything else passes through untouched.

- **Survives game updates.** It hooks standard Android functions by name, not byte patterns inside
  Minecraft, so it doesn't need updating for each game version.
- **Safe after a Minecraft update.** The GSR file stores the size and hash of the game file it was
  built from. If the game's own upscaler no longer matches, the mod skips GSR (and says so in
  `dih_status.txt`) instead of feeding the game a mismatched shader. Rebuild in the app to fix it.
- **Never mixes up file handles.** It only hands out replacement files if it could hook every
  asset function the game imports.

### The app

1. **Reads your game's own file.** It opens the installed Minecraft APK and extracts
   `Upscaling.material.bin`. Mojang's files aren't redistributed. GSR is built on your phone from
   your copy of the game.
2. **Patches only the upscaler.** The RenderDragon `material.bin` is parsed (format versions 22–26),
   and only the GLSL ES fragment shaders of the `TAAU` pass are swapped. The game's own uniform and
   varying declarations are kept word for word.
3. **Checks the shader on your GPU.** The generated shader is compiled with your phone's driver before
   anything is built.
4. **Builds `dih-client.levipack`**, containing `manifest.json` (a `preload-native` mod),
   `libdihclient.so`, `dih.cfg` and `materials/`.

### The GSR shader

`core/src/main/resources/gsr/sgsr_bedrock_body.glsl` is a port of Qualcomm's official
[`sgsr1_shader_mobile_edge_direction.frag`](https://github.com/SnapdragonStudios/snapdragon-gsr)
(BSD-3-Clause). The 12-tap Lanczos-like filter, edge voting, edge-direction weights and sharpening
are unchanged. The Bedrock integration adds:

- **texelFetch sampling.** The game's input can be point-sampled and can live in part of a larger
  texture.
- **Jitter compensation.** GSR samples at the un-jittered position, using the same mapping as the
  vanilla TAAU.
- **HDR handling.** Bedrock upscales before tonemapping, so filtering runs in an invertible Reinhard
  space.
- **Optional temporal accumulation (default).** The GSR result is blended with the game's TAA history,
  using its motion vectors and variance clipping, which removes jitter shimmer.

Measured quality (`tools/quality-harness`, PSNR against a 4×4 supersampled native image, higher is better):

| Scenario | Bilinear | GSR | GSR + temporal | Vanilla TAAU¹ |
|---|---|---|---|---|
| 67% render scale, single frame | 35.7 dB | **37.8 dB** | **37.8 dB** | 36.5 dB |
| 50% render scale, single frame | 33.3 dB | 33.5 dB | 33.5 dB | 33.7 dB |
| 50%, 32 jittered frames, static | 32.6 dB | 31.7 dB | 35.8 dB | 35.9 dB |
| 50%, 32 jittered frames, panning | 31.4 dB | 33.0 dB | **37.9 dB** | 37.3 dB |

¹ The game's own TAAU, measured with its decompiled shader locally. It isn't included in this repo.

## Limits

- **Needs LeviLauncher.** Dih Client doesn't run Minecraft by itself. Running Minecraft inside another
  app requires switching off the game's license check, which this project won't do. LeviLauncher
  is the host, and it needs your Play Store copy installed.
- **Not yet tested in a real game.** The mod is tested on a PC against a stand-in game library that
  reads its files the same way, and the GSR patcher against synthetic `material.bin` files and the
  decompiled vanilla TAAU interface. If something doesn't work, send `dih_status.txt`.
- **GSR needs Vibrant Visuals with Upscaling = TAAU** and OpenGL ES rendering. Vulkan shader blobs,
  if a material has any, are left unchanged.
- **Shader packs supply `.material.bin` files only.** Textures or other files in a shader pack still
  go in as a normal resource pack inside Minecraft.

## Troubleshooting

- **Badge missing, game unchanged.** Is Dih Client enabled in LeviLauncher, and did you start the game
  from LeviLauncher? Check `dih_status.txt` for lines starting with `ERROR` or `SKIPPED`.
- **`SKIPPED Upscaling.material.bin … game version changed`.** Minecraft updated. Rebuild the mod in Dih
  Client and add it to LeviLauncher again.
- **Mod fails to load in LeviLauncher.** `dih_status.txt` and LeviLauncher's log say why
  (for example `libminecraftpe.so does not import AAssetManager_open`). Please report it.
- **GSR `.mcpack` (older route).** *Export GSR .mcpack* still builds a resource pack, but only
  MaterialBinLoader-patched Minecraft loads it. v1.0.0 packs had an invalid version number; rebuild
  with v1.0.1 or newer.

## Desktop CLI

The GSR patcher is also available as a jar (`mcpe-gsr-cli.jar` in Releases, or `./gradlew :core:cliJar`):

```
java -jar mcpe-gsr-cli.jar <minecraft.apk | Upscaling.material.bin | folder> out.mcpack
    [--spatial] [--no-edge-direction] [--sharpness=2.0] [--threshold=8] [--weight=0.1] [--split]
    [--dump-shader=gsr.frag]
```

## Building from source

```
./gradlew :core:test               # patcher, shader, shader-pack and mod-builder tests (needs glslangValidator)
./gradlew :app:assembleRelease     # Android app incl. the arm64 native mod (needs NDK 28.2 + CMake 3.22)
mod/test/run_host_test.sh          # native mod on the PC against a stand-in game (ASan/UBSan)
mod/test/run_e2e.sh                # app-built .levipack -> installed like LeviLauncher -> served to the stand-in game
node tools/quality-harness/run.cjs out/   # GSR vs bilinear quality report + PNGs (needs Playwright)
```

| Path | What |
|---|---|
| `app/` | Android app (Jetpack Compose): game detection, shader library, GSR settings, GPU check, preview, mod builder |
| `mod/` | The Dih Client native mod (C++, no dependencies): `PLMod_*` entry points, GOT hooking, asset overrides |
| `core/` | Pure Kotlin: `material.bin` parser/patcher, GSR shader builder, shader packs, `.levipack` / `.mcpack` writers, CLI |
| `core/src/main/resources/gsr/` | The GSR shader body, preview scene, pack icon, SGSR license |
| `tools/quality-harness/` | Headless-Chromium (WebGL2) harness that scores the shader |

## Credits

- Snapdragon Game Super Resolution © 2023-2025 Qualcomm Innovation Center, Inc., BSD-3-Clause.
  The full notice ships inside every generated mod and pack (`LICENSE-SGSR.txt`).
- `material.bin` layout as documented by [lazurite](https://github.com/veka0/lazurite).
- Native mod interface as used by [LeviLauncher for Android](https://github.com/LiteLDev/LeviLauncher-Android).
- Not affiliated with or endorsed by Mojang, Microsoft, Qualcomm or LiteLDev. Snapdragon is a trademark
  of Qualcomm Incorporated. Minecraft is a trademark of Mojang Synergies AB.
