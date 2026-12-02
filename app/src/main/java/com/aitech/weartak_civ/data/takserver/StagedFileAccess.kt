package com.aitech.weartak_civ.data.takserver

import android.system.ErrnoException
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.FileSystemException
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes

internal object StagedFileAccess {
    sealed class Result {
        object RegularFile : Result()
        object NotRegularFile : Result()
        data class Missing(val error: NoSuchFileException) : Result()
        data class Failed(val error: Exception) : Result()
    }

    fun probe(file: File): Result = try {
        if (Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).isRegularFile) {
            Result.RegularFile
        } else {
            Result.NotRegularFile
        }
    } catch (error: NoSuchFileException) {
        Result.Missing(error)
    } catch (error: IOException) {
        Result.Failed(error)
    } catch (error: SecurityException) {
        Result.Failed(error)
    }

    fun describeError(error: Throwable): String {
        var cause: Throwable? = error
        var errno: Int? = null
        while (cause != null && errno == null) {
            errno = (cause as? ErrnoException)?.errno
            cause = cause.cause
        }
        val reason = (error as? FileSystemException)?.reason
        return buildString {
            append(error.javaClass.simpleName)
            errno?.let { append(" errno=$it") }
            reason?.let { append(": $it") }
        }
    }

    fun describeDirectory(directory: File): String {
        val absolute = directory.toPath().toAbsolutePath().normalize()
        return try {
            "$absolute (canonical=${absolute.toFile().canonicalPath})"
        } catch (error: IOException) {
            "$absolute (canonical unavailable: ${describeError(error)})"
        } catch (error: SecurityException) {
            "$absolute (canonical unavailable: ${describeError(error)})"
        }
    }
}
