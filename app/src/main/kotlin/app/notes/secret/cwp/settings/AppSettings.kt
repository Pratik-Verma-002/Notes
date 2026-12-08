package app.notes.secret.cwp.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) { Light("Light Mode"), Dark("Dark Mode") }
enum class BackupFrequency(val label: String) { Daily("Daily"), Weekly("Weekly"), Monthly("Monthly") }
enum class FontSize(val label: String, val scale: Float) { Small("Small", 0.9f), Medium("Medium", 1.0f), Large("Large", 1.15f) }

/** Everything shown on the profile screen. Stored on this device only. */
data class UserProfile(
    val name: String = "User",
    val title: String = "",
    val company: String = "",
    val email: String = "",
    val phone: String = "",
    val location: String = "",
    val bio: String = "",
    /** File name inside `files/profile/`, or null when no photo is set. */
    val photoName: String? = null,
    val memberSince: Long = 0L,
)

/** Small app preferences. None of this is a credential; it is display/profile data stored on the device only. */
class AppSettings(context: Context, uid: String) {
    private val prefs = openPrefs(context.applicationContext, uid)

    private val _themeMode = MutableStateFlow(readEnum("theme", ThemeMode.Light))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _fontSize = MutableStateFlow(readEnum("font", FontSize.Medium))
    val fontSize: StateFlow<FontSize> = _fontSize.asStateFlow()

    private val _autoSync = MutableStateFlow(prefs.getBoolean("auto_sync", false))
    /** Saved preference. The scheduled sync worker reads this; it does not start any work by itself. */
    val autoSync: StateFlow<Boolean> = _autoSync.asStateFlow()

    private val _backupFrequency = MutableStateFlow(readEnum("backup_freq", BackupFrequency.Daily))
    val backupFrequency: StateFlow<BackupFrequency> = _backupFrequency.asStateFlow()

    private val _profile = MutableStateFlow(loadProfile())
    val profile: StateFlow<UserProfile> = _profile.asStateFlow()

    private val _userName = MutableStateFlow(_profile.value.name)
    val userName: StateFlow<String> = _userName.asStateFlow()

    private val _userEmail = MutableStateFlow(_profile.value.email)
    val userEmail: StateFlow<String> = _userEmail.asStateFlow()

    private val _customFolders = MutableStateFlow(prefs.getStringSet("folders", emptySet())?.toList()?.sorted() ?: emptyList())
    val customFolders: StateFlow<List<String>> = _customFolders.asStateFlow()

    fun setThemeMode(mode: ThemeMode) { _themeMode.value = mode; prefs.edit().putString("theme", mode.name).apply() }
    fun setAutoSync(on: Boolean) { _autoSync.value = on; prefs.edit().putBoolean("auto_sync", on).apply() }
    fun setBackupFrequency(f: BackupFrequency) { _backupFrequency.value = f; prefs.edit().putString("backup_freq", f.name).apply() }
    fun setFontSize(size: FontSize) { _fontSize.value = size; prefs.edit().putString("font", size.name).apply() }

    /** Saves every text field. The photo is managed separately through [setPhotoName]. */
    fun updateProfile(p: UserProfile) {
        val clean = p.copy(
            name = p.name.trim().ifEmpty { "User" },
            title = p.title.trim(), company = p.company.trim(), email = p.email.trim(),
            phone = p.phone.trim(), location = p.location.trim(), bio = p.bio.trim(),
            photoName = _profile.value.photoName,
            memberSince = _profile.value.memberSince,
        )
        prefs.edit()
            .putString("name", clean.name).putString("title", clean.title).putString("company", clean.company)
            .putString("email", clean.email).putString("phone", clean.phone).putString("location", clean.location)
            .putString("bio", clean.bio)
            .apply()
        publish(clean)
    }

    fun setPhotoName(name: String?) {
        prefs.edit().apply { if (name == null) remove("photo") else putString("photo", name) }.apply()
        publish(_profile.value.copy(photoName = name))
    }

    fun addFolder(name: String) {
        val n = name.trim()
        if (n.isEmpty() || _customFolders.value.any { it.equals(n, ignoreCase = true) }) return
        val next = (_customFolders.value + n).sorted()
        _customFolders.value = next
        prefs.edit().putStringSet("folders", next.toSet()).apply()
    }

    fun removeFolder(name: String) {
        val next = _customFolders.value.filterNot { it.equals(name, ignoreCase = true) }
        _customFolders.value = next
        prefs.edit().putStringSet("folders", next.toSet()).apply()
    }

    fun renameFolder(old: String, new: String) {
        val n = new.trim()
        if (n.isEmpty()) return
        val next = (_customFolders.value.filterNot { it.equals(old, ignoreCase = true) } + n)
            .distinctBy { it.lowercase() }.sorted()
        _customFolders.value = next
        prefs.edit().putStringSet("folders", next.toSet()).apply()
    }

    /** First sign-in: fill the profile card from the Firebase account (name, email). */
    fun seedProfile(name: String, email: String) {
        val p = _profile.value
        if ((p.name == "User" || p.name.isBlank()) && p.email.isBlank() && (name.isNotBlank() || email.isNotBlank())) {
            updateProfile(p.copy(name = name.ifBlank { p.name }, email = email))
        }
    }

    private fun publish(p: UserProfile) {
        _profile.value = p
        _userName.value = p.name
        _userEmail.value = p.email
    }

    private fun loadProfile(): UserProfile {
        var since = prefs.getLong("since", 0L)
        if (since == 0L) {
            since = System.currentTimeMillis()
            prefs.edit().putLong("since", since).apply()
        }
        return UserProfile(
            name = prefs.getString("name", "User") ?: "User",
            title = prefs.getString("title", "") ?: "",
            company = prefs.getString("company", "") ?: "",
            email = prefs.getString("email", "") ?: "",
            phone = prefs.getString("phone", "") ?: "",
            location = prefs.getString("location", "") ?: "",
            bio = prefs.getString("bio", "") ?: "",
            photoName = prefs.getString("photo", null),
            memberSince = since,
        )
    }

    private companion object {
        /** Preferences are kept per account. The first account on a device adopts the settings from before accounts existed. */
        fun openPrefs(context: Context, uid: String): android.content.SharedPreferences {
            val mine = context.getSharedPreferences("app_settings_$uid", Context.MODE_PRIVATE)
            if (mine.all.isEmpty()) {
                val legacy = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
                if (legacy.all.isNotEmpty()) {
                    val e = mine.edit()
                    for ((k, v) in legacy.all) {
                        when (v) {
                            is String -> e.putString(k, v)
                            is Boolean -> e.putBoolean(k, v)
                            is Long -> e.putLong(k, v)
                            is Int -> e.putInt(k, v)
                            is Float -> e.putFloat(k, v)
                            is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toSet())
                        }
                    }
                    e.apply()
                    legacy.edit().clear().apply()
                }
            }
            return mine
        }
    }

    private inline fun <reified E : Enum<E>> readEnum(key: String, default: E): E =
        runCatching { enumValueOf<E>(prefs.getString(key, default.name) ?: default.name) }.getOrDefault(default)
}
