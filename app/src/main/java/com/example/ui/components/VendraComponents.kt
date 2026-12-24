package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.InvoiceStatus
import com.example.data.local.SaleStatus
import com.example.ui.theme.VendraThemeExtras
import kotlinx.coroutines.delay

/**
 * Custom geometric VENDRA V monogram drawn crisply with Canvas.
 */
@Composable
fun VendraMonogram(
    size: Dp = 32.dp,
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    secondaryColor: Color = MaterialTheme.colorScheme.tertiary,
    progress: Float = 1f,
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeWidth = w * 0.145f

        val leftPath = Path().apply {
            moveTo(w * 0.14f, h * 0.18f)
            lineTo(w * 0.50f, h * 0.84f)
        }
        val rightPath = Path().apply {
            moveTo(w * 0.86f, h * 0.18f)
            lineTo(w * 0.50f, h * 0.84f)
        }
        val innerFacet = Path().apply {
            moveTo(w * 0.34f, h * 0.18f)
            lineTo(w * 0.50f, h * 0.49f)
            lineTo(w * 0.66f, h * 0.18f)
        }

        val p1 = (progress * 1.4f).coerceIn(0f, 1f)
        val p2 = ((progress - 0.2f) * 1.4f).coerceIn(0f, 1f)
        val p3 = ((progress - 0.4f) * 1.6f).coerceIn(0f, 1f)

        if (p1 > 0f) {
            drawLine(
                color = primaryColor,
                start = Offset(w * 0.14f, h * 0.18f),
                end = Offset(
                    w * 0.14f + (w * 0.36f) * p1,
                    h * 0.18f + (h * 0.66f) * p1
                ),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Square,
            )
        }
        if (p2 > 0f) {
            drawLine(
                color = primaryColor,
                start = Offset(w * 0.86f, h * 0.18f),
                end = Offset(
                    w * 0.86f - (w * 0.36f) * p2,
                    h * 0.18f + (h * 0.66f) * p2
                ),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Square,
            )
        }
        if (p3 > 0f) {
            drawPath(
                path = innerFacet,
                color = secondaryColor.copy(alpha = 0.85f * p3),
                style = Stroke(width = strokeWidth * 0.52f, cap = StrokeCap.Round, join = StrokeJoin.Miter)
            )
        }
        // Keep leftPath/rightPath unused check clean
        leftPath.reset(); rightPath.reset()
    }
}

/**
 * Restrained VENDRA launch reveal: geometric V trace, cobalt baseline completion, and subtle Arctic sweep.
 */
@Composable
fun VendraRevealSplash(onFinished: () -> Unit) {
    val trace = remember { Animatable(0f) }
    val sweep = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        trace.animateTo(1f, animationSpec = tween(550, easing = FastOutSlowInEasing))
        sweep.animateTo(1f, animationSpec = tween(350, easing = FastOutSlowInEasing))
        delay(220)
        onFinished()
    }

    val ext = VendraThemeExtras.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(ext.heroStart, ext.heroEnd))
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            VendraMonogram(
                size = 76.dp,
                primaryColor = Color.White,
                secondaryColor = Color(0xFF7DD3FC),
                progress = trace.value,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "VENDRA",
                style = MaterialTheme.typography.headlineMedium.copy(
                    letterSpacing = 6.sp,
                    color = Color.White.copy(alpha = trace.value),
                ),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .width(120.dp * sweep.value)
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(Color(0xFF7DD3FC))
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Clarity in every transaction.",
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = Color.White.copy(alpha = 0.78f * sweep.value)
                ),
            )
        }
    }
}

@Composable
fun VendraCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val ext = VendraThemeExtras.colors
    val cardMod = if (onClick != null) modifier.clip(MaterialTheme.shapes.large).clickable(onClick = onClick) else modifier
    Surface(
        modifier = cardMod.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, ext.cardBorder),
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun LocalOnlyBadge(modifier: Modifier = Modifier) {
    val ext = VendraThemeExtras.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = ext.successContainer.copy(alpha = 0.7f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = "Local only storage",
                tint = ext.onSuccessContainer,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = "On-device",
                style = MaterialTheme.typography.labelSmall.copy(color = ext.onSuccessContainer, fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

@Composable
fun StatusPill(status: String, modifier: Modifier = Modifier) {
    val ext = VendraThemeExtras.colors
    val (bg, fg, label) = when (status) {
        SaleStatus.PAID, InvoiceStatus.PAID, InvoiceStatus.ACCEPTED -> Triple(ext.successContainer, ext.onSuccessContainer, status.lowercase().replaceFirstChar { it.uppercase() })
        SaleStatus.PARTIAL, InvoiceStatus.PARTIAL -> Triple(ext.warningContainer, ext.onWarningContainer, "Partial")
        SaleStatus.UNPAID, InvoiceStatus.OVERDUE -> Triple(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer, status.lowercase().replaceFirstChar { it.uppercase() })
        SaleStatus.REFUNDED, SaleStatus.CANCELLED, InvoiceStatus.VOID -> Triple(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant, status.lowercase().replaceFirstChar { it.uppercase() })
        "LOW STOCK" -> Triple(ext.warningContainer, ext.onWarningContainer, "Low Stock")
        "DEMO" -> Triple(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, "Sample")
        else -> Triple(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, status.lowercase().replaceFirstChar { it.uppercase() })
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = bg,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(color = fg, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

@Composable
fun EmptyStatePanel(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
fun InitialAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    val initials = name.trim().split(" ").filter { it.isNotBlank() }
        .take(2).joinToString("") { it.first().uppercaseChar().toString() }.ifEmpty { "V" }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initials,
            style = MaterialTheme.typography.labelLarge.copy(color = contentColor),
        )
    }
}
