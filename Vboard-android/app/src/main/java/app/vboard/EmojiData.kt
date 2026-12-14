package app.vboard

/**
 * Bundled emoji data; pure Kotlin so JVM tests cover it.
 *
 * There is no offline system API that lists emoji, so the set is curated
 * here. Entries stay within widely-supported glyphs (roughly Unicode 13 and
 * older) so they render back to [minSdk 24] without a bundled emoji font or
 * network fetch. Newer glyphs would show as tofu on old phones, so they are
 * deliberately excluded until EmojiCompat is ever adopted.
 *
 * "Recent" is dynamic (see [EmojiRecents]) and intentionally absent here.
 * Each entry is one complete grapheme: commit it atomically, never split it.
 */
object EmojiData {

    const val CATEGORY_SMILEYS = "Smileys"
    const val CATEGORY_PEOPLE = "People"
    const val CATEGORY_ANIMALS = "Animals"
    const val CATEGORY_FOOD = "Food"
    const val CATEGORY_TRAVEL = "Travel"
    const val CATEGORY_ACTIVITIES = "Activities"
    const val CATEGORY_OBJECTS = "Objects"
    const val CATEGORY_SYMBOLS = "Symbols"
    const val CATEGORY_FLAGS = "Flags"

    /** Fixed tab order for the panel; Recent is prepended by the UI layer. */
    val categories: List<String> = listOf(
        CATEGORY_SMILEYS,
        CATEGORY_PEOPLE,
        CATEGORY_ANIMALS,
        CATEGORY_FOOD,
        CATEGORY_TRAVEL,
        CATEGORY_ACTIVITIES,
        CATEGORY_OBJECTS,
        CATEGORY_SYMBOLS,
        CATEGORY_FLAGS,
    )

    private val smileys: List<String> = listOf(
        "😀", "😁", "😂", "🤣", "😃", "😄", "😅", "😆",
        "😉", "😊", "😋", "😎", "😍", "😘", "🥰", "😗",
        "🙂", "🤗", "🤔", "😐", "😑", "🙄", "😏", "😴",
        "🤒", "😷", "🥳", "😇",
    )

    private val people: List<String> = listOf(
        "👋", "🤚", "✋", "👌", "✌️", "🤞", "🤝", "👍",
        "👎", "👏", "🙌", "👐", "🙏", "💪", "👶", "👦",
        "👧", "👨", "👩", "👴", "👵", "👮", "💂", "🕵️",
        "👷", "💃", "🕺", "👯",
    )

    private val animals: List<String> = listOf(
        "🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼",
        "🐨", "🐯", "🦁", "🐮", "🐷", "🐸", "🐵", "🙈",
        "🐔", "🐧", "🐦", "🦆", "🦅", "🦉", "🐺", "🐴",
        "🦄", "🐝", "🦋", "🐌", "🐞", "🐢", "🐍", "🐙",
        "🦀", "🐬", "🐳", "🐟",
    )

    private val food: List<String> = listOf(
        "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇", "🍓",
        "🍒", "🍑", "🍍", "🥭", "🥝", "🍅", "🥑", "🥕",
        "🌽", "🌶️", "🍕", "🍔", "🍟", "🌭", "🍿", "🍩",
        "🍪", "🎂", "🍰", "🍫", "🍬", "🍭", "🍯", "☕",
        "🍵", "🥛", "🍺", "🍷",
    )

    private val travel: List<String> = listOf(
        "🚗", "🚕", "🚙", "🚌", "🏎️", "🚓", "🚑", "🚒",
        "🚚", "🚜", "🏍️", "🚲", "🚂", "✈️", "🚀", "🚁",
        "⛵", "🚤", "🗺️", "⛺", "🏠", "🏥", "🏫", "🗽",
    )

    private val activities: List<String> = listOf(
        "⚽", "🏀", "🏈", "⚾", "🎾", "🏐", "🎱", "🏓",
        "🏸", "🎯", "🎪", "🎨", "🎭", "🎬", "🎤", "🎧",
        "🎮", "🕹️", "🎲", "🧩", "♟️", "🎰", "🏒", "🥊",
    )

    private val objects: List<String> = listOf(
        "⌚", "📱", "💻", "⌨️", "💡", "🔦", "🕯️", "💰",
        "💎", "🔧", "🔨", "⚙️", "🧲", "🎁", "🎀", "🎈",
        "🎉", "✨", "💈", "🧹", "🔑", "🔒", "✉️", "📦",
    )

    private val symbols: List<String> = listOf(
        "❤️", "💔", "💕", "💖", "✅", "❌", "➕", "➖",
        "✖️", "‼️", "⁉️", "❓", "❔", "❗", "💯", "🔴",
        "🟠", "🟡", "🟢", "🔵", "🟣", "⚫", "⚪", "⭐",
        "🌟", "⚡", "🔥", "☀️", "🌙", "☁️", "❄️", "💥",
    )

    private val flags: List<String> = listOf(
        "🏳️", "🏴", "🏁", "🚩", "🇮🇳", "🇺🇸", "🇬🇧", "🇨🇦",
        "🇦🇺", "🇩🇪", "🇫🇷", "🇮🇹", "🇪🇸", "🇯🇵", "🇰🇷", "🇧🇷",
    )

    /**
     * Emoji for [category], or empty when the name is unknown. The returned
     * list is the canonical backing list; callers must not mutate it.
     */
    fun emojisFor(category: String): List<String> = when (category) {
        CATEGORY_SMILEYS -> smileys
        CATEGORY_PEOPLE -> people
        CATEGORY_ANIMALS -> animals
        CATEGORY_FOOD -> food
        CATEGORY_TRAVEL -> travel
        CATEGORY_ACTIVITIES -> activities
        CATEGORY_OBJECTS -> objects
        CATEGORY_SYMBOLS -> symbols
        CATEGORY_FLAGS -> flags
        else -> emptyList()
    }
}
