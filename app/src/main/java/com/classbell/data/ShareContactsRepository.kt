package com.classbell.data

import com.classbell.data.db.ShareContactDao
import com.classbell.data.db.ShareContactEntity
import com.classbell.share.PhoneNumbers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** A saved number the share sheet can pre-fill. */
data class ShareContact(
    val id: Long = 0L,
    val label: String,
    /** Normalised digits only, no '+'. */
    val phone: String
) {
    val prettyPhone: String get() = PhoneNumbers.pretty(phone)
}

/**
 * The hand-typed share list. Separate from the timetable data because it is a
 * different concern with a different lifetime, and keeping it apart makes it
 * obvious that no contacts permission is involved anywhere.
 */
class ShareContactsRepository(private val dao: ShareContactDao) {

    fun observeAll(): Flow<List<ShareContact>> =
        dao.observeAll().map { rows ->
            rows.map { ShareContact(it.id, it.label, it.phone) }
        }

    /**
     * @return the row id, or null when [rawPhone] could not be normalised into
     *   something `wa.me` would accept.
     */
    suspend fun add(label: String, rawPhone: String): Long? {
        val normalized = PhoneNumbers.normalize(rawPhone) ?: return null
        return dao.upsert(
            ShareContactEntity(
                label = label.trim().ifBlank { PhoneNumbers.pretty(normalized) },
                phone = normalized
            )
        )
    }

    suspend fun update(contact: ShareContact, rawPhone: String): Boolean {
        val normalized = PhoneNumbers.normalize(rawPhone) ?: return false
        dao.update(
            ShareContactEntity(
                id = contact.id,
                label = contact.label.trim().ifBlank { PhoneNumbers.pretty(normalized) },
                phone = normalized
            )
        )
        return true
    }

    suspend fun delete(id: Long) = dao.deleteById(id)
}
