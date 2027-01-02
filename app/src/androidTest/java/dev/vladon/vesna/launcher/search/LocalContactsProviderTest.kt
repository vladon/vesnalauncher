package dev.vladon.vesna.launcher.search

import android.Manifest
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.provider.ContactsContract
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class LocalContactsProviderTest {
    @Test
    fun revokingPermissionDuringProviderQueryDropsContactResults() {
        val provider = FixtureProvider()
        val context = ContactTestContext(ApplicationProvider.getApplicationContext(), provider)
        provider.onQuery = { context.granted = false }

        val results = LocalContacts.search(context, "Alice", includeContent = true, CancellationSignal())

        assertTrue(results.isEmpty())
        assertEquals(1, provider.queryCount)
    }

    @Test
    fun contactCardContentIsQueriedOnlyWhenSeparatelyEnabled() {
        val provider = FixtureProvider()
        val context = ContactTestContext(ApplicationProvider.getApplicationContext(), provider)

        val nameOnly = LocalContacts.search(context, "Alice", includeContent = false, CancellationSignal())
        assertEquals(1, provider.queryCount)
        assertTrue(nameOnly.single().phoneNumber == null)
        assertTrue(nameOnly.single().emailAddress == null)

        provider.queryCount = 0
        val withContent = LocalContacts.search(context, "Alice", includeContent = true, CancellationSignal()).single()
        assertEquals(3, provider.queryCount)
        assertEquals("5550102", withContent.phoneNumber)
        assertEquals("alice@example.test", withContent.emailAddress)
    }

    @Test
    fun sameNameContactsRemainDistinctAndDuplicateLookupRowsCollapse() {
        val provider = FixtureProvider().apply {
            rows = listOf(
                ContactRow(1L, "alice-one", "Alice"),
                ContactRow(2L, "alice-two", "Alice"),
                ContactRow(1L, "alice-one", "Alice")
            )
        }
        val context = ContactTestContext(ApplicationProvider.getApplicationContext(), provider)

        val results = LocalContacts.search(context, "Alice", includeContent = false, CancellationSignal())

        assertEquals(2, results.size)
        assertEquals(2, results.map { it.lookupUri }.toSet().size)
    }

    @Test(expected = OperationCanceledException::class)
    fun cancellationSignalStopsProviderLookup() {
        val provider = FixtureProvider()
        val context = ContactTestContext(ApplicationProvider.getApplicationContext(), provider)
        val cancellation = CancellationSignal().apply { cancel() }

        LocalContacts.search(context, "Alice", includeContent = true, cancellation)
    }

    private class ContactTestContext(base: Context, provider: FixtureProvider) : ContextWrapper(base) {
        @Volatile var granted = true
        private val resolver = ContentResolver.wrap(provider)

        override fun getContentResolver(): ContentResolver = resolver

        override fun checkSelfPermission(permission: String): Int =
            if (permission == Manifest.permission.READ_CONTACTS && granted) PackageManager.PERMISSION_GRANTED
            else if (permission == Manifest.permission.READ_CONTACTS) PackageManager.PERMISSION_DENIED
            else baseContext.checkSelfPermission(permission)
    }

    private data class ContactRow(val id: Long, val lookupKey: String, val displayName: String)

    private class FixtureProvider : ContentProvider() {
        @Volatile var onQuery: (() -> Unit)? = null
        @Volatile var queryCount = 0
        var rows = listOf(ContactRow(1L, "alice-key", "Alice"))

        override fun onCreate(): Boolean = true

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
            queryCount++
            onQuery?.invoke()
            val columns = projection!!
            val isEmailQuery = uri.toString().startsWith(ContactsContract.CommonDataKinds.Email.CONTENT_FILTER_URI.toString())
            return MatrixCursor(columns).apply {
                rows.forEach { row ->
                    addRow(columns.map { column ->
                        when (column) {
                            ContactsContract.Contacts._ID,
                            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                            ContactsContract.CommonDataKinds.Email.CONTACT_ID -> row.id
                            ContactsContract.Contacts.LOOKUP_KEY,
                            ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
                            ContactsContract.CommonDataKinds.Email.LOOKUP_KEY -> row.lookupKey
                            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                            ContactsContract.CommonDataKinds.Email.DISPLAY_NAME_PRIMARY -> row.displayName
                            "data1" -> if (isEmailQuery) "alice@example.test" else "5550102"
                            else -> null
                        }
                    })
                }
            }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }
}
