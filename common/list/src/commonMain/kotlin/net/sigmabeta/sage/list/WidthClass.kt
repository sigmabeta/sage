package net.sigmabeta.sage.list

@Suppress("MagicNumber")
enum class WidthClass(val averageWidthInDp: Int) {
    COMPACT(320),
    MEDIUM(720),
    EXPANDED(920);

    companion object {
        /** Widths below this are [COMPACT]. */
        const val MEDIUM_MIN_DP = 600

        /** Widths below this and at or above [MEDIUM_MIN_DP] are [MEDIUM]; this and wider are [EXPANDED]. */
        const val EXPANDED_MIN_DP = 840

        /**
         * The class for a width in dp: below 600 is [COMPACT], below 840 is [MEDIUM], else [EXPANDED].
         * Zero and negative widths are [COMPACT].
         */
        fun fromDp(widthDp: Int): WidthClass = when {
            widthDp < MEDIUM_MIN_DP -> COMPACT
            widthDp < EXPANDED_MIN_DP -> MEDIUM
            else -> EXPANDED
        }

        /**
         * As [fromDp] for an `Int`, but compares the fractional width as it is: 599.9 is [COMPACT].
         * Zero, negative and `NaN` widths are [COMPACT].
         */
        fun fromDp(widthDp: Float): WidthClass = when {
            widthDp >= EXPANDED_MIN_DP -> EXPANDED
            widthDp >= MEDIUM_MIN_DP -> MEDIUM
            else -> COMPACT
        }
    }
}
