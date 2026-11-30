package app.shard

import android.app.Application
import android.content.Context
import android.os.Build
import app.shard.data.Downloader
import app.shard.data.LibraryStore
import app.shard.data.ModrinthRepository
import app.shard.data.SettingsStore
import app.shard.data.api.ModrinthApi
import app.shard.data.api.ShardJson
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
import okhttp3.Cache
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
                add(OkHttpNetworkFetcherFactory(callFactory = { container.httpClient }))
                add(SvgDecoder.Factory())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) add(AnimatedImageDecoder.Factory()) else add(GifDecoder.Factory())
            }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("images"))
                    .maxSizeBytes(200L * 1024 * 1024)
                    .build()
            }
            .crossfade(220)
            .build()
}

/** Manual dependency container; everything here is a process-wide singleton. */
class AppContainer(context: Context) {

    val userAgent = "Shard-Android/${BuildConfig.VERSION_NAME} (unofficial Modrinth client)"

    val json = ShardJson

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .cache(Cache(context.cacheDir.resolve("http"), 32L * 1024 * 1024))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        // Modrinth asks API clients to send an identifying User-Agent.
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
        }
        .build()

    private val api: ModrinthApi = Retrofit.Builder()
        .baseUrl(ModrinthApi.BASE_URL)
        .client(httpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(ModrinthApi::class.java)

    val repository = ModrinthRepository(api)
    val library = LibraryStore(context, json)
    val settings = SettingsStore(context)
    val downloader = Downloader(context.applicationContext, userAgent)
}
