package app.notes.secret.cwp.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AuthUi(
    val loading: Boolean = false,
    val error: String? = null,
    val info: String? = null,
)

enum class UsernameStatus { Idle, Checking, Available, Taken, Unknown }

class AuthViewModel(private val repo: AuthRepository) : ViewModel() {
    private val _ui = MutableStateFlow(AuthUi())
    val ui: StateFlow<AuthUi> = _ui.asStateFlow()

    /** Shown on the welcome screen, e.g. "Your session expired". */
    val notice: StateFlow<String?> = repo.notice

    val rememberSession: Boolean get() = repo.rememberSession

    fun clearMessages() { _ui.value = AuthUi() }
    fun clearNotice() { repo.clearNotice() }

    fun login(email: String, password: String, remember: Boolean) {
        launchAuth { repo.rememberSession = remember; repo.login(email, password) }
    }

    fun signUp(fullName: String, username: String, email: String, password: String) {
        launchAuth { repo.rememberSession = true; repo.signUp(fullName, username, email, password) }
    }

    fun resetPassword(email: String) {
        viewModelScope.launch {
            _ui.value = AuthUi(loading = true)
            _ui.value = try {
                repo.sendPasswordReset(email)
                AuthUi(info = "If an account exists for that email, a reset link is on its way.")
            } catch (e: AuthException) {
                AuthUi(error = e.message)
            }
        }
    }

    suspend fun usernameStatus(username: String): UsernameStatus =
        try {
            if (repo.isUsernameAvailable(username)) UsernameStatus.Available else UsernameStatus.Taken
        } catch (e: Exception) {
            UsernameStatus.Unknown
        }

    private fun launchAuth(block: suspend () -> Unit) {
        viewModelScope.launch {
            _ui.value = AuthUi(loading = true)
            _ui.value = try {
                block()
                AuthUi()
            } catch (e: AuthException) {
                AuthUi(error = e.message ?: "Something went wrong.")
            }
        }
    }
}
