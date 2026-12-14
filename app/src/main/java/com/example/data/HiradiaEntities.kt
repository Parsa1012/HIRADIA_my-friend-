package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val title: String,
    val discipline: String,
    val sectionCount: Int,
    val documentCount: Int,
    val updatedAt: Long,
    val payloadJson: String
)

@Entity(tableName = "export_records")
data class ExportRecordEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val projectTitle: String,
    val formatLabel: String,
    val mimeType: String,
    val filePath: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val originalSizeBytes: Long = fileSizeBytes,
    val compressionSavedPercent: Int = 0,
    val createdAt: Long
)
