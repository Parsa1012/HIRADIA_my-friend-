package com.example

import android.app.Application
import android.util.Log
import com.example.ai.AnalysisCheckpointStore
import com.example.ai.GeminiRestClient
import com.example.ai.ScientificAiEngine
import com.example.ai.WebImageFetcher
import com.example.data.HiradiaDatabase
import com.example.data.HiradiaRepository
import com.example.processing.DocumentProcessor
import com.example.security.ApiKeyPoolManager
import com.example.service.AnalysisCoordinator
import com.google.firebase.FirebaseApp

private const val TAG = "HiradiaApplication"

class HiradiaApplication : Application() {

    val database by lazy { HiradiaDatabase.getInstance(this) }
    val repository by lazy { HiradiaRepository(this, database.hiradiaDao()) }
    val documentProcessor by lazy { DocumentProcessor(this) }
    val apiKeyPool by lazy { ApiKeyPoolManager(this) }
    val restClient by lazy { GeminiRestClient() }
    val checkpointStore by lazy { AnalysisCheckpointStore(this) }
    val webImageFetcher by lazy { WebImageFetcher(this) }
    val aiEngine by lazy { ScientificAiEngine(this, documentProcessor, apiKeyPool, restClient, webImageFetcher) }
    val analysisCoordinator by lazy { AnalysisCoordinator() }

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
