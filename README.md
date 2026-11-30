# Shard

An unofficial Android client for [Modrinth](https://modrinth.com) and
[CurseForge](https://www.curseforge.com), with a liquid glass interface and a built-in AI
assistant. Built with Jetpack Compose.

## Features

- **Discover** on Modrinth or CurseForge (switch from the search bar): mods, modpacks, resource
  packs, shaders, data packs and plugins. Debounced search, infinite scrolling, filters (platform,
  loader, game version, categories), per-platform sorting, pull to refresh.
- **Project pages**: parallax banner, stats, the full description (Markdown and HTML, rendered
  lazily), versions filterable by loader and game version, changelogs, files, dependencies, a
  zoomable gallery, links, license and creators.
- **Downloads** go through the system download manager into `Downloads/Shard`. CurseForge files
  whose authors disallow third-party downloads open on curseforge.com instead.
- **Library**: projects saved from either platform (with undo), plus **Following**, synced
  from your Modrinth account when you're signed in.
- **Accounts** (Settings → Accounts):
  - **Modrinth**: sign in with a personal access token (USER_READ and USER_WRITE scopes) to follow
    and unfollow projects. Modrinth has no OAuth flow a client app can use without a server-side
    secret, so a token is the supported way.
  - **CurseForge**: CurseForge offers no account sign-in to third-party apps; its API is unlocked
    with a free API key from the [CurseForge for Studios console](https://console.curseforge.com/).
  - Tokens and keys are encrypted with an Android Keystore key and excluded from backups.
- **Shard AI**: the sparkle button at the bottom right. Paste any API key: Anthropic (Claude,
  via the official Java SDK), Google Gemini (native Gemini API, keys from Google AI Studio), OpenAI,
  OpenRouter, Groq, xAI, Mistral, DeepSeek, or any OpenAI-compatible server. Shard recognizes the
  provider from the key, loads its models and picks a sensible one. It streams replies and calls
  tools to search projects, read project details and check versions, so answers come from real
  data. Results show up as tappable cards. Opened from a project page, it knows which project
  you're looking at.
- **Themes**: System, Light, Dark and AMOLED (true black), five accent colors, and the glass
  style (Liquid / Frosted / Solid).
- **Motion**: an Animation smoothness slider (Settings → Motion) from Snappy to Fluid, with a live
  demo. The whole app follows it while you drag.

## Liquid glass

Floating chrome (search bar, type bar, tab bar, buttons, sheets, toasts) samples the screen behind it
in real time using [Kyant's Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) library:
vibrancy, blur, lens refraction at the edges and a specular rim highlight.

- Each screen is a `GlassScaffold`: wallpaper and content are recorded into a backdrop layer, and
  overlay glass refracts that layer (`ui/glass/Glass.kt`).
- To stay smooth, there are as few blur passes as possible. All project types share one glass bar,
  cards in lists use lightweight glass, and the tab bar's selection is a flat pill that turns into a
  refracting lens only while you touch or drag it.
- Motion comes from one place (`ui/theme/Motion.kt`), tuned by the smoothness setting: glass
  swells under the finger and settles with a soft wobble (even on quick taps), the tab selection
  turns into a lens while it travels, selection pills stretch like liquid because their two edges
  spring separately (`ui/glass/LiquidIndicator.kt`), and sheets keep the speed of your swipe.
- Images in lists decode as single still frames sized to their slot. Description images are sized
  like on the web and capped to the screen, and broken images collapse instead of leaving gaps.
- Refraction needs Android 13+ and blur needs Android 12+. Older devices get tinted panels.

## Building

Requires JDK 17+ and the Android SDK (compileSdk 37).

```bash
./gradlew testDebugUnitTest      # unit tests
./gradlew assembleDebug          # debug build
./gradlew assembleOptimized      # R8-optimized build signed with the debug key (smoothest)
```

The signing configs expect `debug.keystore` in the project root; CI generates or restores it.
The `release` build type uses the upload key from the `KEYSTORE_PATH`, `STORE_PASSWORD` and
`KEY_PASSWORD` environment variables.

Shard is not affiliated with or endorsed by Modrinth, CurseForge, or any AI provider. Project
data, images and files belong to their respective authors. AI requests are billed to the key you
provide.
