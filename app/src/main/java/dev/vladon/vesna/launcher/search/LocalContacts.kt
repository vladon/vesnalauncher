package dev.vladon.vesna.launcher.search

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.os.UserManager
import android.provider.ContactsContract
import android.os.CancellationSignal

/** One contact in the current Android profile; no contact data is persisted. */
internal data class LocalContactResult(
    val lookupUri: Uri,
    val displayName: String,
    val phoneNumber: String? = null,
    val emailAddress: String? = null,
)

/** Shared search/picker boundary. The picker URI is temporary; callers must not assume a persistent grant. */
internal fun localContactsSearchAllowed(permissionGranted: Boolean, profileUnlocked: Boolean, profileQuiet: Boolean): Boolean =
    permissionGranted && profileUnlocked && !profileQuiet

internal object LocalContacts {
    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun canSearch(context: Context): Boolean {
        return try {
            val users = context.getSystemService(UserManager::class.java) ?: return false
            val user = Process.myUserHandle()
            if (!hasPermission(context)) return false
            localContactsSearchAllowed(true, users.isUserUnlocked(user), users.isQuietModeEnabled(user))
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    fun pickerIntent(): Intent = Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI)

    fun search(context: Context, query: String, includeContent: Boolean, cancellation: CancellationSignal): List<LocalContactResult> {
        if (query.isBlank() || !canSearch(context)) return emptyList()
        val contacts = LinkedHashMap<String, LocalContactResult>()
        val resolver = context.contentResolver
        val contactColumns = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.LOOKUP_KEY,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
        )

        fun addRows(uri: Uri, columns: Array<String>, maxRows: Int = RESULT_LIMIT, value: (android.database.Cursor) -> Unit) {
            cancellation.throwIfCanceled()
            if (!canSearch(context)) throw SecurityException("Contacts access is no longer allowed")
            resolver.query(uri, columns, null, null, "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC", cancellation)
                ?.use { cursor ->
                    var rows = 0
                    while (rows < maxRows && cursor.moveToNext()) {
                        cancellation.throwIfCanceled()
                        value(cursor)
                        rows++
                    }
                }
        }

        fun addContact(id: Long, lookupKey: String?, name: String?, update: (LocalContactResult) -> LocalContactResult = { it }) {
            if (lookupKey == null || name.isNullOrBlank()) return
            val uri = ContactsContract.Contacts.getLookupUri(id, lookupKey) ?: return
            val key = uri.toString()
            val current = contacts[key]
            if (current == null && contacts.size >= RESULT_LIMIT) return
            contacts[key] = update(current ?: LocalContactResult(uri, name))
        }

        try {
            val nameUri = ContactsContract.Contacts.CONTENT_FILTER_URI.buildUpon().appendPath(query).build()
            addRows(nameUri, contactColumns) { cursor ->
                addContact(cursor.getLong(0), cursor.getString(1), cursor.getString(2))
            }

            if (includeContent) {
                val phoneUri = ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI.buildUpon().appendPath(query).build()
                val phoneColumns = arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                )
                addRows(phoneUri, phoneColumns, maxRows = RESULT_LIMIT * 8) { cursor ->
                    val number = cursor.getString(3)
                    if (!number.isNullOrBlank()) addContact(cursor.getLong(0), cursor.getString(1), cursor.getString(2)) { it.copy(phoneNumber = it.phoneNumber ?: number) }
                }

                val emailUri = ContactsContract.CommonDataKinds.Email.CONTENT_FILTER_URI.buildUpon().appendPath(query).build()
                val emailColumns = arrayOf(
                    ContactsContract.CommonDataKinds.Email.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Email.LOOKUP_KEY,
                    ContactsContract.CommonDataKinds.Email.DISPLAY_NAME_PRIMARY,
                    ContactsContract.CommonDataKinds.Email.ADDRESS,
                )
                addRows(emailUri, emailColumns, maxRows = RESULT_LIMIT * 8) { cursor ->
                    val address = cursor.getString(3)
                    if (!address.isNullOrBlank()) addContact(cursor.getLong(0), cursor.getString(1), cursor.getString(2)) { it.copy(emailAddress = it.emailAddress ?: address) }
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        }

        cancellation.throwIfCanceled()
        if (!canSearch(context)) return emptyList()
        return contacts.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayName }).take(RESULT_LIMIT)
    }

    private const val RESULT_LIMIT = 8
}
