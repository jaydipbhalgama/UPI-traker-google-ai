package com.example.upitracker.util

import android.content.Context
import android.net.Uri
import com.example.upitracker.data.backup.BackupRestoreRepository
import com.example.upitracker.data.backup.InvalidBackupFormatException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

object BackupFileStorage {

    suspend fun writeBytesToUri(
        context: Context,
        uri: Uri,
        bytes: ByteArray
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val outputStream = context.contentResolver.openOutputStream(uri, "wt")
                ?: return@withContext Result.failure(IOException("Could not open backup destination"))
            outputStream.use { os ->
                os.write(bytes)
                os.flush()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun readBytesFromUri(
        context: Context,
        uri: Uri,
        maxBytes: Int = BackupRestoreRepository.MAX_BACKUP_BYTES
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IOException("Could not open selected backup file"))
            inputStream.use { input ->
                val buffer = ByteArray(8192)
                val out = ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > maxBytes) {
                        return@withContext Result.failure(
                            InvalidBackupFormatException("Selected file is too large to be a UPI Tracker backup")
                        )
                    }
                    out.write(buffer, 0, read)
                }
                Result.success(out.toByteArray())
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
