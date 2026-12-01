package net.sigmabeta.sage.ui

/** Default English text for the [SageComponentStringId]s the shared renderers emit. */
object SageComponentStrings {
    /** Every [SageComponentStringId] mapped to its English template; the `when` keeps it exhaustive. */
    val english: Map<SageStringId, String> = 
        SageComponentStringId.entries.associate<SageComponentStringId, SageStringId, String> { it to englishFor(it) }

    private fun englishFor(id: SageComponentStringId): String = when (id) {
        SageComponentStringId.ACCY_OCL_CHECKBOX -> "Toggle checkbox"
        SageComponentStringId.ACCY_OCL_DROPDOWN -> "Expand dropdown"
        SageComponentStringId.ACCY_OCL_RATING -> "Rate"
        SageComponentStringId.ACCY_OCL_SINGLE_LINE -> "Open %1\$s"
        SageComponentStringId.ACCY_OCL_VALUE -> "Open"
        SageComponentStringId.ACCY_ST_DESC_CHECKED -> "Checked"
        SageComponentStringId.ACCY_ST_DESC_LOADING -> "Loading"
        SageComponentStringId.ACCY_ST_DESC_UNCHECKED -> "Unchecked"
    }
}
