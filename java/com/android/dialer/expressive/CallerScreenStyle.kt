/*
 * Copyright (C) 2024-2026 Lunaris AOSP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License
 */

package com.android.dialer.expressive

import android.app.WallpaperManager
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.toShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.preference.PreferenceManager
import com.android.dialer.R

internal val NdotFontFamily: FontFamily by lazy {
    runCatching {
        FontFamily(
            Font(R.font.ntype82),
            Font(DeviceFontFamilyName("ndot57")),
            Font(DeviceFontFamilyName("ndot55")),
            Font(DeviceFontFamilyName("NType 82"))
        )
    }.getOrDefault(FontFamily.Monospace)
}

internal const val CALLER_STYLE_FULLSCREEN = "fullscreen"
internal const val CALLER_STYLE_COOKIE = "cookie"
internal const val CALLER_STYLE_HYPEROS = "hyperos"
internal const val CALLER_STYLE_ONEUI9 = "oneui9"
internal const val CALLER_STYLE_COLOROS17 = "coloros17"
internal const val CALLER_STYLE_NOS_REDESIGN = "nos_redesign"
internal const val CALLER_STYLE_MATERIAL3 = "material3"
internal const val ROUNDED_CALL_CONTROLS_KEY = "rounded_call_screen_controls"

object CallerScreenStylePreferences {
    const val KEY = "caller_screen_style"
    const val LEGACY_KEY = "fullscreen_caller_photo"

    @JvmStatic
    fun readAndMigrate(preferences: SharedPreferences): String {
        val stored = preferences.getString(KEY, null)
        if (stored == CALLER_STYLE_FULLSCREEN || stored == CALLER_STYLE_COOKIE ||
            stored == CALLER_STYLE_HYPEROS || stored == CALLER_STYLE_ONEUI9 ||
            stored == CALLER_STYLE_COLOROS17 || stored == CALLER_STYLE_NOS_REDESIGN ||
            stored == CALLER_STYLE_MATERIAL3)
            return stored
        val style = if (preferences.getBoolean(LEGACY_KEY, true)) CALLER_STYLE_FULLSCREEN else CALLER_STYLE_COOKIE
        preferences.edit().putString(KEY, style).apply()
        return style
    }
}

@Composable
internal fun rememberCallerScreenStyle(): String {
    val context = LocalContext.current
    val preferences = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    var style by remember(preferences) { mutableStateOf(CallerScreenStylePreferences.readAndMigrate(preferences)) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == CallerScreenStylePreferences.KEY || key == CallerScreenStylePreferences.LEGACY_KEY)
                style = CallerScreenStylePreferences.readAndMigrate(preferences)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        style = CallerScreenStylePreferences.readAndMigrate(preferences)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return style
}

@Composable
internal fun rememberRoundedCallControls(): Boolean {
    val context = LocalContext.current
    val preferences = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    var rounded by remember(preferences) { mutableStateOf(preferences.getBoolean(ROUNDED_CALL_CONTROLS_KEY, false)) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == ROUNDED_CALL_CONTROLS_KEY)
                rounded = preferences.getBoolean(ROUNDED_CALL_CONTROLS_KEY, false)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        rounded = preferences.getBoolean(ROUNDED_CALL_CONTROLS_KEY, false)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return rounded
}

@Composable
internal fun rememberHyperOsForeground(photo: ImageBitmap?, hasFallback: Boolean): Color {
    val themeForeground = MaterialTheme.colorScheme.onSurface
    return remember(photo, hasFallback, themeForeground) {
        if (photo == null) {
            if (hasFallback) Color.White else themeForeground
        } else runCatching {
            val pixels = photo.toPixelMap()
            var luminance = 0f
            for (y in 1..5) for (x in 1..5) {
                luminance += pixels[(pixels.width * x / 6).coerceAtMost(pixels.width - 1),
                    (pixels.height * y / 6).coerceAtMost(pixels.height - 1)].luminance()
            }
            if (luminance / 25f > .5f) Color.Black else Color.White
        }.getOrDefault(themeForeground)
    }
}

