package com.sheroz.flowmobile

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Serves ONLY the joined film files FlowMobile itself created, so
 * Share / Open work without a storage permission and without
 * androidx FileProvider (zero dependencies).
 *
 * Not exported: other apps can read a film only when FlowMobile hands
 * them a URI with FLAG_GRANT_READ_URI_PERMISSION (share/open intents).
 * Two roots are servable, nothing else:
 *  - filesDir/joined/            (the joined film before gallery save)
 *  - externalFilesDir/Movies/FlowMobile/  (API 26–28 gallery fallback)
 * Path traversal is rejected by canonical-path checks.
 */
class JoinedFilmProvider : ContentProvider() {

    companion object {
        const val AUTHORITY = "com.sheroz.flowmobile.filmprovider"

        /** content://…/joined/<name> or content://…/movies/<name> */
        fun uriFor(context: Context, file: File): Uri {
            val joinedDir = File(context.filesDir, "joined").canonicalFile
            val moviesDir = File(context.getExternalFilesDir(
                Environment.DIRECTORY_MOVIES), "FlowMobile").canonicalFile
            val parent = file.canonicalFile.parentFile
            val root = when (parent) {
                joinedDir -> "joined"
                moviesDir -> "movies"
                else -> throw IllegalArgumentException(
                    "Refusing to share a file outside FlowMobile's film folders")
            }
            return Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(root)
                .appendPath(file.name)
                .build()
        }
    }

    override fun onCreate(): Boolean = true

    private fun resolve(uri: Uri): File {
        val ctx = context ?: throw FileNotFoundException("No context")
        val segments = uri.pathSegments
        if (segments.size != 2) throw FileNotFoundException("Bad film URI")
        val dir = when (segments[0]) {
            "joined" -> File(ctx.filesDir, "joined")
            "movies" -> File(ctx.getExternalFilesDir(
                Environment.DIRECTORY_MOVIES), "FlowMobile")
            else -> throw FileNotFoundException("Unknown film folder")
        }
        val name = segments[1]
        if (name.isBlank() || name.contains('/') || name.contains('\\') ||
            name == "." || name == ".." || !name.endsWith(".mp4")) {
            throw FileNotFoundException("Bad film name")
        }
        val file = File(dir, name).canonicalFile
        if (file.parentFile != dir.canonicalFile || !file.isFile) {
            throw FileNotFoundException("Film not found")
        }
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read-only")
        return ParcelFileDescriptor.open(
            resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = Joiner.MIME_MP4

    override fun query(
        uri: Uri, projection: Array<out String>?,
        selection: String?, selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val file = resolve(uri)
        val columns = projection?.toList()
            ?: listOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(columns.toTypedArray())
        cursor.addRow(columns.map { column ->
            when (column) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        }.toTypedArray())
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("Read-only film provider")

    override fun update(
        uri: Uri, values: ContentValues?,
        selection: String?, selectionArgs: Array<out String>?
    ): Int = throw UnsupportedOperationException("Read-only film provider")

    override fun delete(
        uri: Uri, selection: String?, selectionArgs: Array<out String>?
    ): Int = throw UnsupportedOperationException("Read-only film provider")
}
