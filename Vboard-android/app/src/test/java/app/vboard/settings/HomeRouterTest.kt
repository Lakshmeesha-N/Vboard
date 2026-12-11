package app.vboard.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeRouterTest {

    @Test
    fun loggedOutAlwaysWelcome() {
        assertEquals(HomeRouter.Route.WELCOME, HomeRouter.decide(false, false))
        assertEquals(HomeRouter.Route.WELCOME, HomeRouter.decide(false, true))
    }

    @Test
    fun loggedInWithoutSetupGoesToSetup() {
        assertEquals(HomeRouter.Route.SETUP, HomeRouter.decide(true, false))
    }

    @Test
    fun loggedInWithSetupGoesHome() {
        assertEquals(HomeRouter.Route.HOME, HomeRouter.decide(true, true))
    }
}
