package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.MoneyFormatter
import com.example.core.PaymentShareSlice
import com.example.core.SalesTrendReport
import com.example.ui.theme.TabularAmountStyle
import com.example.ui.theme.VendraThemeExtras
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class ChartDisplayMode(val label: String) {
    LINE("Line"),
    BAR("Bar"),
}

/**
 * Interactive Compose Canvas sales trend chart supporting both smooth area-line and grouped-bar
 * modes with optional expenses overlay, animated entry, and tap/drag scrubbing inspection.
 */
@Composable
fun InteractiveSalesTrendChart(
    report: SalesTrendReport,
    currency: String,
    displayMode: ChartDisplayMode,
    selectedIndex: Int?,
    onSelectIndex: (Int?) -> Unit,
    showExpensesOverlay: Boolean = true,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val points = report.points
    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val errorColor = MaterialTheme.colorScheme.error
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val textMeasurer = rememberTextMeasurer()

    val animProgress = remember { Animatable(0f) }
    LaunchedEffect(report.granularity, displayMode, report.totalRevenueMinor, report.totalExpensesMinor) {
        animProgress.snapTo(0f)
        animProgress.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
    }

    val maxMinor = remember(points, showExpensesOverlay) {
        val rawMax = points.maxOfOrNull { p ->
            if (showExpensesOverlay) max(p.revenueMinor, p.expensesMinor) else p.revenueMinor
        } ?: 0L
        niceCeilingMinor(rawMax)
    }

    val chartHeight = if (compact) 168.dp else 228.dp
    val yAxisReservedDp = if (compact) 46.dp else 56.dp
    val axisTextStyle = remember(labelColor, compact) {
        TextStyle(
            color = labelColor,
            fontSize = if (compact) 9.sp else 10.sp,
            fontWeight = FontWeight.Medium,
        )
    }

    val chartSummary = remember(report, currency) {
        val peak = report.peakPoint
        val peakDesc = if (peak != null) {
            "Peak ${peak.detailLabel} at ${MoneyFormatter.format(peak.revenueMinor, currency)}"
        } else {
            "No sales recorded"
        }
        "${report.granularity.rangeTitle}, total ${MoneyFormatter.format(report.totalRevenueMinor, currency)}. $peakDesc."
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(chartHeight)
            .semantics { contentDescription = chartSummary },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(points.size, yAxisReservedDp) {
                    if (points.isEmpty()) return@pointerInput
                    val leftPad = yAxisReservedDp.toPx()
                    val rightPad = 12.dp.toPx()
                    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    detectTapGestures { offset ->
                        val idx = xToBucketIndex(offset.x, leftPad, plotW, points.size)
                        onSelectIndex(idx)
                    }
                }
                .pointerInput(points.size, yAxisReservedDp) {
                    if (points.isEmpty()) return@pointerInput
                    val leftPad = yAxisReservedDp.toPx()
                    val rightPad = 12.dp.toPx()
                    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val idx = xToBucketIndex(change.position.x, leftPad, plotW, points.size)
                        onSelectIndex(idx)
                    }
                },
        ) {
            if (points.isEmpty()) return@Canvas
            val progress = animProgress.value
            val leftPad = yAxisReservedDp.toPx()
            val rightPad = 12.dp.toPx()
            val topPad = 12.dp.toPx()
            val bottomPad = 24.dp.toPx()
            val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
            val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            val baselineY = topPad + plotH

            // Horizontal gridlines & Y-axis compact currency labels
            val gridSteps = if (compact) 2 else 3
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
            for (step in 0..gridSteps) {
                val frac = step.toFloat() / gridSteps.toFloat()
                val y = baselineY - plotH * frac
                drawLine(
                    color = gridColor,
                    start = Offset(leftPad, y),
                    end = Offset(size.width - rightPad, y),
                    strokeWidth = if (step == 0) 1.5.dp.toPx() else 1.dp.toPx(),
                    pathEffect = if (step == 0) null else dashEffect,
                )
                val stepMinor = (maxMinor * frac).roundToLongSafe()
                val tickText = formatCompactAxisLabel(stepMinor, currency)
                val measured = textMeasurer.measure(tickText, axisTextStyle)
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(
                        x = (leftPad - measured.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                        y = (y - measured.size.height / 2f).coerceIn(0f, size.height - measured.size.height),
                    ),
                )
            }

            val safeSelected = selectedIndex?.takeIf { it in points.indices }
            val stepX = if (points.size > 1) plotW / (points.size - 1) else 0f
            val slotW = plotW / points.size.toFloat()

            fun xForLine(idx: Int): Float =
                if (points.size == 1) leftPad + plotW / 2f else leftPad + idx * stepX

            fun xForBarCenter(idx: Int): Float = leftPad + slotW * idx + slotW / 2f

            fun yFor(minor: Long): Float {
                val ratio = (minor.toFloat() / maxMinor.toFloat()).coerceIn(0f, 1f) * progress
                return baselineY - plotH * ratio
            }

            if (displayMode == ChartDisplayMode.LINE) {
                // Vertical crosshair for selected point
                safeSelected?.let { idx ->
                    val cx = xForLine(idx)
                    drawLine(
                        color = primaryColor.copy(alpha = 0.45f),
                        start = Offset(cx, topPad),
                        end = Offset(cx, baselineY),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                    )
                }

                // Revenue smooth bezier line + vertical gradient area fill
                val revCoords = points.mapIndexed { idx, p -> Offset(xForLine(idx), yFor(p.revenueMinor)) }
                val linePath = buildSmoothPath(revCoords)
                val areaPath = Path().apply {
                    addPath(linePath)
                    lineTo(revCoords.last().x, baselineY)
                    lineTo(revCoords.first().x, baselineY)
                    close()
                }
                drawPath(
                    path = areaPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.24f),
                            primaryColor.copy(alpha = 0.02f),
                        ),
                        startY = topPad,
                        endY = baselineY,
                    ),
                )
                drawPath(
                    path = linePath,
                    color = primaryColor,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )

                // Optional Expenses overlay line
                if (showExpensesOverlay && points.any { it.expensesMinor > 0L }) {
                    val expCoords = points.mapIndexed { idx, p -> Offset(xForLine(idx), yFor(p.expensesMinor)) }
                    val expPath = buildSmoothPath(expCoords)
                    drawPath(
                        path = expPath,
                        color = errorColor.copy(alpha = 0.8f),
                        style = Stroke(
                            width = 1.8.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f),
                        ),
                    )
                }

                // Subtle dots for non-zero points + glowing highlight on selected point
                revCoords.forEachIndexed { idx, pt ->
                    val isSelected = idx == safeSelected
                    if (isSelected) {
                        drawCircle(color = primaryColor.copy(alpha = 0.2f), radius = 10.dp.toPx(), center = pt)
                        drawCircle(color = primaryColor, radius = 5.5.dp.toPx(), center = pt)
                        drawCircle(color = surfaceColor, radius = 2.5.dp.toPx(), center = pt)
                    } else if (!compact && points[idx].revenueMinor > 0L) {
                        drawCircle(color = primaryColor, radius = 2.8.dp.toPx(), center = pt)
                    }
                }
                if (showExpensesOverlay && safeSelected != null && points[safeSelected].expensesMinor > 0L) {
                    val expPt = Offset(xForLine(safeSelected), yFor(points[safeSelected].expensesMinor))
                    drawCircle(color = errorColor.copy(alpha = 0.2f), radius = 7.dp.toPx(), center = expPt)
                    drawCircle(color = errorColor, radius = 3.8.dp.toPx(), center = expPt)
                }
            } else {
                // Grouped Bar Chart Mode
                val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                val showPaired = showExpensesOverlay && points.any { it.expensesMinor > 0L }

                points.forEachIndexed { idx, point ->
                    val isSelected = idx == safeSelected
                    val dimAlpha = if (safeSelected != null && !isSelected) 0.42f else 1f
                    val slotLeft = leftPad + slotW * idx

                    if (isSelected) {
                        drawRoundRect(
                            color = primaryContainer.copy(alpha = 0.35f),
                            topLeft = Offset(slotLeft + 1.dp.toPx(), topPad),
                            size = Size((slotW - 2.dp.toPx()).coerceAtLeast(1f), plotH),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                        )
                    }

                    val revRatio = (point.revenueMinor.toFloat() / maxMinor.toFloat()).coerceIn(0f, 1f) * progress
                    val revH = plotH * revRatio

                    if (showPaired) {
                        val barW = (slotW * 0.34f).coerceIn(3.dp.toPx(), 16.dp.toPx())
                        val gap = (slotW * 0.06f).coerceIn(1.dp.toPx(), 4.dp.toPx())
                        val groupStart = xForBarCenter(idx) - (barW * 2f + gap) / 2f

                        if (revH > 0f) {
                            drawRoundRect(
                                color = primaryColor.copy(alpha = dimAlpha),
                                topLeft = Offset(groupStart, baselineY - revH),
                                size = Size(barW, revH),
                                cornerRadius = corner,
                            )
                        }
                        val expRatio = (point.expensesMinor.toFloat() / maxMinor.toFloat()).coerceIn(0f, 1f) * progress
                        val expH = plotH * expRatio
                        if (expH > 0f) {
                            drawRoundRect(
                                color = errorColor.copy(alpha = 0.8f * dimAlpha),
                                topLeft = Offset(groupStart + barW + gap, baselineY - expH),
                                size = Size(barW, expH),
                                cornerRadius = corner,
                            )
                        }
                    } else {
                        val barW = (slotW * 0.62f).coerceIn(4.dp.toPx(), 24.dp.toPx())
                        if (revH > 0f) {
                            drawRoundRect(
                                color = primaryColor.copy(alpha = dimAlpha),
                                topLeft = Offset(xForBarCenter(idx) - barW / 2f, baselineY - revH),
                                size = Size(barW, revH),
                                cornerRadius = corner,
                            )
                        }
                    }
                }
            }

            // X-axis sparse labels so text never collides on narrow phones
            val maxLabels = if (compact) 4 else 5
            val stride = max(1, ((points.size - 1).toFloat() / (maxLabels - 1).coerceAtLeast(1)).roundToInt())
            points.forEachIndexed { idx, p ->
                val shouldDraw = idx == 0 || idx == points.lastIndex || (idx % stride == 0 && points.lastIndex - idx >= stride / 2 + 1)
                if (shouldDraw) {
                    val isSelected = idx == safeSelected
                    val style = if (isSelected) {
                        axisTextStyle.copy(color = primaryColor, fontWeight = FontWeight.Bold)
                    } else {
                        axisTextStyle
                    }
                    val measured = textMeasurer.measure(p.label, style)
                    val cx = if (displayMode == ChartDisplayMode.LINE) xForLine(idx) else xForBarCenter(idx)
                    val drawX = (cx - measured.size.width / 2f).coerceIn(leftPad - 4.dp.toPx(), size.width - measured.size.width)
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(drawX, baselineY + 6.dp.toPx()),
                    )
                }
            }
        }

        if (!report.hasAnyActivity) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.88f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 14.dp, start = 36.dp),
            ) {
                Text(
                    text = "No sales in this window yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/**
 * Diverging Net Cash Flow bar chart (Emerald above zero baseline, Crimson below zero baseline).
 */
@Composable
fun NetProfitTrendBarChart(
    report: SalesTrendReport,
    currency: String,
    selectedIndex: Int?,
    onSelectIndex: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val points = report.points
    val ext = VendraThemeExtras.colors
    val successColor = ext.success
    val errorColor = MaterialTheme.colorScheme.error
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val textMeasurer = rememberTextMeasurer()

    val animProgress = remember { Animatable(0f) }
    LaunchedEffect(report.granularity, report.totalNetMinor) {
        animProgress.snapTo(0f)
        animProgress.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
    }

    val maxAbs = remember(points) {
        val raw = points.maxOfOrNull { kotlin.math.abs(it.netMinor) } ?: 0L
        niceCeilingMinor(raw)
    }
    val hasNegative = remember(points) { points.any { it.netMinor < 0L } }

    val axisStyle = remember(labelColor) {
        TextStyle(color = labelColor, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(152.dp)
            .semantics {
                contentDescription = "Net cash flow trend for ${report.granularity.windowLabel}: ${MoneyFormatter.format(report.totalNetMinor, currency)}"
            }
            .pointerInput(points.size) {
                if (points.isEmpty()) return@pointerInput
                val leftPad = 52.dp.toPx()
                val rightPad = 12.dp.toPx()
                val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                detectTapGestures { offset ->
                    onSelectIndex(xToBucketIndex(offset.x, leftPad, plotW, points.size))
                }
            }
            .pointerInput(points.size) {
                if (points.isEmpty()) return@pointerInput
                val leftPad = 52.dp.toPx()
                val rightPad = 12.dp.toPx()
                val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onSelectIndex(xToBucketIndex(change.position.x, leftPad, plotW, points.size))
                }
            },
    ) {
        if (points.isEmpty()) return@Canvas
        val leftPad = 52.dp.toPx()
        val rightPad = 12.dp.toPx()
        val topPad = 10.dp.toPx()
        val bottomPad = 22.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
        val zeroY = if (hasNegative) topPad + plotH / 2f else topPad + plotH
        val maxBarH = if (hasNegative) plotH / 2f else plotH
        val progress = animProgress.value

        // Zero baseline
        drawLine(
            color = gridColor,
            start = Offset(leftPad, zeroY),
            end = Offset(size.width - rightPad, zeroY),
            strokeWidth = 1.5.dp.toPx(),
        )
        val topTick = textMeasurer.measure(formatCompactAxisLabel(maxAbs, currency), axisStyle)
        drawText(topTick, topLeft = Offset((leftPad - topTick.size.width - 6.dp.toPx()).coerceAtLeast(0f), topPad - 2.dp.toPx()))
        val zeroTick = textMeasurer.measure("0", axisStyle)
        drawText(zeroTick, topLeft = Offset((leftPad - zeroTick.size.width - 6.dp.toPx()).coerceAtLeast(0f), zeroY - zeroTick.size.height / 2f))
        if (hasNegative) {
            val minTick = textMeasurer.measure("-${formatCompactAxisLabel(maxAbs, currency)}", axisStyle)
            drawText(minTick, topLeft = Offset((leftPad - minTick.size.width - 6.dp.toPx()).coerceAtLeast(0f), topPad + plotH - minTick.size.height + 2.dp.toPx()))
        }

        val slotW = plotW / points.size.toFloat()
        val barW = (slotW * 0.56f).coerceIn(4.dp.toPx(), 20.dp.toPx())
        val corner = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        val safeSelected = selectedIndex?.takeIf { it in points.indices }

        points.forEachIndexed { idx, p ->
            val isSelected = idx == safeSelected
            val dimAlpha = if (safeSelected != null && !isSelected) 0.4f else 1f
            val slotLeft = leftPad + slotW * idx
            if (isSelected) {
                drawRoundRect(
                    color = primaryContainer.copy(alpha = 0.35f),
                    topLeft = Offset(slotLeft + 1.dp.toPx(), topPad),
                    size = Size((slotW - 2.dp.toPx()).coerceAtLeast(1f), plotH),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                )
            }
            if (p.netMinor != 0L) {
                val frac = (kotlin.math.abs(p.netMinor).toFloat() / maxAbs.toFloat()).coerceIn(0f, 1f) * progress
                val h = maxBarH * frac
                val color = (if (p.netMinor >= 0L) successColor else errorColor).copy(alpha = dimAlpha)
                val barLeft = slotLeft + (slotW - barW) / 2f
                val topY = if (p.netMinor >= 0L) zeroY - h else zeroY
                drawRoundRect(
                    color = color,
                    topLeft = Offset(barLeft, topY),
                    size = Size(barW, h),
                    cornerRadius = corner,
                )
            }
        }

        val maxLabels = 4
        val stride = max(1, ((points.size - 1).toFloat() / (maxLabels - 1)).roundToInt())
        points.forEachIndexed { idx, p ->
            if (idx == 0 || idx == points.lastIndex || (idx % stride == 0 && points.lastIndex - idx >= stride / 2 + 1)) {
                val m = textMeasurer.measure(p.label, axisStyle)
                val cx = leftPad + slotW * idx + slotW / 2f
                drawText(m, topLeft = Offset((cx - m.size.width / 2f).coerceIn(leftPad, size.width - m.size.width), topPad + plotH + 4.dp.toPx()))
            }
        }
    }
}

/**
 * Interactive Compose Canvas Donut Chart for payment method share with tappable slices and legend.
 */
@Composable
fun PaymentBreakdownDonutChart(
    slices: List<PaymentShareSlice>,
    currency: String,
    modifier: Modifier = Modifier,
) {
    val ext = VendraThemeExtras.colors
    val palette = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        ext.success,
        ext.warning,
        MaterialTheme.colorScheme.error,
        MaterialTheme.colorScheme.secondary,
    )
    var selectedIdx by remember(slices) { mutableStateOf<Int?>(null) }
    val totalMinor = remember(slices) { slices.sumOf { it.amountMinor } }
    val anim = remember { Animatable(0f) }
    LaunchedEffect(slices) {
        anim.snapTo(0f)
        anim.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
    }

    if (slices.isEmpty() || totalMinor <= 0L) {
        Text(
            text = "No payments recorded in this period.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    val activeSlice = selectedIdx?.takeIf { it in slices.indices }?.let { slices[it] }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .size(164.dp)
                    .pointerInput(slices) {
                        detectTapGestures { offset ->
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val dx = offset.x - cx
                            val dy = offset.y - cy
                            val dist = sqrt(dx * dx + dy * dy)
                            val outerR = size.width / 2f
                            if (dist < outerR * 0.42f || dist > outerR) {
                                selectedIdx = null
                                return@detectTapGestures
                            }
                            var angle = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI + 90.0)
                            if (angle < 0.0) angle += 360.0
                            var cursor = 0.0
                            val hit = slices.indexOfFirst { s ->
                                val sweep = s.fraction * 360.0
                                val match = angle in cursor..(cursor + sweep)
                                cursor += sweep
                                match
                            }
                            selectedIdx = if (hit >= 0 && hit != selectedIdx) hit else null
                        }
                    },
            ) {
                val baseStroke = 24.dp.toPx()
                val activeStroke = 30.dp.toPx()
                val inset = activeStroke / 2f + 2.dp.toPx()
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                val topLeft = Offset(inset, inset)
                var startAngle = -90f
                val gap = if (slices.size > 1) 2.5f else 0f

                slices.forEachIndexed { idx, slice ->
                    val sweepFull = slice.fraction * 360f * anim.value
                    val sweep = (sweepFull - gap).coerceAtLeast(1.5f)
                    val isSelected = idx == selectedIdx
                    val alpha = if (selectedIdx != null && !isSelected) 0.4f else 1f
                    drawArc(
                        color = palette[idx % palette.size].copy(alpha = alpha),
                        startAngle = startAngle + gap / 2f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = if (isSelected) activeStroke else baseStroke, cap = StrokeCap.Butt),
                    )
                    startAngle += sweepFull
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = activeSlice?.label ?: "Total Paid",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = MoneyFormatter.format(activeSlice?.amountMinor ?: totalMinor, currency, compact = true),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (activeSlice != null) {
                    Text(
                        text = "${(activeSlice.fraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold),
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            slices.forEachIndexed { idx, slice ->
                val isSelected = idx == selectedIdx
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { selectedIdx = if (isSelected) null else idx }
                        .heightIn(min = 48.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(palette[idx % palette.size]),
                        )
                        Text(
                            text = slice.label,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${(slice.fraction * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = MoneyFormatter.format(slice.amountMinor, currency),
                            style = TabularAmountStyle,
                        )
                    }
                }
            }
        }
    }
}

private fun buildSmoothPath(coords: List<Offset>): Path {
    val path = Path()
    if (coords.isEmpty()) return path
    path.moveTo(coords.first().x, coords.first().y)
    if (coords.size == 1) return path
    for (i in 0 until coords.size - 1) {
        val p0 = coords[i]
        val p1 = coords[i + 1]
        val midX = (p0.x + p1.x) / 2f
        path.cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
    }
    return path
}

private fun xToBucketIndex(touchX: Float, leftPad: Float, plotWidth: Float, count: Int): Int {
    if (count <= 1) return 0
    val normalized = ((touchX - leftPad) / plotWidth).coerceIn(0f, 1f)
    return (normalized * (count - 1)).roundToInt().coerceIn(0, count - 1)
}

private fun niceCeilingMinor(rawMaxMinor: Long): Long {
    if (rawMaxMinor <= 0L) return 10_000L // $100 clean default baseline
    val major = (rawMaxMinor + 99L) / 100L
    val niceMajor = when {
        major <= 10L -> 10L
        major <= 25L -> 25L
        major <= 50L -> 50L
        major <= 100L -> 100L
        else -> {
            var mag = 10L
            while (major / mag >= 100L) mag *= 10L
            val step = when {
                major <= 20L * mag -> 2L * mag
                major <= 50L * mag -> 5L * mag
                else -> 10L * mag
            }
            ((major + step - 1L) / step) * step
        }
    }
    return niceMajor * 100L
}

private fun formatCompactAxisLabel(minorUnits: Long, currency: String): String {
    if (minorUnits == 0L) return "0"
    val major = minorUnits / 100L
    val prefix = if (currency.equals("USD", ignoreCase = true)) "$" else ""
    return when {
        major >= 1_000_000L -> String.format(java.util.Locale.US, "%s%.1fM", prefix, major / 1_000_000.0)
        major >= 10_000L -> "${prefix}${major / 1000L}k"
        major >= 1_000L -> String.format(java.util.Locale.US, "%s%.1fk", prefix, major / 1000.0)
        else -> "${prefix}$major"
    }
}

private fun Float.roundToLongSafe(): Long = this.toDouble().toLong()
