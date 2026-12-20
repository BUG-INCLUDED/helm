package org.helm

import android.content.SharedPreferences
import androidx.core.content.edit
import java.math.BigDecimal
import java.util.Currency
import java.util.Locale

internal const val DEFAULT_CURRENCY = "MAD"
internal const val FINANCE_CURRENCY = "finance.currency"

// Resolve a region locally, independently of meal prices, time zone and location permissions.
internal fun currencyForRegion(region: String): String? = runCatching {
    if (region.length != 2) return null
    val locale = Locale.Builder().setRegion(region.uppercase(Locale.ROOT)).build()
    Currency.getInstance(locale)?.takeIf { it.defaultFractionDigits in 0..3 }?.currencyCode
}.getOrNull()

internal fun validCurrency(code: String) = code.length == 3 && runCatching {
    Currency.getInstance(code).defaultFractionDigits in 0..3
}.getOrDefault(false)

internal fun SharedPreferences.financeCurrency() =
    getString(FINANCE_CURRENCY, null)?.takeIf(::validCurrency) ?: DEFAULT_CURRENCY

internal fun SharedPreferences.initializeCurrency(tasks: List<Routine>, region: String) {
    if (contains(FINANCE_CURRENCY)) return
    val hasPlan = listOf("income", "expenses", "savings").any { !getString(it, null).isNullOrBlank() }
    val existing = tasks.firstOrNull { it.financial } ?: setupBills().firstOrNull()
    val code = if (hasPlan) DEFAULT_CURRENCY else existing?.currency ?: currencyForRegion(region) ?: DEFAULT_CURRENCY
    edit { putString(FINANCE_CURRENCY, code) }
}

// Keep the original preference names for existing MAD plans.
internal fun planKey(field: String, code: String) = if (code == DEFAULT_CURRENCY) field else "$field.$code"

private val amountPattern = Regex("""-?[0-9]{1,12}(\.[0-9]{1,3})?""")

internal fun money(text: String, negative: Boolean = false, code: String = DEFAULT_CURRENCY): Long? {
    val normalized = buildString {
        for (c in text.trim()) append(when (c) {
            ',', '٫' -> '.'
            '−' -> '-'
            else -> c.digitToIntOrNull()?.digitToChar() ?: c
        })
    }
    if (!amountPattern.matches(normalized)) return null
    val scale = Currency.getInstance(code).defaultFractionDigits
    val amount = normalized.toBigDecimal()
    if (amount.scale() > scale || !negative && amount.signum() < 0) return null
    return amount.movePointRight(scale).longValueExact().takeIf { it in -999999999999L..999999999999L }
}

internal fun paidMinorUnits(text: String, code: String = DEFAULT_CURRENCY) =
    money(text, code = code)?.takeIf { it > 0 }

internal fun Long.asInput(code: String): String =
    BigDecimal.valueOf(this, Currency.getInstance(code).defaultFractionDigits).stripTrailingZeros().toPlainString()

internal fun Long.asAmount(code: String): String {
    val number = asInput(code)
    if (code != "USD") return "$number $code"
    val usd = java.text.NumberFormat.getCurrencyInstance(Locale.US).apply {
        minimumFractionDigits = if (this@asAmount % 100L == 0L) 0 else 2
    }
    return usd.format(BigDecimal.valueOf(this, 2))
}

internal fun precisionHint(code: String) = when (val digits = Currency.getInstance(code).defaultFractionDigits) {
    0 -> "Use whole amounts in $code."
    else -> "Use up to $digits decimal places for $code."
}
