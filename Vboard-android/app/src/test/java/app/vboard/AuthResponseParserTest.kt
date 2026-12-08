package app.vboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AuthResponseParserTest {

    private val ok = """
        {"access_token":"a1","refresh_token":"r1","expires_in":900,
         "user":{"id":"usr_1","email":"a@b.c","name":"Anil"}}
    """.trimIndent()

    @Test
    fun parses200Body() {
        val tokens = AuthResponseParser.parse(ok)
        assertNotNull(tokens)
        assertEquals("a1", tokens!!.accessToken)
        assertEquals("r1", tokens.refreshToken)
        assertEquals(900, tokens.expiresInSec)
        assertEquals("usr_1", tokens.userId)
        assertEquals("a@b.c", tokens.email)
        assertEquals("Anil", tokens.name)
    }

    @Test
    fun rejectsMissingUser() {
        assertNull(
            AuthResponseParser.parse(
                """{"access_token":"a","refresh_token":"r","expires_in":900}""",
            ),
        )
    }

    @Test
    fun rejectsBadExpiresIn() {
        assertNull(
            AuthResponseParser.parse(
                """{"access_token":"a","refresh_token":"r","expires_in":0,
                    "user":{"id":"usr_1","email":"a@b.c","name":"Anil"}}""",
            ),
        )
    }

    @Test
    fun rejectsEmptyTokens() {
        assertNull(
            AuthResponseParser.parse(
                """{"access_token":"","refresh_token":"r","expires_in":900,
                    "user":{"id":"usr_1","email":"a@b.c","name":"Anil"}}""",
            ),
        )
    }

    @Test
    fun rejectsGarbage() {
        assertNull(AuthResponseParser.parse("not json"))
        assertNull(AuthResponseParser.parse("{}"))
    }

    @Test
    fun parses401StringDetail() {
        assertEquals(
            "Invalid Google token",
            AuthResponseParser.parseErrorDetail("""{"detail":"Invalid Google token"}"""),
        )
        assertEquals(
            "Google email is not verified",
            AuthResponseParser.parseErrorDetail(
                """{"detail":"Google email is not verified"}""",
            ),
        )
    }

    @Test
    fun parsesArrayDetail() {
        assertEquals(
            "m",
            AuthResponseParser.parseErrorDetail("""{"detail":[{"msg":"m"}]}"""),
        )
    }

    @Test
    fun nullDetailWhenMissingOrEmpty() {
        assertNull(AuthResponseParser.parseErrorDetail("{}"))
        assertNull(AuthResponseParser.parseErrorDetail("""{"detail":[]}"""))
        assertNull(AuthResponseParser.parseErrorDetail("not json"))
    }
}
