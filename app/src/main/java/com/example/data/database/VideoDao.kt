package com.example.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoDao {
    @Query("SELECT * FROM generated_videos ORDER BY createdAt DESC")
    fun getAllVideos(): Flow<List<VideoItem>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVideo(video: VideoItem): Long

    @Query("DELETE FROM generated_videos WHERE id = :id")
    suspend fun deleteVideoById(id: Int)

    @Query("SELECT * FROM generated_videos WHERE id = :id LIMIT 1")
    suspend fun getVideoById(id: Int): VideoItem?
}
