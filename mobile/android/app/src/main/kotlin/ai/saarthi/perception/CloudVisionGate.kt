package ai.saarthi.perception

/**
 * Visual intelligence Phase 3 — phone-side decision to send (or not send) a redacted crop.
 *
 * Fails closed. The server repeats the consent, master-switch and redaction checks; this gate exists so
 * that nothing leaves the phone unless every local condition holds. Consent is re-read immediately
 * before transmission ([finalCheck]) so a just-revoked consent stops the upload.
 */
object CloudVisionGate {

    data class Inputs(
        /** Cloud Vision consent (separate from Smart sight). */
        val consentGranted: Boolean,
        val consentDisclosureVersion: String?,
        /** Server master switch as last reported by GET /v1/vision/consent. */
        val serverCloudEnabled: Boolean,
        val sdkInt: Int,
        val sensitiveScreen: Boolean,
        val secureWindow: Boolean,
        val networkAvailable: Boolean,
        val taskEscalations: Int,
        val perTaskCap: Int = 3,
    )

    enum class DenyReason {
        CONSENT_OFF, CLOUD_DISABLED, API_TOO_OLD, SENSITIVE_SCREEN, SECURE_WINDOW, OFFLINE, TASK_BUDGET,
        REDACTION_BLOCKED, CONSENT_REVOKED,
    }

    sealed interface Decision {
        object Allowed : Decision
        data class Denied(val reason: DenyReason) : Decision
    }

    /** Before capturing / redacting anything. */
    fun preCheck(i: Inputs): Decision = when {
        !i.consentGranted || i.consentDisclosureVersion.isNullOrBlank() -> Decision.Denied(DenyReason.CONSENT_OFF)
        !i.serverCloudEnabled -> Decision.Denied(DenyReason.CLOUD_DISABLED)
        !PixelFrame.screenshotsSupported(i.sdkInt) -> Decision.Denied(DenyReason.API_TOO_OLD)
        i.secureWindow -> Decision.Denied(DenyReason.SECURE_WINDOW)
        i.sensitiveScreen -> Decision.Denied(DenyReason.SENSITIVE_SCREEN)
        !i.networkAvailable -> Decision.Denied(DenyReason.OFFLINE)
        i.taskEscalations >= i.perTaskCap -> Decision.Denied(DenyReason.TASK_BUDGET)
        else -> Decision.Allowed
    }

    /** Immediately before transmission: redaction must have succeeded and consent must still be on. */
    fun finalCheck(i: Inputs, redaction: ScreenshotRedactor.Result, consentStillGranted: () -> Boolean): Decision {
        val pre = preCheck(i)
        if (pre is Decision.Denied) return pre
        if (redaction !is ScreenshotRedactor.Result.Redacted) return Decision.Denied(DenyReason.REDACTION_BLOCKED)
        if (!consentStillGranted()) return Decision.Denied(DenyReason.CONSENT_REVOKED)
        return Decision.Allowed
    }

    /**
     * Circle-to-Ask image upload: allowed only through the same fail-closed path. The Circle flow does not
     * yet produce a [ScreenshotRedactor.Result.Redacted] (no verified OCR engine), so it sends no image.
     */
    fun circleImageAllowed(i: Inputs, redaction: ScreenshotRedactor.Result?): Boolean =
        redaction != null && finalCheck(i, redaction) { i.consentGranted } is Decision.Allowed
}
