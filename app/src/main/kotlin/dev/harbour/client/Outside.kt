package dev.harbour.client

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri

/**
 * The only place Harbour hands anything to another app: a web link the user tapped,
 * opened in their own browser. Only plain http(s) addresses outside discord.com qualify.
 */
internal object Outside {
    fun open(host: MainActivity, url: String?) {
        val target = WebPolicy.external(url)
        if (target == null) {
            host.toast("This link can't be opened.")
            return
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            host.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            host.toast("No app on this device can open web links.")
        } catch (_: SecurityException) {
            host.toast("This link can't be opened.")
        }
    }
}
