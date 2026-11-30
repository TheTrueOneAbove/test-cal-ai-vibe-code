package app.shard.data

import android.app.DownloadManager
import android.content.Context
import android.os.Build
import android.os.Environment
import androidx.core.net.toUri

/** Hands file downloads to the system DownloadManager, which shows progress in the notification shade. */
class Downloader(private val context: Context, private val userAgent: String) {

    /** Returns the folder the file is saved to, or null if the download could not be started. */
    fun download(file: VersionFileInfo, projectTitle: String): String? = runCatching {
        val url = file.url ?: return null
        val manager = context.getSystemService(DownloadManager::class.java) ?: return null
        val request = DownloadManager.Request(url.toUri())
            .setTitle(file.filename)
            .setDescription(projectTitle)
            .setMimeType(mimeTypeFor(file.filename))
            .addRequestHeader("User-Agent", userAgent)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        val folder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Public Downloads/Shard needs no storage permission on Android 10+.
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$FOLDER/${file.filename}")
            "Downloads/$FOLDER"
        } else {
            request.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, file.filename)
            "app storage"
        }
        manager.enqueue(request)
        folder
    }.getOrNull()

    private fun mimeTypeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "jar" -> "application/java-archive"
        "zip" -> "application/zip"
        "mrpack" -> "application/x-modrinth-modpack+zip"
        else -> "application/octet-stream"
    }

    private companion object {
        const val FOLDER = "Shard"
    }
}
