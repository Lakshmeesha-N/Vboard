package app.vboard.settings

import org.json.JSONObject

/**
 * Pure DELETE /v1/me/data result handling (no Android imports, JVM-tested).
 * The endpoint only marks the account: `training_consent` is set false and
 * `data_delete_requested_at` stamped server-side; files/rows are deleted
 * later by the backend team. Success means that marking was accepted —
 * nothing claims the data is already gone. Only counts/flags are read.
 */
object DataDeletion {

    const val MSG_REQUESTED =
        "Request received. Your data will be deleted within 14 days. Consent is OFF."
    const val MSG_ERROR = "Couldn't send your delete request. Try again."

    /** True only when the reply confirms `deletion_requested: true`. */
    fun isDeletionRequested(body: String): Boolean {
        val root = try {
            JSONObject(body)
        } catch (_: Exception) {
            return false
        }
        return root.optBoolean("deletion_requested", false)
    }
}
