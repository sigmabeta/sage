package net.sigmabeta.sage.components

/** The tone of a [FormMessageListModel]. */
enum class FormMessageTone {
    /** Supporting text, such as a hint or a count. */
    INFO,

    /** A heading over the rows that follow. */
    HEADING,

    /** A failure the user should act on, drawn in the theme's error colour. */
    ERROR,
}
