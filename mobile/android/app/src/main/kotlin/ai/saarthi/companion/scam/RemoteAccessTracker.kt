package ai.saarthi.companion.scam

/**
 * Remembers when a remote-access app (AnyDesk, QuickSupport, RustDesk, AirDroid…) was last in
 * the foreground, from accessibility window events. Package names only; nothing on screen.
 * In memory only.
 */
class RemoteAccessTracker(
    private val packages: () -> Set<String>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Volatile private var foregroundRemote: String? = null
    @Volatile private var lastSeenMs: Long? = null
    @Volatile private var lastPackage: String? = null

    fun onForegroundPackage(packageName: String) {
        if (packageName.isBlank()) return
        if (packageName in packages()) {
            foregroundRemote = packageName
            lastPackage = packageName
            lastSeenMs = clock()
        } else {
            foregroundRemote?.let { lastSeenMs = clock() }
            foregroundRemote = null
        }
    }

    fun isForeground(): Boolean = foregroundRemote != null

    fun seenWithin(windowMs: Long): Boolean {
        if (isForeground()) return true
        val seen = lastSeenMs ?: return false
        return clock() - seen <= windowMs
    }

    fun lastRemotePackage(): String? = lastPackage

    fun clear() {
        foregroundRemote = null
        lastSeenMs = null
        lastPackage = null
    }

    companion object {
        /** SCAM_HIGH window: scam text and call / remote access within 10 minutes. */
        const val HIGH_WINDOW_MS = 10 * 60 * 1000L
    }
}
