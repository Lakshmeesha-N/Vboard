package app.vboard.voice

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamMessagesTest {

    @Test
    fun buildStartHasExactBackendFieldNames() {
        val json = JSONObject(StreamMessages.buildStart("dev-1", "Kannada,English", "hello", "com.example"))
        assertEquals("start", json.getString("type"))
        assertEquals("dev-1", json.getString("device_id"))
        assertEquals("Kannada,English", json.getString("languages"))
        assertEquals("hello", json.getString("box_text"))
        assertEquals("com.example", json.getString("app"))
        assertFalse(json.getBoolean("is_password_field"))
    }

    @Test
    fun buildStartPasswordFieldFlag() {
        val json = JSONObject(
            StreamMessages.buildStart("dev-1", "Kannada,English", "hello", "com.example", isPasswordField = true),
        )
        assertTrue(json.getBoolean("is_password_field"))
    }

    @Test
    fun buildStartBlankLanguagesAndAppBecomeNull() {
        val json = JSONObject(StreamMessages.buildStart("d", "", "", ""))
        assertTrue(json.isNull("languages"))
        assertTrue(json.isNull("app"))
        assertEquals("", json.getString("box_text"))
    }

    @Test
    fun buildEndHasExactType() {
        assertEquals("end", JSONObject(StreamMessages.buildEnd()).getString("type"))
    }

    @Test
    fun parsesPartial() {
        assertEquals(
            StreamMessages.ServerMessage.Partial("hel"),
            StreamMessages.parseServer("""{"type":"partial","text":"hel"}"""),
        )
    }

    @Test
    fun parsesFinalWithAction() {
        val msg = StreamMessages.parseServer(
            """{"type":"final","transcript":"hi","action":{"action":"insert","text":"Hi.","find":null,"which":null},"used_fallback":false,"note":null,"cut":false}""",
        )
        val final = msg as StreamMessages.ServerMessage.Final
        assertEquals("hi", final.transcript)
        assertEquals("insert", final.action?.action)
        assertEquals("Hi.", final.action?.text)
        assertFalse(final.usedFallback)
        assertFalse(final.cut)
    }

    @Test
    fun parsesFinalNullActionAndCut() {
        val msg = StreamMessages.parseServer(
            """{"type":"final","transcript":"x","action":null,"used_fallback":true,"note":"asr_only","cut":true}""",
        ) as StreamMessages.ServerMessage.Final
        assertNull(msg.action)
        assertTrue(msg.usedFallback)
        assertEquals("asr_only", msg.note)
        assertTrue(msg.cut)
    }

    @Test
    fun finalUnknownActionKindDegradesToNull() {
        val msg = StreamMessages.parseServer(
            """{"type":"final","transcript":"x","action":{"action":"shout","text":"X!"}}""",
        ) as StreamMessages.ServerMessage.Final
        assertNull(msg.action)
    }

    @Test
    fun parsesError() {
        assertEquals(
            StreamMessages.ServerMessage.Error(4408, "Timed out"),
            StreamMessages.parseServer("""{"type":"error","code":4408,"detail":"Timed out"}"""),
        )
    }

    @Test
    fun unknownTypeAndMalformedAreIgnored() {
        assertEquals(
            StreamMessages.ServerMessage.Ignored,
            StreamMessages.parseServer("""{"type":"nope"}"""),
        )
        assertEquals(StreamMessages.ServerMessage.Ignored, StreamMessages.parseServer("{oops"))
        assertEquals(StreamMessages.ServerMessage.Ignored, StreamMessages.parseServer(""))
    }

    @Test
    fun toWebSocketUrlMapsSchemes() {
        assertEquals(
            "ws://127.0.0.1:8000/v1/stream",
            StreamMessages.toWebSocketUrl("http://127.0.0.1:8000"),
        )
        assertEquals(
            "wss://example.com/v1/stream",
            StreamMessages.toWebSocketUrl("https://example.com/"),
        )
        assertNull(StreamMessages.toWebSocketUrl("not a url"))
        assertNull(StreamMessages.toWebSocketUrl(""))
    }
}
