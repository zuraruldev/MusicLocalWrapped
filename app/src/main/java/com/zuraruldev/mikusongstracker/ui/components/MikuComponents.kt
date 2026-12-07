package com.zuraruldev.mikusongstracker.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zuraruldev.mikusongstracker.R
import com.zuraruldev.mikusongstracker.ui.theme.MikuColors

/**
 * Time-range filter options shared by the Home summary and ranked drill-down screens.
 */
enum class TimePeriod {
    TODAY,
    MONTH,
    YEAR,
}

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
 * Dark-teal rounded container card matching MikuRay's 20dp card geometry.
 */
@Composable
fun MikuCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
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
 * Compact section title row with a leading icon tinted in Miku primary teal.
 */
@Composable
fun MikuSectionHeader(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MikuColors.Primary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MikuColors.Primary,
        )
    }
}

/**
 * Three-way segmented pill for Today / Month / Year; disables Today & Month when viewing past years.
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
        shape = RoundedCornerShape(999.dp),
        color = MikuColors.ChipSurface,
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TimePeriod.entries.forEach { period ->
                val enabled = !lockedToYear || period == TimePeriod.YEAR
                val isSelected = selected == period
                val label = when (period) {
                    TimePeriod.TODAY -> "Today"
                    TimePeriod.MONTH -> "Month"
                    TimePeriod.YEAR -> "Year"
                }
                val backgroundColor = if (isSelected) MikuColors.PrimaryContainer else Color.Transparent
                val textColor = when {
                    !enabled -> MikuColors.Outline.copy(alpha = 0.55f)
                    isSelected -> MikuColors.OnPrimaryContainer
                    else -> MikuColors.OnSurfaceVariant
                }
                Surface(
                    onClick = { if (enabled) onSelect(period) },
                    enabled = enabled,
                    shape = RoundedCornerShape(999.dp),
                    color = backgroundColor,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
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
 * Framed MikuRay banner card with gradient scrim, circular Miku avatar, and greeting copy.
 */
@Composable
fun MikuBannerCard(
    greetingName: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(136.dp),
        shape = RoundedCornerShape(22.dp),
        color = MikuColors.CardElevated,
        border = BorderStroke(1.dp, MikuColors.SecondaryContainer.copy(alpha = 0.7f)),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(id = R.drawable.uwu_banner_sheet),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // Keep left-aligned greeting legible regardless of bright spots in banner artwork.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                MikuColors.Background.copy(alpha = 0.92f),
                                MikuColors.Card.copy(alpha = 0.72f),
                                MikuColors.Background.copy(alpha = 0.35f),
                            ),
                        ),
                    ),
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    modifier = Modifier.size(64.dp),
                    shape = CircleShape,
                    color = MikuColors.PrimaryContainer,
                    border = BorderStroke(2.dp, MikuColors.Primary),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.uwu_icon_miku),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Hi, $greetingName",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MikuColors.OnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MikuColors.OnPrimaryContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
