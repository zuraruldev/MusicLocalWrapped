package com.zuraruldev.mikusongstracker.ui.components

import android.content.Context
import android.graphics.Matrix
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.PathParser
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zuraruldev.mikusongstracker.R
import com.zuraruldev.mikusongstracker.ui.theme.MikuColors
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Time-range filter options shared by the Home summary and ranked drill-down screens.
 */
enum class TimePeriod {
    TODAY,
    MONTH,
    YEAR,
}

/**
 * Corner grouping position matching MikuRay's Material 3 Expressive stacked menu cards.
 */
enum class CardGroupPosition {
    SINGLE,
    TOP,
    MIDDLE,
    BOTTOM,
}

/**
 * Returns `true` when Android's system reduced-motion setting disables animations.
 */
fun isReducedMotionEnabled(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
}.getOrDefault(false)

/**
 * MikuRay-inspired scalloped flower badge rendering [R.drawable.uwu_bg_icon] behind centered content.
 */
@Composable
fun ScallopedBadge(
    modifier: Modifier = Modifier,
    containerColor: Color = MikuColors.Primary,
    contentColor: Color = MikuColors.OnPrimary,
    size: Dp = 40.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(id = R.drawable.uwu_bg_icon),
            contentDescription = null,
            colorFilter = ColorFilter.tint(containerColor),
            modifier = Modifier.fillMaxSize(),
        )
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

/**
 * Dark-teal rounded container card supporting MikuRay's standalone (`24.dp`) and grouped
 * (`28.dp` outer / `6.dp` inner) card geometry.
 */
@Composable
fun MikuCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    groupPosition: CardGroupPosition = CardGroupPosition.SINGLE,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = when (groupPosition) {
        CardGroupPosition.SINGLE -> RoundedCornerShape(24.dp)
        CardGroupPosition.TOP -> RoundedCornerShape(
            topStart = 28.dp,
            topEnd = 28.dp,
            bottomStart = 6.dp,
            bottomEnd = 6.dp,
        )
        CardGroupPosition.MIDDLE -> RoundedCornerShape(6.dp)
        CardGroupPosition.BOTTOM -> RoundedCornerShape(
            topStart = 6.dp,
            topEnd = 6.dp,
            bottomStart = 28.dp,
            bottomEnd = 28.dp,
        )
    }
    val border = borderColor?.let { BorderStroke(1.5.dp, it) }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = MikuColors.Card,
            contentColor = MikuColors.OnSurface,
            border = border,
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = MikuColors.Card,
            contentColor = MikuColors.OnSurface,
            border = border,
        ) {
            Column(content = content)
        }
    }
}

/**
 * MikuRay-style circular chevron container used on the trailing edge of menu cards.
 */
@Composable
fun MikuChevronBadge(
    tint: Color = MikuColors.OnSurfaceVariant,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(28.dp),
        shape = CircleShape,
        color = MikuColors.ChipSurface,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * Section header with MikuRay's circular teal icon badge and title.
 */
@Composable
fun MikuSectionHeader(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            MikuColors.Primary,
                            Color(0xFFADCAE6),
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MikuColors.OnPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MikuColors.Primary,
        )
    }
}

/**
 * Three-way segmented pill for Today / Month / Year with generous concentric spacing and
 * high-contrast MikuRay active fill (`Primary` / `OnPrimary`).
 */
@Composable
fun PeriodSegmentedPill(
    selected: TimePeriod,
    lockedToYear: Boolean,
    onSelect: (TimePeriod) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = MikuColors.ChipSurface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TimePeriod.entries.forEach { period ->
                val enabled = !lockedToYear || period == TimePeriod.YEAR
                val isSelected = enabled && selected == period
                val label = when (period) {
                    TimePeriod.TODAY -> "Today"
                    TimePeriod.MONTH -> "Month"
                    TimePeriod.YEAR -> "Year"
                }
                val backgroundColor = if (isSelected) MikuColors.Primary else Color.Transparent
                val textColor = when {
                    !enabled -> MikuColors.Outline.copy(alpha = 0.55f)
                    isSelected -> MikuColors.OnPrimary
                    else -> MikuColors.OnSurfaceVariant
                }
                Surface(
                    onClick = { if (enabled) onSelect(period) },
                    enabled = enabled,
                    shape = RoundedCornerShape(22.dp),
                    color = backgroundColor,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                        .semantics {
                            role = Role.Tab
                            this.selected = isSelected
                        },
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * MikuRay-faithful greeting banner card (`uwu_layout_bottom_sheet_main_menu.xml`):
 * - Outer `28.dp` `MikuColors.Card` frame with `12.dp` inset
 * - Inner `150.dp` `19.dp`-rounded `uwu_banner_sheet` artwork with flat uniform tint (no black fade)
 * - Animated constellation particle overlay (respecting user toggle and Android reduced motion)
 * - Bottom-aligned `60.dp` `uwu_banner_profile` avatar masked with MikuRay's `cookie_9` SVG + white stroke
 * - Bold white marquee greeting and playful Miku tagline
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MikuBannerCard(
    greetingName: String,
    subtitle: String,
    particlesEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { isReducedMotionEnabled(context) }
    val animateParticles = particlesEnabled && !reducedMotion

    val textShadow = remember {
        Shadow(
            color = Color(0xCC000000),
            offset = Offset(0f, 1.5f),
            blurRadius = 6f,
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MikuColors.Card,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .height(150.dp)
                .clip(RoundedCornerShape(19.dp)),
        ) {
            Image(
                painter = painterResource(id = R.drawable.uwu_banner_sheet),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            // Uniform light card tint matching MikuRay's flat dim layer (zero black gradient fade).
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MikuColors.Card.copy(alpha = 0.24f)),
            )

            if (particlesEnabled) {
                MikuParticlesOverlay(
                    animate = animateParticles,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Cookie9Avatar(
                    drawableRes = R.drawable.uwu_banner_profile,
                    size = 60.dp,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Hi, $greetingName",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            shadow = textShadow,
                        ),
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(),
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            shadow = textShadow,
                        ),
                        color = Color.White.copy(alpha = 0.94f),
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(),
                    )
                }
            }
        }
    }
}

