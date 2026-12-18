package app.notes.secret.cwp.privatespace

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/** What is kept on the server: salt + PBKDF2 verifier of the passcode. Never the passcode itself. */
data class PinRecord(val salt: String, val verifier: String, val iterations: Int)

/**
 * Copy of the passcode verifier in Firestore (`pinVault/{uid}`, readable and writable only by the account owner).
 * It lets a reinstalled app, or a new phone, ask for the existing passcode instead of making the user create a new one.
 */
class PinRemote(private val uid: String) {
    private fun doc() = FirebaseFirestore.getInstance().collection("pinVault").document(uid)

    suspend fun fetch(): PinRecord? {
        val d = doc().get().await()
        if (!d.exists()) return null
        val salt = d.getString("salt") ?: return null
        val verifier = d.getString("verifier") ?: return null
        return PinRecord(salt, verifier, (d.getLong("iterations") ?: PinCrypto.ITERATIONS.toLong()).toInt())
    }

    suspend fun save(r: PinRecord) {
        doc().set(
            mapOf(
                "salt" to r.salt, "verifier" to r.verifier, "iterations" to r.iterations.toLong(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        ).await()
    }
}