@Composable
internal fun HyperOsCallerBackground(photo: ImageBitmap?, modifier: Modifier = Modifier, fallbackPhotoResId: Int = 0) {
    val context = LocalContext.current
    val wallpaper = remember(context) {
        runCatching { WallpaperManager.getInstance(context).drawable?.toBitmap()?.asImageBitmap() }.getOrNull()
    }
    val painter = when {
        wallpaper != null -> remember(wallpaper) { BitmapPainter(wallpaper) }
        photo != null -> remember(photo) { BitmapPainter(photo) }
        fallbackPhotoResId != 0 -> painterResource(fallbackPhotoResId)
        else -> null
    }
    val radius = with(LocalDensity.current) { 48.dp.toPx() }
    val blur = remember(radius) { BlurEffect(radius, radius, TileMode.Clamp) }
    Box(modifier.clipToBounds().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        if (painter != null) Image(painter, contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = 1.08f
                scaleY = 1.08f
                renderEffect = blur
            }, contentScale = ContentScale.Crop)
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.0f to Color.Black.copy(alpha = 0.22f),
                    0.45f to Color.Black.copy(alpha = 0.08f),
                    1.0f to Color.Black.copy(alpha = 0.34f)
                )
            )
        )
    }
}

@Composable
internal fun RingingAvatarHalo(
    ringing: Boolean,
    modifier: Modifier = Modifier,
    haloColor: Color = Color.White,
    cornerRadius: Dp? = null,
    content: @Composable () -> Unit
) {
    if (!ringing) {
        Box(modifier, contentAlignment = Alignment.Center) { content() }
        return
    }
    val transition = rememberInfiniteTransition(label = "ringing avatar halo")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringing avatar phase"
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val maxExpand = 18.dp.toPx()
            listOf(phase, (phase + 0.5f) % 1f).forEach { p ->
                val expand = maxExpand * p
                val alpha = (1f - p) * (1f - p) * 0.45f
                if (alpha > 0.005f) {
                    if (cornerRadius != null) {
                        val cr = cornerRadius.toPx() + expand * 0.55f
                        drawRoundRect(
                            color = haloColor.copy(alpha = alpha),
                            topLeft = Offset(-expand, -expand),
                            size = Size(size.width + expand * 2f, size.height + expand * 2f),
                            cornerRadius = CornerRadius(cr, cr),
                            style = Stroke(width = 1.6.dp.toPx())
                        )
                    } else {
                        drawCircle(
                            color = haloColor.copy(alpha = alpha),
                            radius = size.minDimension / 2f + expand,
                            center = center,
                            style = Stroke(width = 1.6.dp.toPx())
                        )
                    }
                }
            }
        }
        content()
    }
}

@Composable
internal fun HyperOsCallerAvatar(
    photo: ImageBitmap?,
    modifier: Modifier = Modifier,
    fallbackPhotoResId: Int = 0,
    ringing: Boolean = false
) {
    val painter = when {
        photo != null -> remember(photo) { BitmapPainter(photo) }
        fallbackPhotoResId != 0 -> painterResource(fallbackPhotoResId)
        else -> null
    }
    RingingAvatarHalo(ringing = ringing, modifier = modifier, haloColor = Color.White, cornerRadius = 24.dp) {
        Surface(
            Modifier.fillMaxSize().shadow(10.dp, RoundedCornerShape(24.dp), ambientColor = Color.Black.copy(alpha = 0.25f)),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f))
        ) {
            if (painter != null) Image(painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                Symbol(DialerSymbol.Person, modifier = Modifier.fillMaxSize(.7f))
            }
        }
    }
}

