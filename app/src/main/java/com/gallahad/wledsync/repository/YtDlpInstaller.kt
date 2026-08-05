package com.gallahad.wledsync.repository

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream

object YtDlpInstaller {
    private const val TAG = "YtDlpInstaller"
    private const val BINARY_NAME = "yt-dlp"

    fun getBinaryFile(context: Context): File {
        return File(context.filesDir, BINARY_NAME)
    }

    fun ensureBinaryInstalled(context: Context): File {
        val binaryFile = getBinaryFile(context)
        if (!binaryFile.exists() || binaryFile.length() == 0L) {
            try {
                context.assets.open("bin/$BINARY_NAME").use { input ->
                    FileOutputStream(binaryFile).use { output ->
                        input.copyTo(output)
                    }
                }
                val success = binaryFile.setExecutable(true, true)
                if (!success) {
                    Log.e(TAG, "Failed to set executable permission on yt-dlp binary.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error installing yt-dlp binary: ${e.message}", e)
            }
        }
        return binaryFile
    }
}