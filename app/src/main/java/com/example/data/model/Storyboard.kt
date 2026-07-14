package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class Storyboard(
    @Json(name = "title") val title: String,
    @Json(name = "genre") val genre: String,
    @Json(name = "scenes") val scenes: List<Scene>
)

@JsonClass(generateAdapter = true)
data class Scene(
    @Json(name = "sceneNumber") val sceneNumber: Int,
    @Json(name = "imagePrompt") val imagePrompt: String,
    @Json(name = "narration") val narration: String,
    @Json(name = "durationSec") val durationSec: Int = 4,
    @Json(name = "localImagePath") val localImagePath: String? = null,
    @Json(name = "localAudioPath") val localAudioPath: String? = null
)
