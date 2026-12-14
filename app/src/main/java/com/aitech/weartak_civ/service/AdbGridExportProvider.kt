package com.aitech.weartak_civ.service

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import com.aitech.weartak_civ.presentation.HOME_SHORTCUT_PREFERENCES
import com.aitech.weartak_civ.presentation.HomeShortcutPreferences
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID

class AdbGridExportProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = requireNotNull(context)
        val token = uri.getQueryParameter("token")
        val validToken = try {
            token != null && UUID.fromString(token).toString() == token
        } catch (_: IllegalArgumentException) {
            false
        }
        if (Binder.getCallingUid() != Process.SHELL_UID || mode != "r" ||
            uri.authority != "${context.packageName}.adb-grid" || uri.path != "/grid" ||
            !validToken || uri.encodedQuery != "token=$token" || uri.fragment != null
        ) throw FileNotFoundException("Grid export unavailable")

        val grant = AdbTestControls.consumeGridExport(context, requireNotNull(token))
            ?: throw FileNotFoundException("Grid export unavailable")
        val bytes = HomeShortcutPreferences(context.getSharedPreferences(HOME_SHORTCUT_PREFERENCES, Context.MODE_PRIVATE))
            .exportGrid(devGrid = true)
        if (!AdbTestControls.isActive(context, grant)) throw FileNotFoundException("Grid export unavailable")
        val pipe = ParcelFileDescriptor.createReliablePipe()
        try {
            val fd = pipe[1].fileDescriptor
            Os.fcntlInt(fd, OsConstants.F_SETFL, Os.fcntlInt(fd, OsConstants.F_GETFL, 0) or OsConstants.O_NONBLOCK)
        } catch (error: ErrnoException) {
            pipe[0].close()
            pipe[1].close()
            Log.e(AdbTestControlReceiver.TAG, "grid_export_pipe_setup_failed")
            throw FileNotFoundException("Grid export unavailable")
        }
        Thread {
            var complete = false
            try {
                var offset = 0
                while (offset < bytes.size) {
                    val position = offset
                    val written = AdbTestControls.whileActive(context, grant) {
                        try {
                            Os.write(pipe[1].fileDescriptor, bytes, position, minOf(1024, bytes.size - position))
                        } catch (error: ErrnoException) {
                            if (error.errno == OsConstants.EAGAIN) 0 else throw error
                        }
                    } ?: break
                    if (written == 0) Thread.sleep(10) else offset += written
                }
                complete = offset == bytes.size
            } catch (error: Exception) {
                if (error is InterruptedException) Thread.currentThread().interrupt()
                Log.w(AdbTestControlReceiver.TAG, "grid_export_pipe_failed type=${error.javaClass.simpleName}")
            } finally {
                try {
                    if (complete) pipe[1].close() else pipe[1].closeWithError("Grid export interrupted")
                } catch (error: IOException) {
                    Log.w(AdbTestControlReceiver.TAG, "grid_export_pipe_close_failed")
                }
            }
        }.start()
        return pipe[0]
    }

    override fun getType(uri: Uri): String? = null
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor = throw UnsupportedOperationException()
    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
}
