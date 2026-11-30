package app.shard

import android.app.Application
import android.content.Context
import android.os.Build
import app.shard.data.AccountManager
import app.shard.data.ContentRepository
import app.shard.data.Downloader
import app.shard.data.LibraryStore
import app.shard.data.SecretStore
import app.shard.data.SettingsStore
import app.shard.data.ai.AiSettingsStore
import app.shard.data.ai.AiToolbox
import app.shard.data.api.CurseForgeApi
import app.shard.data.api.ModrinthApi
import app.shard.data.api.ShardJson
import app.shard.data.sources.CurseForgeSource
import app.shard.data.sources.ModrinthSource
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.Cache
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

class ShardApp : Application(), SingletonImageLoader.Factory {

    val container: AppContainer by lazy { AppContainer(this) }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { container.imageHttp }))
                // Badges (shields.io etc.) are SVG; scale them like the web does instead of 1px = 1 pixel.
                add(SvgDecoder.Factory(scaleToDensity = true))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) add(AnimatedImageDecoder.Factory()) else add(GifDecoder.Factory())
            }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("images"))
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .crossfade(160)
            .build()
}

/** Manual dependency container; everything here is a process-wide singleton. */
class AppContainer(context: Context) {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Modrinth asks API clients for an identifying User-Agent. */
    val userAgent = "Shard-Android/${BuildConfig.VERSION_NAME} (unofficial Modrinth client)"

    val json = ShardJson

    private val baseHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val secrets = SecretStore(context)

    private val modrinthHttp: OkHttpClient = baseHttp.newBuilder()
        .cache(Cache(context.cacheDir.resolve("http"), 32L * 1024 * 1024))
        .addInterceptor { chain ->
            val request = chain.request()
            val builder = request.newBuilder().header("User-Agent", userAgent)
            // Interceptors run per request, long after the container is constructed.
            val token = accounts.modrinth.value?.token
            if (token != null && request.header("Authorization") == null) builder.header("Authorization", token)
            chain.proceed(builder.build())
        }
        .build()

    private val curseForgeHttp: OkHttpClient = baseHttp.newBuilder()
        .addInterceptor { chain ->
            val request = chain.request()
            val builder = request.newBuilder().header("User-Agent", userAgent)
            val key = accounts.curseForgeKey.value
            if (key != null && request.header("x-api-key") == null) builder.header("x-api-key", key)
            chain.proceed(builder.build())
        }
        .build()

    /**
     * Images come from many hosts (Modrinth's CDN, imgur, GitHub, shields.io...). Coil keeps its
     * own disk cache, so no HTTP cache here, and a browser-style User-Agent avoids hosts that
     * refuse generic HTTP clients.
     */
    val imageHttp: OkHttpClient = baseHttp.newBuilder()
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 8 })
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android ${Build.VERSION.RELEASE}) Shard/${BuildConfig.VERSION_NAME}")
                    .build(),
            )
        }
        .build()

    /** AI providers stream long answers; allow slow reads. */
    val aiHttp: OkHttpClient = baseHttp.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .build()

    private val converter = json.asConverterFactory("application/json".toMediaType())

    private val modrinthApi: ModrinthApi = Retrofit.Builder()
        .baseUrl(ModrinthApi.BASE_URL)
        .client(modrinthHttp)
        .addConverterFactory(converter)
        .build()
        .create(ModrinthApi::class.java)

    private val curseForgeApi: CurseForgeApi = Retrofit.Builder()
        .baseUrl(CurseForgeApi.BASE_URL)
        .client(curseForgeHttp)
        .addConverterFactory(converter)
        .build()
        .create(CurseForgeApi::class.java)

    val accounts = AccountManager(secrets, modrinthApi, curseForgeApi, json, appScope)

    val repository = ContentRepository(
        modrinth = ModrinthSource(modrinthApi),
        curseForge = CurseForgeSource(curseForgeApi, hasKey = { accounts.curseForgeKey.value != null }),
    )
    val library = LibraryStore(context, json)
    val settings = SettingsStore(context)
    val downloader = Downloader(context.applicationContext, userAgent)

    val aiSettings = AiSettingsStore(secrets, json, appScope)
    val aiToolbox = AiToolbox(repository, curseForgeConnected = { accounts.curseForgeKey.value != null }, json = json)
}
