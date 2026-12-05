package app.notes.secret.cwp.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) { System("System default"), Light("Light Mode"), Dark("Dark Mode") }
enum class FontSize(val label: String, val scale: Float) { Small("Small", 0.9f), Medium("Medium", 1.0f), Large("Large", 1.15f) }

/** Small app preferences. None of this is a credential; it is display/profile data stored on the device only. */
class AppSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(readEnum("theme", ThemeMode.System))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _fontSize = MutableStateFlow(readEnum("font", FontSize.Medium))
    val fontSize: StateFlow<FontSize> = _fontSize.asStateFlow()

    private val _userName = MutableStateFlow(prefs.getString("name", "User") ?: "User")
    val userName: StateFlow<String> = _userName.asStateFlow()

    private val _userEmail = MutableStateFlow(prefs.getString("email", "") ?: "")
    val userEmail: StateFlow<String> = _userEmail.asStateFlow()

    private val _customFolders = MutableStateFlow(prefs.getStringSet("folders", emptySet())?.toList()?.sorted() ?: emptyList())
    val customFolders: StateFlow<List<String>> = _customFolders.asStateFlow()

    fun setThemeMode(mode: ThemeMode) { _themeMode.value = mode; prefs.edit().putString("theme", mode.name).apply() }
    fun setFontSize(size: FontSize) { _fontSize.value = size; prefs.edit().putString("font", size.name).apply() }

    fun setProfile(name: String, email: String) {
        val n = name.trim().ifEmpty { "User" }
        _userName.value = n
        _userEmail.value = email.trim()
        prefs.edit().putString("name", n).putString("email", email.trim()).apply()
    }

    fun addFolder(name: String) {
        val n = name.trim()
        if (n.isEmpty() || _customFolders.value.any { it.equals(n, ignoreCase = true) }) return
        val next = (_customFolders.value + n).sorted()
        _customFolders.value = next
        prefs.edit().putStringSet("folders", next.toSet()).apply()
    }

    private inline fun <reified E : Enum<E>> readEnum(key: String, default: E): E =
        runCatching { enumValueOf<E>(prefs.getString(key, default.name) ?: default.name) }.getOrDefault(default)
}
