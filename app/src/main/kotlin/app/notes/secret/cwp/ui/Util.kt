package app.notes.secret.cwp.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/** Finds the hosting Activity from any Compose context. */
fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
