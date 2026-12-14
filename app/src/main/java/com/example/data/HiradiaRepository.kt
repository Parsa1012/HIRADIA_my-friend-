package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.localization.UiLanguage
import com.example.model.ExportRecord
import com.example.model.HiradiaProject
import com.example.model.ProjectJsonCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.hiradiaPrefs by preferencesDataStore(name = "hiradia_prefs")

class HiradiaRepository(
    private val context: Context,
    private val dao: HiradiaDao
) {
    private object Keys {
        val UI_LANGUAGE = stringPreferencesKey("ui_language")
        val DARK_MODE = booleanPreferencesKey("dark_mode")
    }

    val uiLanguage: Flow<UiLanguage> = context.hiradiaPrefs.data.map { prefs ->
        val code = prefs[Keys.UI_LANGUAGE] ?: UiLanguage.FA.code
        if (code == UiLanguage.EN.code) UiLanguage.EN else UiLanguage.FA
    }

    val darkMode: Flow<Boolean> = context.hiradiaPrefs.data.map { prefs ->
        prefs[Keys.DARK_MODE] ?: false
    }

    suspend fun setUiLanguage(language: UiLanguage) {
        context.hiradiaPrefs.edit { prefs ->
            prefs[Keys.UI_LANGUAGE] = language.code
        }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.hiradiaPrefs.edit { prefs ->
            prefs[Keys.DARK_MODE] = enabled
        }
    }

    val recentProjects: Flow<List<HiradiaProject>> = dao.observeProjects().map { list ->
        list.mapNotNull { entity ->
            runCatching { ProjectJsonCodec.decodeProject(entity.payloadJson) }.getOrNull()
        }
    }

    val exportHistory: Flow<List<ExportRecord>> = dao.observeExports().map { list ->
        list.map { e ->
            ExportRecord(
                id = e.id,
                projectId = e.projectId,
                projectTitle = e.projectTitle,
                formatLabel = e.formatLabel,
                mimeType = e.mimeType,
                filePath = e.filePath,
                fileName = e.fileName,
                fileSizeBytes = e.fileSizeBytes,
                originalSizeBytes = e.originalSizeBytes,
                compressionSavedPercent = e.compressionSavedPercent,
                createdAt = e.createdAt
            )
        }
    }

    suspend fun saveProject(project: HiradiaProject) {
        val updated = project.copy(updatedAt = System.currentTimeMillis())
        val json = ProjectJsonCodec.encodeProject(updated)
        dao.upsertProject(
            ProjectEntity(
                id = updated.id,
                title = updated.title,
                discipline = updated.outline?.detectedDiscipline.orEmpty(),
                sectionCount = updated.sections.size,
                documentCount = updated.documents.size,
                updatedAt = updated.updatedAt,
                payloadJson = json
            )
        )
    }

    suspend fun loadProject(id: String): HiradiaProject? {
        val entity = dao.getProjectById(id) ?: return null
        return runCatching { ProjectJsonCodec.decodeProject(entity.payloadJson) }.getOrNull()
    }

    suspend fun deleteProject(id: String) {
        dao.deleteProjectById(id)
    }

    suspend fun saveExportRecord(record: ExportRecord) {
        dao.insertExport(
            ExportRecordEntity(
                id = record.id,
                projectId = record.projectId,
                projectTitle = record.projectTitle,
                formatLabel = record.formatLabel,
                mimeType = record.mimeType,
                filePath = record.filePath,
                fileName = record.fileName,
                fileSizeBytes = record.fileSizeBytes,
                originalSizeBytes = record.originalSizeBytes,
                compressionSavedPercent = record.compressionSavedPercent,
                createdAt = record.createdAt
            )
        )
    }

    suspend fun deleteExportRecord(id: String) {
        dao.deleteExportById(id)
    }
}
