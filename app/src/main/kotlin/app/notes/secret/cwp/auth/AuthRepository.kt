package app.notes.secret.cwp.auth

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await

/** The signed-in person. [uid] is the stable Firebase user id used for all per-account data. */
data class Account(val uid: String, val name: String, val email: String)

sealed interface AuthState {
    /** google-services.json is missing, so Firebase cannot start. */
    data object NotConfigured : AuthState
    data object SignedOut : AuthState
    data class SignedIn(val account: Account) : AuthState
}

class AuthException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Firebase Authentication (email + password) plus the Firestore profile documents.
 * Session persistence is handled by the Firebase SDK; [state] always reflects the current session.
 */
class AuthRepository(context: Context) {
    private val appContext = context.applicationContext
    val isConfigured: Boolean = FirebaseApp.getApps(appContext).isNotEmpty()

    private val prefs = appContext.getSharedPreferences("auth_prefs", Context.MODE_PRIVATE)

    private val auth: FirebaseAuth? get() = if (isConfigured) FirebaseAuth.getInstance() else null
    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()

    private val _notice = MutableStateFlow<String?>(null)
    /** A message for the login screen, e.g. when the session expired. */
    val notice: StateFlow<String?> = _notice.asStateFlow()
    fun clearNotice() { _notice.value = null }

    private val _isAdmin = MutableStateFlow(false)
    /** True when the signed-in account carries the `admin` claim (set server-side, never from the app). */
    val isAdmin: StateFlow<Boolean> = _isAdmin.asStateFlow()

    private val _state = MutableStateFlow(computeState())
    val state: StateFlow<AuthState> = _state.asStateFlow()

    init {
        auth?.addAuthStateListener { _state.value = computeState() }
    }

    /** "Remember session" checkbox: when off, the session ends the next time the app is opened from scratch. */
    var rememberSession: Boolean
        get() = prefs.getBoolean("remember", true)
        set(v) { prefs.edit().putBoolean("remember", v).apply() }

    private fun computeState(): AuthState {
        val a = auth ?: return AuthState.NotConfigured
        val u = a.currentUser ?: return AuthState.SignedOut
        return AuthState.SignedIn(Account(u.uid, u.displayName.orEmpty(), u.email.orEmpty()))
    }

    val currentAccount: Account? get() = (state.value as? AuthState.SignedIn)?.account

    // ---- sign in / out ----------------------------------------------------------------------------------------

    suspend fun login(email: String, password: String) {
        val a = auth ?: throw AuthException(NOT_CONFIGURED)
        try {
            a.signInWithEmailAndPassword(email.trim(), password).await()
        } catch (e: Exception) {
            throw AuthException(friendly(e, login = true), e)
        }
    }

