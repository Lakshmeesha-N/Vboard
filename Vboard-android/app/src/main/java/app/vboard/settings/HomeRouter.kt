package app.vboard.settings

/**
 * Pure Home routing (no Android imports, JVM-tested). The network is never
 * consulted: cached login state + locally derived setup completeness decide.
 */
object HomeRouter {

    enum class Route { WELCOME, SETUP, HOME }

    fun decide(loggedIn: Boolean, setupComplete: Boolean): Route = when {
        !loggedIn -> Route.WELCOME
        !setupComplete -> Route.SETUP
        else -> Route.HOME
    }
}
