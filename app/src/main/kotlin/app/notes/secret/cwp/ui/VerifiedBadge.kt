package app.notes.secret.cwp.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

/** Live: an administrator granting or revoking the badge shows up without reopening the screen. */
private fun verifiedFlow(uid: String) = callbackFlow {
    val registration = FirebaseFirestore.getInstance().collection("verified").document(uid)
        .addSnapshotListener { snapshot, _ -> if (snapshot != null) trySend(snapshot.exists()) }
    awaitClose { registration.remove() }
}

/** Blue tick shown right after a verified person's name; draws nothing for everyone else. */
@Composable
fun VerifiedBadge(uid: String?, size: Dp = 16.dp) {
    if (uid.isNullOrEmpty()) return
    val flow = remember(uid) { verifiedFlow(uid) }
    // Keyed by uid so a reused list row never shows the previous person's badge.
    val verified = key(uid) { flow.collectAsState(false).value }
    if (verified) Icon(Icons.Filled.Verified, contentDescription = "Verified", tint = Color(0xFF1D9BF0), modifier = Modifier.padding(start = 4.dp).size(size))
}
