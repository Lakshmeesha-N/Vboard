package app.vboard.settings

object LanguageList {
    const val MIN_SELECTION = 1
    const val MAX_SELECTION = 5

    val PINNED = listOf("Kannada", "Hindi", "English")

    val ALL = listOf(
        "Assamese", "Bengali", "Bodo", "Dogri", "English",
        "Gujarati", "Hindi", "Kannada", "Kashmiri", "Konkani",
        "Maithili", "Malayalam", "Manipuri", "Marathi", "Nepali",
        "Odia", "Punjabi", "Sanskrit", "Santali", "Sindhi",
        "Tamil", "Telugu", "Urdu"
    )

    fun pickerOrder(): List<String> =
        PINNED + ALL.filter { it !in PINNED }.sorted()

    fun toggle(current: List<String>, name: String): List<String> {
        if (name !in ALL) return current
        if (name in current) return current - name
        if (current.size >= MAX_SELECTION) return current
        return current + name
    }

    fun isValid(selection: List<String>): Boolean =
        selection.size in MIN_SELECTION..MAX_SELECTION && selection.all { it in ALL }

    fun isAtMax(selection: List<String>): Boolean = selection.size >= MAX_SELECTION

    fun format(selection: List<String>): String = selection.joinToString(",")

    fun parse(csv: String?): List<String> {
        if (csv.isNullOrBlank()) return emptyList()
        return csv.split(",").map { it.trim() }.filter { it in ALL }.distinct()
    }

    fun hasLanguages(csv: String?): Boolean {
        if (csv.isNullOrBlank()) return false
        val tokens = csv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        if (tokens.any { it !in ALL }) return false
        return isValid(tokens.distinct())
    }

    /** Add-sheet priority: these first (if unchosen), then the rest in picker order. */
    val ADD_PRIORITY = listOf("Kannada", "Hindi", "Tamil", "Telugu", "English")

    /** Native-script second line; null for Latin-script languages (no second line). */
    val NATIVE_SCRIPT = mapOf(
        "Assamese" to "অসমীয়া",
        "Bengali" to "বাংলা",
        "Bodo" to "बड़ो",
        "Dogri" to "डोगरी",
        "Gujarati" to "ગુજરાતી",
        "Hindi" to "हिन्दी",
        "Kannada" to "ಕನ್ನಡ",
        "Kashmiri" to "कॉशुर",
        "Konkani" to "कोंकणी",
        "Maithili" to "मैथिली",
        "Malayalam" to "മലയാളം",
        "Manipuri" to "মণিপুরী",
        "Marathi" to "मराठी",
        "Nepali" to "नेपाली",
        "Odia" to "ଓଡ଼ିଆ",
        "Punjabi" to "ਪੰਜਾਬੀ",
        "Sanskrit" to "संस्कृतम्",
        "Santali" to "संताली",
        "Sindhi" to "सिन्धी",
        "Tamil" to "தமிழ்",
        "Telugu" to "తెలుగు",
        "Urdu" to "اردو",
    )

    fun nativeScript(name: String): String? = NATIVE_SCRIPT[name]

    /** Add-sheet order: priority languages first (if unchosen), then the rest. */
    fun addSheetOrder(chosen: List<String>): List<String> {
        val rest = pickerOrder().filter { it !in chosen && it !in ADD_PRIORITY }
        return ADD_PRIORITY.filter { it !in chosen } + rest
    }

    /** Move element from `from` to `to`; bad indices return the list unchanged. */
    fun move(list: List<String>, from: Int, to: Int): List<String> {
        if (from !in list.indices || to !in list.indices || from == to) return list
        val mutable = list.toMutableList()
        val item = mutable.removeAt(from)
        mutable.add(to, item)
        return mutable
    }

    /** Append at the end; no-op when full (5), duplicate, or unknown. */
    fun addEnd(list: List<String>, name: String): List<String> {
        if (name !in ALL || name in list || list.size >= MAX_SELECTION) return list
        return list + name
    }

    /** Remove at index; no-op when it would drop below 1 or the index is bad. */
    fun removeAt(list: List<String>, index: Int): List<String> {
        if (index !in list.indices || list.size <= MIN_SELECTION) return list
        return list.filterIndexed { i, _ -> i != index }
    }
}