@Composable
internal fun OneUiCallerBackground(photo: ImageBitmap?, modifier: Modifier = Modifier, fallbackPhotoResId: Int = 0) {
    val context = LocalContext.current
    val wallpaper = remember(context) {
        runCatching { WallpaperManager.getInstance(context).drawable?.toBitmap()?.asImageBitmap() }.getOrNull()
    }
    val painter = when {
        wallpaper != null -> remember(wallpaper) { BitmapPainter(wallpaper) }
        photo != null -> remember(photo) { BitmapPainter(photo) }
        fallbackPhotoResId != 0 -> painterResource(fallbackPhotoResId)
        else -> null
    }
    val radius = with(LocalDensity.current) { 20.dp.toPx() }
    val blur = remember(radius) { BlurEffect(radius, radius, TileMode.Clamp) }
    Box(modifier.clipToBounds().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        if (painter != null) Image(painter, contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = 1.08f
                scaleY = 1.08f
                renderEffect = blur
            }, contentScale = ContentScale.Crop)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.35f),
                            Color.Black.copy(alpha = 0.15f),
                            Color.Black.copy(alpha = 0.30f)
                        )
                    )
                )
        )
    }
}

@Composable
internal fun OneUiCallerAvatar(
    photo: ImageBitmap?,
    modifier: Modifier = Modifier,
    fallbackPhotoResId: Int = 0,
    ringing: Boolean = false
) {
    val painter = when {
        photo != null -> remember(photo) { BitmapPainter(photo) }
        fallbackPhotoResId != 0 -> painterResource(fallbackPhotoResId)
        else -> null
    }
    RingingAvatarHalo(ringing = ringing, modifier = modifier, haloColor = Color.White) {
        Surface(
            Modifier.fillMaxSize().shadow(12.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.35f)),
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.20f),
            contentColor = Color.White,
            border = BorderStroke(
                1.5.dp,
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.16f))
                )
            )
        ) {
            if (painter != null) Image(painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                Symbol(DialerSymbol.Person, modifier = Modifier.fillMaxSize(.6f))
            }
        }
    }
}

@Composable
internal fun ColorOsCallerBackground(photo: ImageBitmap?, modifier: Modifier = Modifier, fallbackPhotoResId: Int = 0) {
    val context = LocalContext.current
    val wallpaper = remember(context) {
        runCatching { WallpaperManager.getInstance(context).drawable?.toBitmap()?.asImageBitmap() }.getOrNull()
    }
    val painter = when {
        wallpaper != null -> remember(wallpaper) { BitmapPainter(wallpaper) }
        photo != null -> remember(photo) { BitmapPainter(photo) }
        fallbackPhotoResId != 0 -> painterResource(fallbackPhotoResId)
        else -> null
    }
    val radius = with(LocalDensity.current) { 18.dp.toPx() }
    val blur = remember(radius) { BlurEffect(radius, radius, TileMode.Clamp) }
    Box(modifier.clipToBounds().background(Color(0xFF0E1014))) {
        if (painter != null) Image(painter, contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = 1.08f
                scaleY = 1.08f
                renderEffect = blur
            }, contentScale = ContentScale.Crop)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.36f),
                        0.32f to Color.Black.copy(alpha = 0.14f),
                        0.68f to Color.Black.copy(alpha = 0.24f),
                        1.0f to Color.Black.copy(alpha = 0.42f)
                    )
                )
        )
    }
}

@Composable
internal fun ColorOsCallerAvatar(
    photo: ImageBitmap?,
    modifier: Modifier = Modifier,
    fallbackPhotoResId: Int = 0,
    ringing: Boolean = false
) {
    val painter = when {
        photo != null -> remember(photo) { BitmapPainter(photo) }
        fallbackPhotoResId != 0 -> painterResource(fallbackPhotoResId)
        else -> null
    }
    RingingAvatarHalo(ringing = ringing, modifier = modifier, haloColor = Color.White) {
        Surface(
            Modifier
                .fillMaxSize()
                .shadow(
                    elevation = 8.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = 0.32f),
                    spotColor = Color.Black.copy(alpha = 0.24f)
                ),
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.16f),
            contentColor = Color.White,
            border = BorderStroke(
                1.dp,
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.48f),
                        Color.White.copy(alpha = 0.14f)
                    )
                )
            )
        ) {
            if (painter != null) {
                Image(painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Symbol(DialerSymbol.Person, modifier = Modifier.fillMaxSize(0.58f))
                }
            }
        }
    }
}

