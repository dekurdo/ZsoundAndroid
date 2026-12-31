package app.zsound.android.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import android.util.LruCache
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.zsound.android.model.AppThemeMode
import app.zsound.android.model.sizedThumb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Immutable
data class ZSPalette(
    val isAmoled: Boolean,
    val bg: Color,
    val surface: Color,
    val cardFill: Color,
    val cardFillStrong: Color,
    val accent: Color,
    val accentLight: Color,
    val violet: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val edge: Color,
    val glassBg: Color
) {
    companion object {
        fun forMode(mode: AppThemeMode): ZSPalette = when (mode) {
            AppThemeMode.AMOLED -> ZSPalette(
                isAmoled = true,
                bg = Color(0xFF000000),
                surface = Color(0xFF0D0D10),
                cardFill = Color(0xFF121215),
                cardFillStrong = Color(0xFF18181D),
                accent = Color(0xFF2A5BF0),
                accentLight = Color(0xFF8FB0FF),
                violet = Color(0xFF7A5CFF),
                textPrimary = Color(0xFFF5F5F7),
                textSecondary = Color(0xFFD4D4D8),
                textMuted = Color(0xFF8E8E93),
                edge = Color.White.copy(alpha = 0.065f),
                glassBg = Color(0xFF000000).copy(alpha = 0.84f)
            )
            AppThemeMode.ZSOUND -> ZSPalette(
                isAmoled = false,
                bg = Color(0xFF060B19),
                surface = Color(0xFF0D1426),
                cardFill = Color.White.copy(alpha = 0.07f),
                cardFillStrong = Color.White.copy(alpha = 0.12f),
                accent = Color(0xFF2A5BF0),
                accentLight = Color(0xFF8FB0FF),
                violet = Color(0xFF7A5CFF),
                textPrimary = Color(0xFFF5F5F7),
                textSecondary = Color(0xFFD7DEEC),
                textMuted = Color(0xFFA1A1AA),
                edge = Color.White.copy(alpha = 0.10f),
                glassBg = Color(0xFF0D152C).copy(alpha = 0.88f)
            )
        }
    }
}

private val SmokedGlass = Color(0xFF060608)

/** Screen content recorded by [recordGlassBackdrop], drawn blurred inside the glass that floats above it. */
class GlassBackdrop(val layer: GraphicsLayer, val background: Color)

/** Provide it only around glass that sits outside the recorded content: a layer cannot draw itself. */
val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

// API 31 does not refresh a nested RenderEffect when the content behind it changes, so it gets the dark fallback.
private val supportsBackdropBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2

fun Modifier.recordGlassBackdrop(layer: GraphicsLayer): Modifier =
    if (!supportsBackdropBlur) this else drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }

/** Hairline rim: light at the top, faint at the bottom, almost invisible on the sides. */
private fun rimBrush(top: Float) = Brush.verticalGradient(
    0f to Color.White.copy(alpha = top),
    0.3f to Color.White.copy(alpha = 0.03f),
    0.7f to Color.White.copy(alpha = 0.03f),
    1f to Color.White.copy(alpha = top * 0.55f)
)

/** Smoked translucent glass: neutral on OLED, the same glass with a light accent tint on Zsound Blue. */
@Composable
fun GlassSurface(
    palette: ZSPalette,
    cornerRadius: Dp = 26.dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val backdrop = if (supportsBackdropBlur) LocalGlassBackdrop.current else null
    val blurLayer = rememberGraphicsLayer()
    val blurRadius = with(LocalDensity.current) { 22.dp.toPx() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val smoke = if (backdrop != null) 0.54f else 0.88f
    val onePxDp = with(LocalDensity.current) { 1f.toDp() }
    Box(
        modifier = modifier
            .shadow(
                elevation = 10.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.5f),
                spotColor = Color.Black.copy(alpha = 0.5f)
            )
            .onGloballyPositioned { origin = it.positionInRoot() }
            .clip(shape)
            .drawBehind {
                if (backdrop != null) {
                    blurLayer.renderEffect = BlurEffect(blurRadius, blurRadius, TileMode.Clamp)
                    blurLayer.record {
                        drawRect(backdrop.background)
                        translate(left = -origin.x, top = -origin.y) { drawLayer(backdrop.layer) }
                    }
                    drawLayer(blurLayer)
                }
                drawRect(
                    Brush.verticalGradient(
                        listOf(SmokedGlass.copy(alpha = smoke), SmokedGlass.copy(alpha = smoke + 0.08f))
                    )
                )
                if (!palette.isAmoled) drawRect(palette.accent.copy(alpha = 0.14f))
            }
            .border(width = onePxDp.coerceAtLeast(0.5.dp), brush = rimBrush(0.24f), shape = shape),
        content = content
    )
}

