package com.example.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "generated_videos")
data class VideoItem(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val prompt: String,
    val videoPath: String,
    val thumbnailPath: String,
    val durationSec: Int,
    val scenesJson: String,
    val createdAt: Long = System.currentTimeMillis()
)
