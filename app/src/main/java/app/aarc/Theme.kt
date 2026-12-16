package app.aarc

import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs

// Monet, done by the app itself: the system's dynamic-color resources are only filled in when the OS
// runs its theme service, which not every Android-based OS does. The wallpaper colours themselves
// (WallpaperManager, API 27+, no permission needed) are always available, so build the palette from those.

private fun readWallpaperSeed(ctx: Context): Color? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return null
    return runCatching {
        WallpaperManager.getInstance(ctx)
            .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            ?.primaryColor
            ?.let { Color(it.toArgb()) }
    }.getOrNull()
}

/** The wallpaper's main colour, kept up to date when the wallpaper changes. Null if the OS gives none. */
@Composable
fun rememberWallpaperSeed(): Color? {
    val ctx = LocalContext.current
    var seed by remember { mutableStateOf(readWallpaperSeed(ctx)) }
    DisposableEffect(Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return@DisposableEffect onDispose {}
        val wm = WallpaperManager.getInstance(ctx)
        val listener = WallpaperManager.OnColorsChangedListener { _, _ -> seed = readWallpaperSeed(ctx) }
        runCatching { wm.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper())) }
        onDispose { runCatching { wm.removeOnColorsChangedListener(listener) } }
    }
    return seed
}

private class Hsl(val h: Float, val s: Float, val l: Float)

private fun toHsl(c: Color): Hsl {
    val r = c.red
    val g = c.green
    val b = c.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val d = max - min
    val l = (max + min) / 2f
    if (d == 0f) return Hsl(0f, 0f, l)
    val s = d / (1f - abs(2f * l - 1f))
    var h = when (max) {
        r -> ((g - b) / d) % 6f
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    } * 60f
    if (h < 0f) h += 360f
    return Hsl(h, s, l)
}

private fun hsl(h: Float, s: Float, l: Float): Color {
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = l - c / 2f
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color((r + m).coerceIn(0f, 1f), (g + m).coerceIn(0f, 1f), (b + m).coerceIn(0f, 1f))
}

/** A Material 3 colour scheme whose tones are all derived from [seed] (same idea as Android's Monet). */
fun monetScheme(seed: Color, dark: Boolean): ColorScheme {
    val base = toHsl(seed)
    val h = base.h
    val sat = base.s.coerceIn(.40f, .75f) // keep it clearly coloured, never neon or grey
    val tert = (h + 60f) % 360f
    fun p(t: Int) = hsl(h, sat, t / 100f)
    fun sec(t: Int) = hsl(h, sat * .45f, t / 100f)
    fun ter(t: Int) = hsl(tert, sat * .8f, t / 100f)
    fun n(t: Int) = hsl(h, .07f, t / 100f)   // neutrals carry a faint tint of the seed
    fun nv(t: Int) = hsl(h, .12f, t / 100f)
    return if (!dark) lightColorScheme(
        primary = p(40), onPrimary = Color.White, primaryContainer = p(90), onPrimaryContainer = p(10),
        secondary = sec(40), onSecondary = Color.White, secondaryContainer = sec(90), onSecondaryContainer = sec(10),
        tertiary = ter(40), onTertiary = Color.White, tertiaryContainer = ter(90), onTertiaryContainer = ter(10),
        background = n(98), onBackground = n(10), surface = n(98), onSurface = n(10),
        surfaceVariant = nv(90), onSurfaceVariant = nv(30), outline = nv(50), outlineVariant = nv(80),
        inverseSurface = n(20), inverseOnSurface = n(95), inversePrimary = p(80), surfaceTint = p(40),
        surfaceDim = n(87), surfaceBright = n(98), surfaceContainerLowest = Color.White,
        surfaceContainerLow = n(96), surfaceContainer = n(94), surfaceContainerHigh = n(92), surfaceContainerHighest = n(90),
    ) else darkColorScheme(
        primary = p(80), onPrimary = p(20), primaryContainer = p(30), onPrimaryContainer = p(90),
        secondary = sec(80), onSecondary = sec(20), secondaryContainer = sec(30), onSecondaryContainer = sec(90),
        tertiary = ter(80), onTertiary = ter(20), tertiaryContainer = ter(30), onTertiaryContainer = ter(90),
        background = n(6), onBackground = n(90), surface = n(6), onSurface = n(90),
        surfaceVariant = nv(30), onSurfaceVariant = nv(80), outline = nv(60), outlineVariant = nv(30),
        inverseSurface = n(90), inverseOnSurface = n(20), inversePrimary = p(40), surfaceTint = p(80),
        surfaceDim = n(6), surfaceBright = n(24), surfaceContainerLowest = n(4),
        surfaceContainerLow = n(10), surfaceContainer = n(12), surfaceContainerHigh = n(17), surfaceContainerHighest = n(22),
    )
}
