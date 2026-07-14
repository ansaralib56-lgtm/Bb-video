package com.example.data.database

import kotlinx.coroutines.flow.Flow

class VideoRepository(private val videoDao: VideoDao) {
    val allVideos: Flow<List<VideoItem>> = videoDao.getAllVideos()

    suspend fun insertVideo(video: VideoItem): Long {
        return videoDao.insertVideo(video)
    }

    suspend fun deleteVideoById(id: Int) {
        videoDao.deleteVideoById(id)
    }

    suspend fun getVideoById(id: Int): VideoItem? {
        return videoDao.getVideoById(id)
    }
}
