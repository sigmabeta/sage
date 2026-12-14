package net.sigmabeta.sage.audio.output

/** Whether the platform tunes an output's stream for latency. */
enum class AudioPerformanceMode {
    /** The platform may use a smaller buffer so playback starts sooner. */
    LowLatency,

    /** No latency tuning; the platform's default buffering applies. */
    None,
}
