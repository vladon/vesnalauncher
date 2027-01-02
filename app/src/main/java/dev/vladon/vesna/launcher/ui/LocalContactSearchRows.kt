package dev.vladon.vesna.launcher.ui

import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.search.LocalContactResult
import dev.vladon.vesna.launcher.search.LocalContacts
import dev.vladon.vesna.launcher.settings.LauncherSearchPreferences

internal fun appendLocalContactSearchRows(
    container: LinearLayout,
    query: String,
    permissionDenied: Boolean,
    searching: Boolean,
    results: List<LocalContactResult>,
    textColor: Int,
    onEnable: () -> Unit,
    onIntent: (Intent) -> Unit,
) {
    if (query.isBlank()) return
    val context = container.context
    val preferences = LauncherSearchPreferences(context)
    val searchEnabled = preferences.contactsSearchEnabled
    val includeContent = preferences.contactCardContentEnabled
    val accessAvailable = LocalContacts.canSearch(context)
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + 0.5f).toInt()
    fun label(text: String, minHeightDp: Int = 48) = TextView(context).apply {
        this.text = text
        setTextColor(textColor)
        textSize = 14f
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(minHeightDp)
        setPadding(dp(16), dp(4), dp(16), dp(4))
    }
    if (!searchEnabled || !accessAvailable) {
        container.addView(label(context.getString(R.string.settings_local_contacts_enable)))
        container.addView(label(context.getString(R.string.search_contacts_profile_local), 40))
        container.addView(label(context.getString(R.string.settings_local_contacts_detail), 40))
        if (permissionDenied) {
            container.addView(label(context.getString(R.string.search_contacts_denied), 40))
        }
        container.addView(label(context.getString(R.string.search_contacts_allow)).apply {
            isFocusable = true
            setOnClickListener { onEnable() }
        })
        return
    }
    if (searching) {
        container.addView(label(context.getString(R.string.search_contacts_loading)))
        return
    }
    if (results.isEmpty()) {
        container.addView(label(context.getString(R.string.search_contacts_no_matches)))
        return
    }
    results.forEach { contact ->
        val card = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.addView(label(contact.displayName).apply {
            contentDescription = context.getString(R.string.contact_action_open) + ": ${contact.displayName}"
            isFocusable = true
            setOnClickListener { onIntent(Intent(Intent.ACTION_VIEW, contact.lookupUri)) }
        })
        if (includeContent && (contact.phoneNumber != null || contact.emailAddress != null)) {
            val details = listOfNotNull(contact.phoneNumber, contact.emailAddress).joinToString(" · ")
            card.addView(label(details, 40))
            val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            fun action(title: Int, uri: Uri, intentAction: String) = TextView(context).apply {
                setText(title)
                setTextColor(textColor)
                textSize = 14f
                gravity = Gravity.CENTER
                minHeight = dp(48)
                setPadding(dp(8), 0, dp(8), 0)
                isFocusable = true
                setOnClickListener { onIntent(Intent(intentAction, uri)) }
            }
            contact.phoneNumber?.let { phone ->
                actions.addView(action(R.string.contact_action_call, Uri.fromParts("tel", phone, null), Intent.ACTION_DIAL), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                actions.addView(action(R.string.contact_action_message, Uri.fromParts("smsto", phone, null), Intent.ACTION_SENDTO), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            contact.emailAddress?.let { email ->
                actions.addView(action(R.string.contact_action_email, Uri.fromParts("mailto", email, null), Intent.ACTION_SENDTO), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            card.addView(actions)
        }
        container.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
}
