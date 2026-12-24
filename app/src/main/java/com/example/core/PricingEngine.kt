package com.example.core

import java.math.BigInteger

/**
 * Decimal-safe monetary calculations using integer minor units and basis points
 * (1% = 100 bps, 15% = 1500 bps, 100% = 10000 bps). Never uses floating-point math for totals.
 */
object PricingEngine {
    const val MAX_PERCENT_BPS = 10_000

    /**
     * Parses a user-entered percentage like "15", "12.5", or "7.25%" into exact basis points.
     * Returns null for invalid text, or 0 for empty input. Clamps negative values to 0 and >100% to 100%.
     */
    fun parsePercentToBps(input: String): Int {
        val cleaned = input.trim().removeSuffix("%").replace(",", ".").replace(" ", "")
        if (cleaned.isEmpty()) return 0
        val parts = cleaned.split(".")
        if (parts.size > 2) return 0
        val wholeStr = parts[0].ifEmpty { "0" }
        val fracRaw = if (parts.size == 2) parts[1] else ""
        if (!wholeStr.all { it.isDigit() } || !fracRaw.all { it.isDigit() }) return 0
        val whole = wholeStr.toLongOrNull() ?: return 0
        val fracPadded = fracRaw.take(2).padEnd(2, '0')
        val frac = fracPadded.toLongOrNull() ?: return 0
        val total = whole * 100L + frac
        return total.coerceIn(0L, MAX_PERCENT_BPS.toLong()).toInt()
    }

    /** Computes `amountMinor * percentBps / 10_000` with half-up rounding using BigInteger. */
    fun applyPercentBps(amountMinor: Long, percentBps: Int): Long {
        if (amountMinor <= 0L || percentBps <= 0) return 0L
        val safeBps = percentBps.coerceIn(0, MAX_PERCENT_BPS)
        val num = amountMinor.toBigInteger() * safeBps.toBigInteger() + BigInteger.valueOf(5_000L)
        return (num / BigInteger.valueOf(10_000L)).toLong()
    }

    data class LinePricing(
        val grossMinor: Long,
        val discountMinor: Long,
        val netMinor: Long,
        val discountPercentBps: Int,
    )

    data class CartPricing(
        val grossSubtotalMinor: Long,
        val itemDiscountTotalMinor: Long,
        val subtotalAfterItemDiscountsMinor: Long,
        val orderDiscountPercentBps: Int,
        val orderDiscountMinor: Long,
        val totalDiscountMinor: Long,
        val taxableMinor: Long,
        val taxMinor: Long,
        val totalMinor: Long,
    )

    fun computeLine(unitPriceMinor: Long, quantity: Int, discountPercentBps: Int): LinePricing {
        val gross = unitPriceMinor.coerceAtLeast(0L) * quantity.coerceAtLeast(0).toLong()
        val disc = applyPercentBps(gross, discountPercentBps).coerceIn(0L, gross)
        return LinePricing(
            grossMinor = gross,
            discountMinor = disc,
            netMinor = gross - disc,
            discountPercentBps = discountPercentBps.coerceIn(0, MAX_PERCENT_BPS),
        )
    }

    fun computeCart(
        lines: List<Triple<Long, Int, Int>>, // (unitPriceMinor, quantity, itemDiscountBps)
        orderDiscountPercentBps: Int,
        taxEnabled: Boolean,
        taxRateBasisPoints: Int,
    ): CartPricing {
        var grossSub = 0L
        var itemDiscSum = 0L
        for ((price, qty, itemBps) in lines) {
            val lp = computeLine(price, qty, itemBps)
            grossSub += lp.grossMinor
            itemDiscSum += lp.discountMinor
        }
        val afterItems = (grossSub - itemDiscSum).coerceAtLeast(0L)
        val safeOrderBps = orderDiscountPercentBps.coerceIn(0, MAX_PERCENT_BPS)
        val orderDisc = applyPercentBps(afterItems, safeOrderBps).coerceIn(0L, afterItems)
        val totalDisc = (itemDiscSum + orderDisc).coerceIn(0L, grossSub)
        val taxable = (grossSub - totalDisc).coerceAtLeast(0L)
        val tax = if (taxEnabled && taxRateBasisPoints > 0) {
            applyPercentBps(taxable, taxRateBasisPoints)
        } else 0L
        return CartPricing(
            grossSubtotalMinor = grossSub,
            itemDiscountTotalMinor = itemDiscSum,
            subtotalAfterItemDiscountsMinor = afterItems,
            orderDiscountPercentBps = safeOrderBps,
            orderDiscountMinor = orderDisc,
            totalDiscountMinor = totalDisc,
            taxableMinor = taxable,
            taxMinor = tax,
            totalMinor = taxable + tax,
        )
    }
}
