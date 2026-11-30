# Shard

An unofficial [Modrinth](https://modrinth.com) client for Android with a liquid glass interface.
Built with Jetpack Compose against the public Modrinth v2 API (no account needed).

## Features

- **Discover**: search mods, modpacks, resource packs, shaders, data packs and plugins with
  debounced search and infinite scrolling. Filter by loader, game version and category, and sort
  by relevance, downloads, followers, newest or recently updated. Pull to refresh.
- **Project pages**: a parallax banner, stats, a rendered description (Markdown and HTML), a
  version list you can filter by loader and game version, changelogs, files, dependencies, a
  zoomable fullscreen gallery, links, license and creators.
- **Downloads**: files go through the system download manager into `Downloads/Shard`.
- **Library**: save projects locally (with undo), filter them by type.
- **Settings**: glass style (Liquid / Frosted / Solid), System/Light/Dark theme, five accent
  colors, and a toggle for gallery banners.
- Opens `modrinth.com` project links ("Open with Shard").

## Liquid glass

Floating chrome (search bar, tab bar, buttons, sheets, toasts) samples the screen behind it in real
time using [Kyant's Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) library: vibrancy, blur,
lens refraction at the edges and a specular rim highlight.

- Each screen is a `GlassScaffold`: wallpaper and content go into a backdrop layer, and the overlay
  draws glass that refracts that layer (`ui/glass/Glass.kt`).
- Cards inside scrolling lists use lightweight glass (translucent fill and a lit rim) instead of a
  blur pass per card, which keeps scrolling smooth.
- The tab bar's selection is a glass lens that springs between tabs and stretches with its speed.
  You can drag it across the bar, and it swells while you touch it.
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

Shard is not affiliated with or endorsed by Modrinth. Project data, images and files belong to
their respective authors.
