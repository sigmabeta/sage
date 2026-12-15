package net.sigmabeta.sage.audio.output

/** What an output's audio is for; the platform routes, ducks and sets its volume by it. */
enum class AudioUsage {
    Media,
    Game,
    VoiceCommunication,
    Alarm,
    Notification,
    AssistanceSonification,
    AssistanceNavigationGuidance,
    Assistant,
}