/** Light translucent surface for tiles and chips inside scrolling lists (no blur: they sit on a plain background). */
fun Modifier.darkLiquidGlass(
    cornerRadius: Dp = 12.dp,
    tint: Color? = null,
    tintAlpha: Float? = null,
    borderAlpha: Float = 0.16f,
    palette: ZSPalette? = null
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    val fill = when {
        tint != null -> tint.copy(alpha = tintAlpha ?: 0.28f)
        palette != null && !palette.isAmoled -> palette.accent.copy(alpha = tintAlpha ?: 0.18f)
        else -> Color.White.copy(alpha = tintAlpha ?: 0.08f)
    }
    return this
        .clip(shape)
        .background(fill)
        .border(0.6.dp, rimBrush(borderAlpha), shape)
}

@Composable
fun CategoryTileIcon(
    icon: ImageVector,
    size: Dp = 54.dp,
    cornerRadius: Dp = 10.dp,
    iconSize: Dp = 22.dp,
    tint: Color = Color.White,
    palette: ZSPalette? = null,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .darkLiquidGlass(cornerRadius = cornerRadius, palette = palette),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun ZsoundLogoMark(size: Dp = 30.dp, modifier: Modifier = Modifier) {
    val radius = size * 0.26f
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(radius))
            .background(Color(0xFF000000))
            .border(0.75.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(radius)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(width = size * 0.62f, height = size * 0.56f)) {
            val w = this.size.width
            val h = this.size.height
            val path = Path().apply {
                // Geometric Z (left)
                moveTo(0.04f * w, 0.16f * h)
                lineTo(0.43f * w, 0.16f * h)
                lineTo(0.04f * w, 0.84f * h)
                lineTo(0.43f * w, 0.84f * h)

                // Geometric S (right)
                moveTo(0.95f * w, 0.24f * h)
                quadraticTo(0.95f * w, 0.15f * h, 0.76f * w, 0.15f * h)
                quadraticTo(0.57f * w, 0.15f * h, 0.57f * w, 0.31f * h)
                quadraticTo(0.57f * w, 0.46f * h, 0.76f * w, 0.50f * h)
                quadraticTo(0.96f * w, 0.54f * h, 0.96f * w, 0.69f * h)
                quadraticTo(0.96f * w, 0.85f * h, 0.76f * w, 0.85f * h)
                quadraticTo(0.57f * w, 0.85f * h, 0.57f * w, 0.76f * h)
            }
            drawPath(
                path = path,
                color = Color.White,
                style = Stroke(width = (size.toPx() * 0.115f).coerceAtLeast(3f), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

fun colorFromHex(hex: String): Color {
    val clean = hex.trimStart('#')
    val rgb = clean.toLongOrNull(16) ?: 0x2A5BF0L
    return Color(0xFF000000L or (rgb and 0xFFFFFFL))
}

object DominantColorCache {
    private val cache = LruCache<String, Int>(80)

    fun clear() {
        cache.evictAll()
    }

    suspend fun extract(context: Context, url: String): Color? {
        if (url.isBlank()) return null
        val thumb = sizedThumb(url, 64)
        cache.get(thumb)?.let { return Color(it) }
        return withContext(Dispatchers.Default) {
            val req = ImageRequest.Builder(context)
                .data(thumb)
                .size(32, 32)
                .allowHardware(false)
                .build()
            val result = runCatching { Coil.imageLoader(context).execute(req) }.getOrNull() as? SuccessResult
            val drawable = result?.drawable ?: return@withContext null
            val bmp = (drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return@withContext null
            val sampled = sampleBitmap(bmp) ?: return@withContext null
            cache.put(thumb, sampled)
            Color(sampled)
        }
    }

    private fun sampleBitmap(bmp: Bitmap): Int? {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return null
        var weightedR = 0.0
        var weightedG = 0.0
        var weightedB = 0.0
        var totalWeight = 0.0
        val stepX = (w / 16).coerceAtLeast(1)
        val stepY = (h / 16).coerceAtLeast(1)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val px = bmp.getPixel(x, y)
                val r = AndroidColor.red(px) / 255.0
                val g = AndroidColor.green(px) / 255.0
                val b = AndroidColor.blue(px) / 255.0
                val maxC = maxOf(r, g, b)
                val minC = minOf(r, g, b)
                val sat = if (maxC > 0) (maxC - minC) / maxC else 0.0
                val lum = 0.2126 * r + 0.7152 * g + 0.0722 * b
                if (lum in 0.07..0.93) {
                    val weight = (0.25 + sat * 2.2) * (1.15 - abs(lum - 0.5))
                    weightedR += r * weight
                    weightedG += g * weight
                    weightedB += b * weight
                    totalWeight += weight
                }
                x += stepX
            }
            y += stepY
        }
        if (totalWeight <= 0.0) return null
        val hsv = FloatArray(3)
        AndroidColor.RGBToHSV(
            ((weightedR / totalWeight) * 255).toInt().coerceIn(0, 255),
            ((weightedG / totalWeight) * 255).toInt().coerceIn(0, 255),
            ((weightedB / totalWeight) * 255).toInt().coerceIn(0, 255),
            hsv
        )
        hsv[1] = (hsv[1] * 1.15f).coerceIn(0.32f, 0.88f)
        hsv[2] = hsv[2].coerceIn(0.38f, 0.58f)
        return AndroidColor.HSVToColor(hsv)
    }
}
