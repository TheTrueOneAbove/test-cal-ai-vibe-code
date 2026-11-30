package app.shard.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.shard.ui.theme.Shard
import app.shard.ui.theme.vividTint
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.decode.BitmapFactoryDecoder
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.kyant.shapes.RoundedRectangle

/**
 * Request for images inside scrolling lists: decoded as a single still frame at the size of the
 * view. Animated GIF/WebP icons and banners would otherwise redraw every frame under the glass,
 * which costs far more than the image is worth in a list.
 */
@Composable
fun rememberStillImage(url: String?): ImageRequest? {
    val context = LocalContext.current
    return remember(url) {
        url?.let {
            ImageRequest.Builder(context)
                .data(it)
                .decoderFactory(BitmapFactoryDecoder.Factory())
                .crossfade(160)
                .build()
        }
    }
}

@Composable
fun ProjectIcon(
    url: String?,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    color: Int? = null,
) {
    val colors = Shard.colors
    val shape = RoundedRectangle(size * 0.27f)
    val placeholder = color?.let { vividTint(it).copy(alpha = 0.28f) } ?: colors.cardFillTop
    val request = rememberStillImage(url?.takeIf { it.isNotBlank() })
    var loaded by remember(url) { mutableStateOf(false) }
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(placeholder),
        contentAlignment = Alignment.Center,
    ) {
        // Stays visible until (and unless) the image loads, so failures still look intentional.
        if (!loaded) {
            Icon(Icons.Rounded.Extension, null, tint = colors.textTertiary, modifier = Modifier.size(size * 0.46f))
        }
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onState = { loaded = it is AsyncImagePainter.State.Success },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Still image for list banners. */
@Composable
fun BannerImage(url: String, modifier: Modifier = Modifier) {
    AsyncImage(
        model = rememberStillImage(url),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}

/**
 * Full image (animations kept) with a shimmer while loading. When [thumbUrl] is already in the
 * memory cache (e.g. from a list), it shows instantly while the full image loads.
 */
@Composable
fun RemoteImage(
    url: String,
    modifier: Modifier = Modifier,
    thumbUrl: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val context = LocalContext.current
    val request = remember(url, thumbUrl) {
        ImageRequest.Builder(context)
            .data(url)
            .apply { if (thumbUrl != null && thumbUrl != url) placeholderMemoryCacheKey(thumbUrl) }
            .crossfade(200)
            .build()
    }
    var state by remember(url) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
    Box(modifier, contentAlignment = Alignment.Center) {
        when (state) {
            is AsyncImagePainter.State.Loading -> Box(Modifier.fillMaxSize().shimmer())
            is AsyncImagePainter.State.Error -> Icon(Icons.Rounded.Image, null, tint = Shard.colors.textTertiary, modifier = Modifier.size(28.dp))
            else -> Unit
        }
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = contentScale,
            onState = { state = it },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
