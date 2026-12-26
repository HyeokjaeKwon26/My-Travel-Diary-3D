package com.traveler.core.media

import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.core.content.FileProvider

/**
 * Keep the exact URI strings saved in older trips (also used as media fingerprints).
 * Only the two published media roots have legacy aliases. AndroidX still checks the
 * canonical path against the narrow XML roots after translation.
 */
class TravelFileProvider : FileProvider() {
    private fun readable(uri: Uri): Uri {
        val parts = uri.pathSegments
        require(parts.size >= 2 && parts.none { it == "." || it == ".." || '/' in it || '\\' in it || '\u0000' in it })
        if (parts.first() != "app_files") return uri
        require(parts.size >= 3 && (parts[1] == "trip_media" || parts[1] == "finished_videos"))
        return uri.buildUpon().encodedPath("").apply {
            for (i in 1 until parts.size) appendPath(parts[i])
        }.build()
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r" && (Binder.getCallingUid() != Process.myUid() || uri.pathSegments.firstOrNull() == "app_files"))
            throw SecurityException("Private media is read-only")
        return checkNotNull(super.openFile(readable(uri), mode))
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor =
        super.query(readable(uri), projection, selection, selectionArgs, sortOrder)

    override fun getType(uri: Uri): String? = super.getType(readable(uri))

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw SecurityException("Private files must be deleted by the owning feature")
}
