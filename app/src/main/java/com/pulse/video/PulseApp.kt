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
        db = Room.databaseBuilder(this, AppDatabase::class.java, "pulse_player.db")
            .fallbackToDestructiveMigration()
            .build()
    }

    companion object {
        fun db(context: Context): AppDatabase = (context.applicationContext as PulseApp).db
    }
}