@Composable
internal fun rememberPhotoAccentColor(photo: ImageBitmap?, fallback: Color): Color {
    val monochrome = LocalMonochromeTheme.current
    return remember(photo, fallback, monochrome) {
        if (photo == null || monochrome) return@remember fallback
        runCatching {
            val pixels = photo.toPixelMap()
            var rSum = 0f
            var gSum = 0f
            var bSum = 0f
            var weightSum = 0f
            for (y in 1..6) for (x in 1..6) {
                val c = pixels[
                    (pixels.width * x / 7).coerceAtMost(pixels.width - 1),
                    (pixels.height * y / 7).coerceAtMost(pixels.height - 1)
                ]
                val maxC = maxOf(c.red, c.green, c.blue)
                val minC = minOf(c.red, c.green, c.blue)
                val sat = if (maxC > 0f) (maxC - minC) / maxC else 0f
                val w = 0.25f + sat * 2.5f
                rSum += c.red * w
                gSum += c.green * w
                bSum += c.blue * w
                weightSum += w
            }
            if (weightSum <= 0f) fallback
            else {
                val sampled = Color(rSum / weightSum, gSum / weightSum, bSum / weightSum, 1f)
                lerp(fallback, sampled, 0.38f)
            }
        }.getOrDefault(fallback)
    }
}