@Composable
fun Cookie9Avatar(
    drawableRes: Int,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val strokePx = with(density) { 3.dp.toPx() }
    val cookieShape = remember { Cookie9Shape }

    Box(
        modifier = modifier
            .size(size)
            .drawWithContent {
                drawContent()
                val outlinePath = buildCookie9ComposePath(this.size.width, this.size.height)
                drawPath(
                    path = outlinePath,
                    color = Color.White,
                    style = Stroke(width = strokePx),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(cookieShape),
        )
    }
}

private class BannerParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val radiusDp: Float,
)

@Composable
private fun MikuParticlesOverlay(
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val particles = remember {
        val rng = Random(39_2026)
        List(BANNER_PARTICLE_COUNT) {
            val angle = rng.nextFloat() * (2f * Math.PI.toFloat())
            val speed = 0.045f + rng.nextFloat() * 0.065f // fraction of width/height per second
            BannerParticle(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                vx = cos(angle) * speed,
                vy = sin(angle) * speed * 1.4f,
                radiusDp = 1.4f + rng.nextFloat() * 2.4f,
            )
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(animate, lifecycleOwner) {
        if (!animate) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastMs = SystemClock.uptimeMillis()
            while (true) {
                delay(BANNER_PARTICLE_FRAME_MS)
                val nowMs = SystemClock.uptimeMillis()
                val dtSec = ((nowMs - lastMs) / 1000f).coerceIn(0f, 0.08f)
                lastMs = nowMs
                for (p in particles) {
                    p.x += p.vx * dtSec
                    p.y += p.vy * dtSec
                    if (p.x < 0f) {
                        p.x = 0f
                        p.vx = -p.vx
                    } else if (p.x > 1f) {
                        p.x = 1f
                        p.vx = -p.vx
                    }
                    if (p.y < 0f) {
                        p.y = 0f
                        p.vy = -p.vy
                    } else if (p.y > 1f) {
                        p.y = 1f
                        p.vy = -p.vy
                    }
                }
                frameTick = nowMs
            }
        }
    }

    Canvas(modifier = modifier) {
        // Read frameTick so Compose redraws on each animation frame.
        val tick = frameTick
        if (tick < 0L) return@Canvas

        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val maxLineDistPx = 86.dp.toPx()
        val lineStrokePx = 1.dp.toPx()
        val dotColor = MikuColors.Primary

        for (i in particles.indices) {
            val a = particles[i]
            val ax = a.x * w
            val ay = a.y * h
            for (j in i + 1 until particles.size) {
                val b = particles[j]
                val bx = b.x * w
                val by = b.y * h
                val dist = hypot(ax - bx, ay - by)
                if (dist < maxLineDistPx) {
                    val alpha = (1f - dist / maxLineDistPx) * 0.45f
                    drawLine(
                        color = dotColor.copy(alpha = alpha),
                        start = Offset(ax, ay),
                        end = Offset(bx, by),
                        strokeWidth = lineStrokePx,
                    )
                }
            }
        }

        for (p in particles) {
            drawCircle(
                color = dotColor.copy(alpha = 0.72f),
                radius = p.radiusDp.dp.toPx(),
                center = Offset(p.x * w, p.y * h),
            )
        }
    }
}

private const val BANNER_PARTICLE_COUNT = 34
private const val BANNER_PARTICLE_FRAME_MS = 33L
private const val COOKIE9_VIEWBOX_SIZE = 323.988f
private const val COOKIE9_TRANSLATE_X = -28.006f
private const val COOKIE9_TRANSLATE_Y = -27.881f

// Exact SVG path from MikuRay's res/raw/uwu_shape_cookie_9.svg
private const val COOKIE9_SVG_PATH =
    "M154.828 43.2757C156.574 41.8498 157.448 41.1369 158.245 40.5351C177.03 26.3549 202.97 26.3549 221.755 40.5351" +
        "C222.552 41.1369 223.425 41.8498 225.172 43.2757C225.952 43.9121 226.342 44.2304 226.727 44.5333" +
        "C235.567 51.4788 246.406 55.4148 257.652 55.7636C258.143 55.7788 258.647 55.7851 259.654 55.7976" +
        "C261.911 55.8255 263.039 55.8395 264.037 55.8898C287.563 57.0742 307.435 73.7107 312.689 96.6205" +
        "C312.912 97.5929 313.121 98.6991 313.541 100.912C313.728 101.899 313.822 102.393 313.922 102.872" +
        "C316.219 113.862 321.986 123.828 330.377 131.308C330.743 131.635 331.125 131.963 331.888 132.618" +
        "C333.599 134.087 334.454 134.821 335.187 135.5C352.445 151.495 356.95 176.983 346.215 197.903" +
        "C345.76 198.791 345.208 199.773 344.104 201.737C343.611 202.613 343.364 203.052 343.132 203.483" +
        "C337.812 213.375 335.809 224.708 337.418 235.82C337.488 236.304 337.569 236.8 337.732 237.792" +
        "C338.096 240.014 338.278 241.125 338.402 242.115C341.318 265.436 328.347 287.851 306.647 296.992" +
        "C305.726 297.379 304.67 297.778 302.559 298.574C301.617 298.93 301.146 299.107 300.69 299.289" +
        "C290.241 303.455 281.406 310.852 275.48 320.395C275.221 320.811 274.964 321.243 274.449 322.108" +
        "C273.297 324.043 272.721 325.011 272.178 325.849C259.387 345.584 235.011 354.436 212.498 347.521" +
        "C211.543 347.228 210.477 346.856 208.347 346.112C207.396 345.78 206.921 345.614 206.455 345.461" +
        "C195.767 341.951 184.233 341.951 173.545 345.461C173.079 345.614 172.603 345.78 171.652 346.112" +
        "C169.522 346.856 168.457 347.228 167.502 347.521C144.989 354.436 120.613 345.584 107.822 325.849" +
        "C107.279 325.011 106.703 324.043 105.55 322.108C105.036 321.243 104.779 320.811 104.52 320.395" +
        "C98.5939 310.852 89.7583 303.455 79.3096 299.289C78.8539 299.107 78.3827 298.93 77.4404 298.574" +
        "C75.3294 297.778 74.274 297.379 73.3529 296.992C51.6523 287.851 38.6819 265.436 41.598 242.115" +
        "C41.7218 241.125 41.9039 240.014 42.2682 237.792C42.4308 236.8 42.5121 236.304 42.5822 235.82" +
        "C44.1908 224.708 42.188 213.375 36.8675 203.483C36.6354 203.052 36.389 202.613 35.8962 201.737" +
        "C34.7921 199.773 34.2401 198.791 33.7845 197.903C23.0499 176.983 27.5544 151.495 44.8128 135.5" +
        "C45.5454 134.821 46.4007 134.087 48.1113 132.618C48.875 131.963 49.2568 131.635 49.6228 131.308" +
        "C58.0134 123.828 63.7804 113.862 66.0777 102.872C66.1779 102.393 66.2715 101.899 66.4588 100.912" +
        "C66.8783 98.6991 67.088 97.5928 67.311 96.6205C72.5652 73.7107 92.4369 57.0742 115.962 55.8898" +
        "C116.961 55.8395 118.089 55.8255 120.346 55.7976C121.353 55.7851 121.857 55.7788 122.347 55.7636" +
        "C133.594 55.4148 144.432 51.4788 153.272 44.5333C153.658 44.2304 154.048 43.9121 154.828 43.2757Z"

private val Cookie9RawPath: android.graphics.Path by lazy {
    PathParser.createPathFromPathData(COOKIE9_SVG_PATH)
}

private fun buildCookie9ComposePath(width: Float, height: Float): Path {
    val androidPath = android.graphics.Path(Cookie9RawPath)
    val matrix = Matrix().apply {
        postTranslate(COOKIE9_TRANSLATE_X, COOKIE9_TRANSLATE_Y)
        postScale(width / COOKIE9_VIEWBOX_SIZE, height / COOKIE9_VIEWBOX_SIZE)
    }
    androidPath.transform(matrix)
    return androidPath.asComposePath()
}

private val Cookie9Shape = GenericShape { size, _ ->
    addPath(buildCookie9ComposePath(size.width, size.height))
}
