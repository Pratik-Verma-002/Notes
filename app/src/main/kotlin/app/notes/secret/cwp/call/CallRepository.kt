package app.notes.secret.cwp.call

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

data class CallInfo(
    val id: String,
    val chatId: String,
    val callerId: String,
    val calleeId: String,
    val video: Boolean,
    val status: String,
    val createdAt: Long,
) {
    val isLive: Boolean get() = status == "ringing" || status == "accepted"
}

class LiveKitCredentials(val url: String, val token: String)

/**
 * Call signalling in Firestore (`calls/{id}`: ringing -> accepted -> ended / declined / missed) and LiveKit token
 * requests. The audio/video itself never touches Firestore: it flows through LiveKit Cloud.
 */
class CallRepository(private val myUid: String) {
    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    private fun calls() = db.collection("calls")
    private val http = OkHttpClient()

    suspend fun startCall(chatId: String, calleeUid: String, video: Boolean): CallInfo {
        val ref = calls().document()
        ref.set(
            mapOf(
                "callerId" to myUid, "calleeId" to calleeUid, "chatId" to chatId,
                "video" to video, "status" to "ringing", "createdAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
        return CallInfo(ref.id, chatId, myUid, calleeUid, video, "ringing", System.currentTimeMillis())
    }

    /** The newest call that is ringing for me (older than [STALE_MS] is ignored: the caller gave up). */
    fun incoming(): Flow<CallInfo?> = callbackFlow {
        val reg = calls().whereEqualTo("calleeId", myUid).whereEqualTo("status", "ringing")
            .addSnapshotListener { snap, err ->
                if (err != null) { trySend(null); return@addSnapshotListener }
                val now = System.currentTimeMillis()
                trySend(
                    snap?.documents.orEmpty().mapNotNull { parse(it) }
                        .filter { now - it.createdAt < STALE_MS }.maxByOrNull { it.createdAt },
                )
            }
        awaitClose { reg.remove() }
    }

    fun observe(callId: String): Flow<CallInfo?> = callbackFlow {
        val reg = calls().document(callId).addSnapshotListener { snap, err ->
            if (err != null) { trySend(null); return@addSnapshotListener }
            trySend(snap?.let { parse(it) })
        }
        awaitClose { reg.remove() }
    }

    /** status: accepted, declined, ended or missed. */
    suspend fun setStatus(callId: String, status: String) {
        val u = mutableMapOf<String, Any>("status" to status)
        if (status == "accepted") u["answeredAt"] = FieldValue.serverTimestamp() else u["endedAt"] = FieldValue.serverTimestamp()
        calls().document(callId).update(u).await()
    }

    /** Asks the token service on Vercel for a LiveKit token. It checks the Firebase sign-in and that I am part of the call. */
    suspend fun credentials(callId: String): LiveKitCredentials {
        val user = FirebaseAuth.getInstance().currentUser ?: throw IOException("Not signed in")
        val idToken = user.getIdToken(false).await().token ?: throw IOException("No sign-in token")
        val body = JSONObject().put("callId", callId).toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url(TOKEN_URL).header("Authorization", "Bearer $idToken").post(body).build()
        return withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw IOException("Token service ${r.code}: ${runCatching { JSONObject(text).optString("error") }.getOrDefault("")}")
                val j = JSONObject(text)
                LiveKitCredentials(j.getString("url"), j.getString("token"))
            }
        }
    }

    private fun parse(d: DocumentSnapshot): CallInfo? {
        return CallInfo(
            id = d.id,
            chatId = d.getString("chatId") ?: return null,
            callerId = d.getString("callerId") ?: return null,
            calleeId = d.getString("calleeId") ?: return null,
            video = d.getBoolean("video") == true,
            status = d.getString("status") ?: return null,
            createdAt = d.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: System.currentTimeMillis(),
        )
    }

    companion object {
        /** Token service (Vercel project in vercel-functions/). */
        const val TOKEN_URL = "https://notes-functions.vercel.app/api/livekit-token"
        const val STALE_MS = 60_000L
        const val RING_TIMEOUT_MS = 45_000L
    }
}
