package app.notes.secret.cwp.auth

/** Pure validation rules (unit-tested). Messages are shown directly under the form fields. */
object Validation {
    private val EMAIL = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")
    private val USERNAME = Regex("^[a-z][a-z0-9_.]{2,19}$")

    fun fullName(v: String): String? {
        val t = v.trim()
        return when {
            t.isEmpty() -> "Enter your full name"
            t.length < 2 -> "Name is too short"
            t.length > 60 -> "Name is too long"
            else -> null
        }
    }

    fun username(v: String): String? {
        val t = v.trim().lowercase()
        return when {
            t.isEmpty() -> "Choose a username"
            t.length < 3 -> "At least 3 characters"
            t.length > 20 -> "At most 20 characters"
            !t[0].isLetter() -> "Must start with a letter"
            !USERNAME.matches(t) -> "Use only letters, numbers, dot and underscore"
            else -> null
        }
    }

    fun email(v: String): String? {
        val t = v.trim()
        return when {
            t.isEmpty() -> "Enter your email"
            !EMAIL.matches(t) -> "Enter a valid email address"
            else -> null
        }
    }

    /** At least 8 characters with an upper-case letter, a lower-case letter and a digit. */
    fun password(v: String): String? = when {
        v.isEmpty() -> "Enter a password"
        v.length < 8 -> "At least 8 characters"
        v.none { it.isUpperCase() } -> "Add an upper-case letter"
        v.none { it.isLowerCase() } -> "Add a lower-case letter"
        v.none { it.isDigit() } -> "Add a number"
        else -> null
    }

    fun confirm(password: String, confirm: String): String? = when {
        confirm.isEmpty() -> "Re-enter your password"
        password != confirm -> "Passwords do not match"
        else -> null
    }

    fun normalizeUsername(v: String) = v.trim().lowercase()
}
