package app.notes.secret.cwp.drive

/** All Drive failures surface as one of these so the UI can show an actionable message. */
sealed class DriveException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** No Google authorization yet, or the user cancelled the consent screen. */
    class NotAuthorized(message: String = "Google Drive is not connected.") : DriveException(message)
    /** Token rejected (401) or access revoked. User must reconnect. */
    class AuthExpired(message: String = "Google Drive access expired. Please reconnect.") : DriveException(message)
    class Network(cause: Throwable) : DriveException("Network problem. Check your connection and try again.", cause)
    class RateLimited(val retryAfterMs: Long? = null) : DriveException("Google Drive is busy. Retrying shortly.")
    class QuotaExceeded : DriveException("Your Google Drive storage is full.")
    class ApiDisabled : DriveException("The Google Drive API is not enabled for this app's Cloud project.")
    class NotFound(message: String = "File not found in Google Drive.") : DriveException(message)
    class Api(val code: Int, message: String) : DriveException("Google Drive error $code: $message")
    class Cancelled : DriveException("Cancelled.")

    /** Safe to retry automatically with backoff. */
    val isRecoverable: Boolean
        get() = this is Network || this is RateLimited || (this is Api && code in 500..599)
}
