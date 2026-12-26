package com.pulse.video

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.pulse.video.data.db.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class PulseApp : Application() {
    lateinit var db: AppDatabase
        private set

    val appScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        db = Room.databaseBuilder(this, AppDatabase::class.java, "pulse_player.db")
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .fallbackToDestructiveMigration()
            .build()
    }

    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { saveCrashLog(e) }
            previous?.uncaughtException(t, e)
        }
    }

    private fun saveCrashLog(e: Throwable) {
        val text = android.util.Log.getStackTraceString(e)
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "nightfire_crash.txt")
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
                }
                contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.let { uri ->
                    contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                }
            } else {
                val dir = getExternalFilesDir(null) ?: filesDir
                java.io.File(dir, "nightfire_crash.txt").writeText(text)
            }
        }
    }

    companion object {
        fun db(context: Context): AppDatabase = (context.applicationContext as PulseApp).db
    }
}
