package com.olyx.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

object OlyxContactResolver {

    data class ContactMatch(val name: String, val phone: String)

    fun resolvePhone(context: Context, rawTarget: String): String {
        val cleaned = rawTarget.trim()
        if (cleaned.isEmpty()) return ""

        // If target already looks like a phone number (at least 7 digits), use it directly.
        val digitsOnly = cleaned.replace(Regex("[^0-9+]"), "")
        if (digitsOnly.count { it.isDigit() } >= 7) {
            return digitsOnly
        }

        val match = findByName(context, cleaned)
        return match?.phone.orEmpty()
    }

    fun findByName(context: Context, query: String): ContactMatch? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null

        var exactMatch: ContactMatch? = null
        var startsWithMatch: ContactMatch? = null
        var containsMatch: ContactMatch? = null

        runCatching {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val displayName = cursor.getString(nameIdx)?.trim().orEmpty()
                    val number = cursor.getString(numIdx)?.trim().orEmpty()
                        .replace(Regex("[^0-9+]"), "")
                    if (displayName.isEmpty() || number.isEmpty()) continue
                    val low = displayName.lowercase()
                    when {
                        low == q -> {
                            exactMatch = ContactMatch(displayName, number)
                            return@use
                        }
                        low.startsWith(q) && startsWithMatch == null -> {
                            startsWithMatch = ContactMatch(displayName, number)
                        }
                        (low.contains(q) || q.contains(low)) && containsMatch == null -> {
                            containsMatch = ContactMatch(displayName, number)
                        }
                    }
                }
            }
        }
        return exactMatch ?: startsWithMatch ?: containsMatch
    }
}
