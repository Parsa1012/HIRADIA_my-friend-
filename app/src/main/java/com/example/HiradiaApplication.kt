package com.example

import android.app.Application
import android.util.Log
import com.google.firebase.FirebaseApp

private const val TAG = "HiradiaApplication"

class HiradiaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            if (FirebaseApp.getApps(this).isEmpty()) {
                val app = FirebaseApp.initializeApp(this)
                if (app == null) {
                    Log.w(TAG, "FirebaseApp default config unavailable; running with direct API Key Pool mode.")
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Safe FirebaseApp initialization skipped: ${t.message}")
        }
    }
}