    /**
     * Creates the Firebase account, then claims the username and writes the profile in one Firestore transaction.
     * If the username is taken (or anything fails after the account was created) the new account is deleted again,
     * so no half-created accounts are left behind.
     */
    suspend fun signUp(fullName: String, username: String, email: String, password: String) {
        val a = auth ?: throw AuthException(NOT_CONFIGURED)
        val uname = Validation.normalizeUsername(username)
        val user = try {
            a.createUserWithEmailAndPassword(email.trim(), password).await().user ?: throw AuthException("Could not create the account.")
        } catch (e: AuthException) {
            throw e
        } catch (e: Exception) {
            throw AuthException(friendly(e, login = false), e)
        }

        try {
            user.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(fullName.trim()).build()).await()
            val usernameRef = db.collection("usernames").document(uname)
            val profileRef = db.collection("profiles").document(user.uid)
            val userRef = db.collection("users").document(user.uid)
            db.runTransaction<Unit> { tx ->
                if (tx.get(usernameRef).exists()) {
                    throw FirebaseFirestoreException("username taken", FirebaseFirestoreException.Code.ALREADY_EXISTS)
                }
                tx.set(usernameRef, mapOf("uid" to user.uid))
                tx.set(
                    profileRef,
                    mapOf(
                        "fullName" to fullName.trim(),
                        "username" to uname,
                        "usernameLower" to uname,
                        "photoUrl" to "",
                        "createdAt" to FieldValue.serverTimestamp(),
                    ),
                )
                tx.set(userRef, mapOf("email" to email.trim(), "createdAt" to FieldValue.serverTimestamp()))
                Unit
            }.await()
            _state.value = computeState()
        } catch (e: Exception) {
            runCatching { user.delete().await() }
            a.signOut()
            val taken = (e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.ALREADY_EXISTS ||
                (e.cause as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.ALREADY_EXISTS
            throw AuthException(if (taken) "That username was just taken. Choose another one." else friendly(e, login = false), e)
        }
    }

    suspend fun isUsernameAvailable(username: String): Boolean {
        if (!isConfigured) return true
        val uname = Validation.normalizeUsername(username)
        return !db.collection("usernames").document(uname).get().await().exists()
    }

    suspend fun refreshAdmin() {
        val user = auth?.currentUser
        _isAdmin.value = if (user == null) false else try {
            user.getIdToken(false).await().claims["admin"] == true
        } catch (e: Exception) { false }
    }

    /** Always succeeds from the caller's point of view, so the form cannot be used to discover which emails exist. */
    suspend fun sendPasswordReset(email: String) {
        val a = auth ?: throw AuthException(NOT_CONFIGURED)
        try {
            a.sendPasswordResetEmail(email.trim()).await()
        } catch (e: FirebaseAuthInvalidUserException) {
            // Pretend it worked.
        } catch (e: Exception) {
            if (e is FirebaseNetworkException || e is FirebaseTooManyRequestsException) throw AuthException(friendly(e, login = false), e)
        }
    }

    /** Re-checks the account's password (used to recover a forgotten Private Space PIN). */
    suspend fun reauthenticate(password: String) {
        val a = auth ?: throw AuthException(NOT_CONFIGURED)
        val u = a.currentUser ?: throw AuthException("You are signed out.")
        val email = u.email ?: throw AuthException("This account has no email.")
        try {
            u.reauthenticate(EmailAuthProvider.getCredential(email, password)).await()
        } catch (e: Exception) {
            throw AuthException(friendly(e, login = true), e)
        }
    }

    /**
     * Called on launch. If the account was deleted or disabled, or its credentials expired, the session is ended.
     * Network problems are ignored (the user stays signed in offline). Returns true when the session was ended.
     */
    suspend fun validateSession(): Boolean {
        val a = auth ?: return false
        val user = a.currentUser ?: return false
        return try {
            user.reload().await()
            false
        } catch (e: FirebaseAuthInvalidUserException) {
            a.signOut(); _notice.value = SESSION_EXPIRED; true
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            a.signOut(); _notice.value = SESSION_EXPIRED; true
        } catch (e: Exception) {
            false
        }
    }

    fun signOut() {
        auth?.signOut()
        _state.value = computeState()
    }

    private fun friendly(e: Throwable, login: Boolean): String = when (e) {
        is FirebaseAuthUserCollisionException -> "An account with this email already exists."
        is FirebaseAuthWeakPasswordException -> "That password is too weak. Use a stronger one."
        is FirebaseAuthInvalidCredentialsException ->
            if (login) "Email or password is incorrect." else "That email address looks invalid."
        is FirebaseAuthInvalidUserException -> if (login) "Email or password is incorrect." else "This account is not available."
        is FirebaseNetworkException -> "No internet connection. Check your network and try again."
        is FirebaseTooManyRequestsException -> "Too many attempts. Please wait a few minutes and try again."
        is FirebaseFirestoreException -> when (e.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED -> "The server rejected this request. Make sure the Firestore rules from the project are deployed."
            FirebaseFirestoreException.Code.UNAVAILABLE -> "The server is unreachable. Try again in a moment."
            else -> "Something went wrong (${e.code.name.lowercase()}). Please try again."
        }
        else -> "Something went wrong. Please try again."
    }

    companion object {
        const val SESSION_EXPIRED = "Your session expired. Please log in again."
        const val NOT_CONFIGURED = "Firebase is not configured. Add app/google-services.json and rebuild."
    }
}
