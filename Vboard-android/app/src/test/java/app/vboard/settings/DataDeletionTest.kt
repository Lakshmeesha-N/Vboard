package app.vboard.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataDeletionTest {

    @Test
    fun confirmedMarkingIsSuccess() {
        assertTrue(
            DataDeletion.isDeletionRequested(
                """{"deletion_requested": true, "data_delete_requested_at": "2026-12-17T10:00:00Z"}""",
            ),
        )
    }

    @Test
    fun anythingElseIsNotSuccess() {
        assertFalse(DataDeletion.isDeletionRequested("""{"deletion_requested": false}"""))
        assertFalse(DataDeletion.isDeletionRequested("""{"deleted_files": 3, "failed": 0}"""))
        assertFalse(DataDeletion.isDeletionRequested(""))
        assertFalse(DataDeletion.isDeletionRequested("not json"))
    }

    @Test
    fun messagesSayRequestedNotAlreadyDeleted() {
        assertEquals(
            "Request received. Your data will be deleted within 14 days. Consent is OFF.",
            DataDeletion.MSG_REQUESTED,
        )
    }
}
