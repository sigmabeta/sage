package net.sigmabeta.sage.audio.output

/** Whether an output's stream may share its device with other streams. */
enum class AudioSharingMode {
    /** The stream is given the device to itself. */
    Exclusive,

    /** The stream may be mixed with others on the device. */
    Shared,

    /** The implementation does not say. */
    Unspecified,
}
