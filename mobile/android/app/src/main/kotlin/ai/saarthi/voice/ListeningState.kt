package ai.saarthi.voice

/**
 * True while the microphone is recording the user (set by [VoiceClipRecorder]), so guidance
 * speech never talks over them. Shared by the accessibility service, the overlay and the app.
 */
object ListeningState {
    @Volatile
    var active: Boolean = false
        internal set
}
