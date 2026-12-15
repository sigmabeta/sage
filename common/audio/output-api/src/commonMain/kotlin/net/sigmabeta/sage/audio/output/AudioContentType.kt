package net.sigmabeta.sage.audio.output

/** What kind of audio an output plays; the platform may tune its processing by it. */
enum class AudioContentType {
    Music,
    Speech,
    Movie,
    Sonification,
}
