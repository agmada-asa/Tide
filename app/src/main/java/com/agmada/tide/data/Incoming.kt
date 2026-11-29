package com.agmada.tide.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap

/**
 * Audio files opened in Tide from a file manager, or shared to it from another app.
 *
 * A file Android already knows about (anything in Downloads, Music and so on) plays from the library,
 * with its fixed-up tags and art. One that lives inside another app is copied into `Music/Tide/`,
 * so it stays playable and can go in playlists like any other song.
 */
object Incoming {
    /** Where shared files from other apps are saved. */
    const val FOLDER = "Music/Tide/"

    sealed interface Found {
        /** Already in the library. */
        data class Song(val song: com.agmada.tide.data.Song) : Found
        /** On the phone, but left out of the library: a short clip, or in a hidden folder. */
        data object LeftOut : Found
        /** Not on shared storage; copy it in to keep it. */
        data class Outside(val uri: Uri, val name: String, val mime: String) : Found
        data object Unreadable : Found
    }

    /** The audio files an intent carries: a file manager's "Open with", or a share of one or more files. */
    fun uris(intent: Intent): List<Uri> {
        if (intent.type?.startsWith("text/") == true) return emptyList()
        return when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(stream(intent)).ifEmpty { clip(intent) }
            Intent.ACTION_SEND_MULTIPLE -> streams(intent).ifEmpty { clip(intent) }
            else -> emptyList()
        }.distinct()
    }

    @Suppress("DEPRECATION")
    private fun stream(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun streams(intent: Intent): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()

    private fun clip(intent: Intent): List<Uri> = intent.clipData?.let { c -> (0 until c.itemCount).mapNotNull { c.getItemAt(it).uri } }.orEmpty()

    /** Works out whether [uri] is a song Tide already has. Call off the main thread. */
    fun find(context: Context, uri: Uri, library: Library): Found = runCatching {
        val resolver = context.contentResolver
        var name: String? = null
        var size: Long? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 && !c.isNull(it) }?.let { name = c.getString(it) }
                c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { size = c.getLong(it) }
            }
        }
        if (uri.scheme == "file") uri.path?.let { java.io.File(it) }?.let { f -> name = name ?: f.name; size = size ?: f.length().takeIf { it > 0 } }
        val fileName = (name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Shared audio").replace('/', '_')

        val id = idIn(context, uri) ?: matchByName(context, fileName, size)
        when {
            id == null -> Found.Outside(uri, fileName, mimeOf(context, uri, fileName))
            else -> library.byId[id]?.let { Found.Song(it) } ?: Found.LeftOut
        }
    }.getOrElse { Found.Unreadable }

    /** The MediaStore id some URIs carry: MediaStore's own, and the Downloads and Audio document providers'. */
    private fun idIn(context: Context, uri: Uri): Long? {
        val candidate = when (uri.authority) {
            MediaStore.AUTHORITY -> uri.lastPathSegment?.toLongOrNull()
            "com.android.providers.media.documents", "com.android.providers.downloads.documents" ->
                runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                    ?.takeIf { it.startsWith("audio:") || it.startsWith("msf:") }?.substringAfter(':')?.toLongOrNull()
            else -> null
        } ?: return null
        return candidate.takeIf { isAudio(context, it) }
    }

    private fun isAudio(context: Context, id: Long): Boolean =
        context.contentResolver.query(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id), arrayOf(MediaStore.Audio.Media._ID), null, null, null)
            ?.use { it.count > 0 } == true

    /** A file on the phone with the same name and size, wherever it's opened from. Without a size, only an unambiguous name. */
    private fun matchByName(context: Context, name: String, size: Long?): Long? {
        val (selection, args) = if (size != null && size > 0) {
            "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.SIZE} = ?" to arrayOf(name, size.toString())
        } else {
            "${MediaStore.Audio.Media.DISPLAY_NAME} = ?" to arrayOf(name)
        }
        context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID), selection, args, null)?.use { c ->
            if (size == null && c.count != 1) return null
            if (c.moveToFirst()) return c.getLong(0)
        }
        return null
    }

    private fun mimeOf(context: Context, uri: Uri, name: String): String {
        val given = context.contentResolver.getType(uri)
        if (given != null && (given.startsWith("audio/") || given == "application/ogg")) return given
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.takeIf { it.startsWith("audio/") || it == "application/ogg" } ?: "audio/mpeg"
    }

    /** Copies a file from another app into [FOLDER] and returns its MediaStore id. Call off the main thread. */
    fun copyIn(context: Context, file: Found.Outside): Long? {
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val target = runCatching {
            resolver.insert(collection, ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Audio.Media.MIME_TYPE, file.mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, FOLDER)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            })
        }.getOrNull() ?: return null
        return runCatching {
            val input = resolver.openInputStream(file.uri) ?: error("unreadable")
            input.use { inp -> resolver.openOutputStream(target)!!.use { out -> inp.copyTo(out) } }
            resolver.update(target, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            ContentUris.parseId(target)
        }.getOrElse {
            runCatching { resolver.delete(target, null, null) }
            null
        }
    }
}
