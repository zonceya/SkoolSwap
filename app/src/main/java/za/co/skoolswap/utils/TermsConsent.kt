package za.co.skoolswap.utils

import android.content.Context
import com.google.firebase.auth.FirebaseAuth

/** Asks each user to accept the terms once, before they can post a listing. */
object TermsConsent {

    private const val PREFS = "terms_consent"

    // Raise this when the terms change, to ask everyone again.
    private const val TERMS_VERSION = 1

    fun ensureAccepted(
        context: Context,
        onAccepted: () -> Unit = {},
        onDeclined: () -> Unit = {}
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "accepted_${FirebaseAuth.getInstance().currentUser?.uid ?: "unknown"}"

        if (prefs.getInt(key, 0) >= TERMS_VERSION) {
            onAccepted()
            return
        }

        DialogHelper.showConfirmationDialog(
            context = context,
            action = DialogAction.AcceptTerms,
            onConfirm = {
                prefs.edit().putInt(key, TERMS_VERSION).apply()
                onAccepted()
            },
            onCancel = onDeclined
        )
    }
}