package chat.estuary.platform

import java.util.Locale

/** [value] with [fractionDigits] decimals, as the user's locale writes it ("2.4", "2,4"). */
fun localDecimalText(value: Double, fractionDigits: Int): String =
    String.format(Locale.getDefault(), "%.${fractionDigits}f", value)
