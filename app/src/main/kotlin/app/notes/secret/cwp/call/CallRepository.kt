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
    val answeredAt: Long = 0L,
    val endedAt: Long = 0L,
) {
    val isLive: Boolean get() = status == "ringing" || status == "accepted"
    /** Seconds the two people actually talked (0 when nobody picked up). */
    val talkSeconds: Long get() = if (answeredAt > 0 && endedAt > answeredAt) (endedAt - answeredAt) / 1000 else 0L
}

/** A call problem with a message that is safe to show to the person. */
class CallException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Turns any failure of the call flow into a short, specific message instead of a generic one. */
fun describeCallError(e: Throwable, fallback: String): String = when (e) {
    is CallException -> e.message ?: fallback
    is kotlinx.coroutines.TimeoutCancellationException ->
        "The server didn't answer in time. Check your internet connection and try again."
    is com.google.firebase.firestore.FirebaseFirestoreException -> when (e.code) {
        com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "Calls are blocked by the database rules. Publish the latest firebase/firestore.rules in the Firebase console."
        com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE ->
            "No connection to the server. Check your internet connection and try again."
        else -> "$fallback (${e.code.name.lowercase().replace('_', ' ')})"
    }
    is java.net.UnknownHostException, is java.net.SocketTimeoutException, is java.net.ConnectException ->
        "Can't reach the call server. Check your internet connection and try again."
    else -> e.message?.takeIf { it.isNotBlank() && it.length < 140 }?.let { "$fallback ($it)" } ?: fallback
}

class LiveKitCredentials(val url: String, val token: String)

/**
 * Call signalling in Firestore (`calls/{id}`: ringing -> accepted -> ended / declined / missed) and LiveKit token
 * requests. The audio/video itself never touches Firestore: it flows through LiveKit Cloud.
 */
class CallRepository(private val myUid: String) {
    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    private fun calls() = db.collection("calls")
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    suspend fun startCall(chatId: String, calleeUid: String, video: Boolean): CallInfo {
        val ref = calls().document()
        // A Firestore write waits forever while the phone is offline, so give it a limit and report it clearly.
        kotlinx.coroutines.withTimeout(12_000) {
            ref.set(
                mapOf(
                    "callerId" to myUid, "calleeId" to calleeUid, "chatId" to chatId,
                    "video" to video, "status" to "ringing", "createdAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
        }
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
        kotlinx.coroutines.withTimeout(10_000) { calls().document(callId).update(u).await() }
    }

    /** My recent calls (made and received), newest first. Two queries, merged: no composite index is needed. */
    fun history(): Flow<List<CallInfo>> = callbackFlow {
        var made = emptyList<CallInfo>()
        var received = emptyList<CallInfo>()
        fun push() { trySend((made + received).distinctBy { it.id }.sortedByDescending { it.createdAt }.take(100)) }
        val r1 = calls().whereEqualTo("callerId", myUid).limit(100).addSnapshotListener { snap, err ->
            if (err == null) { made = snap?.documents.orEmpty().mapNotNull { parse(it) }; push() }
        }
        val r2 = calls().whereEqualTo("calleeId", myUid).limit(100).addSnapshotListener { snap, err ->
            if (err == null) { received = snap?.documents.orEmpty().mapNotNull { parse(it) }; push() }
        }
        awaitClose { r1.remove(); r2.remove() }
    }

    /** Asks the token service on Vercel for a LiveKit token. It checks the Firebase sign-in and that I am part of the call. */
    suspend fun credentials(callId: String): LiveKitCredentials {
        val user = FirebaseAuth.getInstance().currentUser ?: throw CallException("You're signed out. Sign in again to make calls.")
        val idToken = kotlinx.coroutines.withTimeout(10_000) { user.getIdToken(false).await().token }
            ?: throw CallException("Couldn't get your sign-in token. Sign out and in again.")
        val body = JSONObject().put("callId", callId).toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url(TOKEN_URL).header("Authorization", "Bearer $idToken").post(body).build()
        return withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) {
                    val detail = runCatching { JSONObject(text).optString("error") }.getOrDefault("")
                    throw CallException(
                        when (r.code) {
                            401 -> "Your sign-in expired. Sign out and in again, then retry."
                            403 -> "You're not part of this call."
                            404 -> "The call server isn't deployed (token service returned 404)."
                            in 500..599 -> "The call server isn't configured yet (error ${r.code}). Check the LiveKit and Firebase variables in Vercel."
                            else -> "Call server error ${r.code}${if (detail.isNotBlank()) ": $detail" else ""}"
                        }
                    )
                }
                val j = try { JSONObject(text) } catch (e: Exception) { throw CallException("The call server sent an unexpected reply.") }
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
            answeredAt = d.getTimestamp("answeredAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L,
            endedAt = d.getTimestamp("endedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L,
        )
    }

    companion object {
        /** Token service (Vercel project in vercel-functions/). */
        const val TOKEN_URL = "https://notes-functions.vercel.app/api/livekit-token"
        const val STALE_MS = 60_000L
        const val RING_TIMEOUT_MS = 45_000L
    }
}