@Composable
internal fun Material3CallerBackground(
    modifier: Modifier = Modifier,
    photo: ImageBitmap? = null,
    held: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val baseAccent = if (held) colors.tertiaryContainer else colors.primaryContainer
    val adaptiveAccent = rememberPhotoAccentColor(photo, baseAccent)
    val topWash by animateColorAsState(
        targetValue = (if (held) colors.tertiaryContainer else adaptiveAccent).copy(alpha = 0.28f),
        animationSpec = tween(420),
        label = "m3_bg_top_wash"
    )
    Box(modifier.background(colors.surfaceContainerLowest)) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.0f to topWash,
                    0.38f to colors.surfaceContainerLow.copy(alpha = 0.72f),
                    0.76f to colors.surfaceContainerLowest,
                    1.0f to colors.surfaceContainerLowest
                )
            )
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Material3CallerAvatar(
    photo: ImageBitmap?,
    modifier: Modifier = Modifier,
    fallbackPhotoResId: Int = 0,
    ringing: Boolean = false,
    connecting: Boolean = false,
    active: Boolean = false,
    held: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val painter = when {
        photo != null -> remember(photo) { BitmapPainter(photo) }
        fallbackPhotoResId != 0 -> painterResource(fallbackPhotoResId)
        else -> null
    }
    val cookieShape = MaterialShapes.Cookie9Sided.toShape()
    val animateBacking = ringing || connecting
    val adaptiveAccent = rememberPhotoAccentColor(photo, colors.primaryContainer)
    val backingTint by animateColorAsState(
        targetValue = if (held) colors.tertiaryContainer.copy(alpha = 0.44f)
        else adaptiveAccent.copy(alpha = 0.46f),
        animationSpec = tween(320),
        label = "m3_avatar_backing_tint"
    )
    val backingBorder by animateColorAsState(
        targetValue = when {
            held -> colors.tertiary.copy(alpha = 0.34f)
            active -> colors.primary.copy(alpha = 0.32f)
            else -> colors.primary.copy(alpha = 0.18f)
        },
        animationSpec = tween(320),
        label = "m3_avatar_backing_border"
    )

    // Smooth choreographed entrance + state-driven presence (dims & shrinks slightly when on hold)
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    var connectPulse by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (active) {
            connectPulse = true
            kotlinx.coroutines.delay(240)
            connectPulse = false
        }
    }
    val heroScale by animateFloatAsState(
        targetValue = when {
            !entered -> 0.86f
            held -> 0.92f
            connectPulse -> 1.05f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.64f, stiffness = 360f),
        label = "m3_avatar_hero_scale"
    )
    val heroAlpha by animateFloatAsState(
        targetValue = when {
            !entered -> 0f
            held -> 0.68f
            else -> 1f
        },
        animationSpec = tween(260),
        label = "m3_avatar_hero_alpha"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "m3_avatar_motion")
    val backingRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(26000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "m3_avatar_spin"
    )
    val backingScale by infiniteTransition.animateFloat(
        initialValue = 0.97f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "m3_avatar_breathe"
    )

    RingingAvatarHalo(
        ringing = ringing,
        modifier = modifier.graphicsLayer {
            scaleX = heroScale
            scaleY = heroScale
            alpha = heroAlpha
        },
        haloColor = colors.primary
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // Expressive tonal scalloped backing plate that gently rotates while ringing/dialing
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (animateBacking) {
                            rotationZ = backingRotation
                            scaleX = backingScale
                            scaleY = backingScale
                        }
                    },
                shape = cookieShape,
                color = backingTint,
                border = BorderStroke(if (active || held) 1.5.dp else 1.dp, backingBorder)
            ) {}

            // Upright scalloped portrait
            Surface(
                modifier = Modifier.fillMaxSize(0.86f),
                shape = cookieShape,
                color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
                tonalElevation = 2.dp
            ) {
                if (painter != null) {
                    Image(painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        Symbol(DialerSymbol.Person, modifier = Modifier.fillMaxSize(0.50f))
                    }
                }
            }

            // Crisp On-Hold pause badge at bottom-end of the hero portrait
            AnimatedVisibility(
                visible = held,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.7f, animationSpec = spring(0.65f, 450f)),
                exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.7f)
            ) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = CircleShape,
                    color = colors.tertiaryContainer,
                    contentColor = colors.onTertiaryContainer,
                    tonalElevation = 3.dp,
                    border = BorderStroke(2.dp, colors.surfaceContainerLowest)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Symbol(DialerSymbol.Pause, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun NosRedesignCallerBackground(
    photo: ImageBitmap?,
    modifier: Modifier = Modifier,
    fallbackPhotoResId: Int = 0
) {
    val context = LocalContext.current
    val wallpaper = remember(context) {
        runCatching { WallpaperManager.getInstance(context).drawable?.toBitmap()?.asImageBitmap() }.getOrNull()
    }
    val painter = when {
        wallpaper != null -> remember(wallpaper) { BitmapPainter(wallpaper) }
        photo != null -> remember(photo) { BitmapPainter(photo) }
        fallbackPhotoResId != 0 -> painterResource(fallbackPhotoResId)
        else -> null
    }
    val radius = with(LocalDensity.current) { 72.dp.toPx() }
    val blur = remember(radius) { BlurEffect(radius, radius, TileMode.Clamp) }
    Box(modifier.clipToBounds().background(Color(0xFF0A0A0A))) {
        if (painter != null) Image(
            painter = painter,
            contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = 1.25f
                scaleY = 1.25f
                renderEffect = blur
                alpha = 0.55f
            },
            contentScale = ContentScale.Crop
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.85f),
                        0.25f to Color.Black.copy(alpha = 0.55f),
                        0.50f to Color.Black.copy(alpha = 0.35f),
                        0.75f to Color.Black.copy(alpha = 0.65f),
                        1.0f to Color.Black.copy(alpha = 0.95f)
                    )
                )
        )
    }
}

@Composable
internal fun NosRedesignCallerAvatar(
    photo: ImageBitmap?,
    modifier: Modifier = Modifier,
    fallbackPhotoResId: Int = 0
) {
    val painter = when {
        photo != null -> remember(photo) { BitmapPainter(photo) }
        fallbackPhotoResId != 0 -> painterResource(fallbackPhotoResId)
        else -> null
    }
    Box(
        modifier = modifier
            .border(
                BorderStroke(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f))
                    )
                ),
                CircleShape
            )
            .padding(5.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = CircleShape,
            color = Color(0xFF1E1E1E),
            contentColor = Color.White,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
        ) {
            if (painter != null) {
                Image(painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Symbol(DialerSymbol.Person, modifier = Modifier.fillMaxSize(0.55f))
                }
            }
        }
    }
}
