package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.database.VideoDatabase
import com.example.data.database.VideoItem
import com.example.data.database.VideoRepository
import com.example.data.model.Scene
import com.example.data.model.Storyboard
import com.example.data.network.GeminiClient
import com.example.video.AudioSynthesizer
import com.example.video.VideoEncoder
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

sealed interface GenerationState {
    object Idle : GenerationState
    object CheckingApiKey : GenerationState
    object ApiKeyMissing : GenerationState
    object GeneratingStoryboard : GenerationState
    data class GeneratingImages(val currentScene: Int, val totalScenes: Int) : GenerationState
    data class SynthesizingAudio(val progress: Float) : GenerationState
    data class CompilingVideo(val progress: Float) : GenerationState
    data class Success(val video: VideoItem) : GenerationState
    data class Error(val message: String) : GenerationState
}

class VideoViewModel(application: Application) : AndroidViewModel(application) {
    private val TAG = "VideoViewModel"
    private val context = application.applicationContext

    private val database = VideoDatabase.getDatabase(context)
    private val repository = VideoRepository(database.videoDao())

    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()

    // Expose all generated videos reactive Flow from Room
    val videoHistory: StateFlow<List<VideoItem>> = repository.allVideos
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _generationState = MutableStateFlow<GenerationState>(GenerationState.Idle)
    val generationState: StateFlow<GenerationState> = _generationState.asStateFlow()

    private val _currentGeneratingStoryboard = MutableStateFlow<Storyboard?>(null)
    val currentGeneratingStoryboard: StateFlow<Storyboard?> = _currentGeneratingStoryboard.asStateFlow()

    init {
        checkApiKey()
    }

    fun checkApiKey() {
        viewModelScope.launch {
            _generationState.value = GenerationState.CheckingApiKey
            if (GeminiClient.isApiKeyAvailable()) {
                _generationState.value = GenerationState.Idle
            } else {
                _generationState.value = GenerationState.ApiKeyMissing
            }
        }
    }

    /**
     * Complete sequential pipeline for compiling AI videos on-device.
     */
    fun generateVideo(prompt: String) {
        viewModelScope.launch {
            if (!GeminiClient.isApiKeyAvailable()) {
                _generationState.value = GenerationState.ApiKeyMissing
                return@launch
            }

            try {
                // Step 1: Storyboard & Script Generation
                _generationState.value = GenerationState.GeneratingStoryboard
                Log.d(TAG, "Step 1: Generating Storyboard for: $prompt")
                
                val storyboard = GeminiClient.generateStoryboard(prompt)
                if (storyboard == null || storyboard.scenes.isEmpty()) {
                    _generationState.value = GenerationState.Error("AI could not formulate a storyboard script. Try a simpler prompt.")
                    return@launch
                }
                
                _currentGeneratingStoryboard.value = storyboard
                Log.d(TAG, "Storyboard generated: ${storyboard.title} with ${storyboard.scenes.size} scenes.")

                // Step 2: Image Art Assets Generation
                val totalScenes = storyboard.scenes.size
                val updatedScenes = ArrayList<Scene>()

                for (i in storyboard.scenes.indices) {
                    _generationState.value = GenerationState.GeneratingImages(currentScene = i + 1, totalScenes = totalScenes)
                    val scene = storyboard.scenes[i]
                    Log.d(TAG, "Step 2: Generating image for Scene ${i+1}: ${scene.imagePrompt}")

                    val bitmap = GeminiClient.generateImage(scene.imagePrompt)
                    var localPath: String? = null
                    
                    if (bitmap != null) {
                        try {
                            val file = File(context.filesDir, "scene_art_${System.currentTimeMillis()}_$i.jpg")
                            FileOutputStream(file).use { out ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                            }
                            localPath = file.absolutePath
                            Log.d(TAG, "Saved generated image to: $localPath")
                        } catch (e: Exception) {
                            Log.e(TAG, "Error saving bitmap for scene $i", e)
                        }
                    } else {
                        Log.w(TAG, "Image generation failed for scene $i. Will fallback to dynamic gradient graphic.")
                    }

                    updatedScenes.add(scene.copy(localImagePath = localPath))
                }

                // Step 3: Synthesis of AI Voiceover using On-Device TTS
                _generationState.value = GenerationState.SynthesizingAudio(0.0f)
                Log.d(TAG, "Step 3: Synthesizing voiceover narrations.")
                
                val masterAudioPath = AudioSynthesizer.synthesizeVoiceover(context, updatedScenes) { progress ->
                    _generationState.value = GenerationState.SynthesizingAudio(progress)
                }

                if (masterAudioPath == null) {
                    Log.w(TAG, "Voiceover synthesis failed. Proceeding with silent/music-only video.")
                } else {
                    Log.d(TAG, "Compiled voiceover track file: $masterAudioPath")
                }

                // Step 4: Frame rendering and Video Encoding to MP4
                _generationState.value = GenerationState.CompilingVideo(0.0f)
                Log.d(TAG, "Step 4: Compiling hardware-accelerated video.")
                
                val videoOutputFile = File(context.filesDir, "VlogAI_${System.currentTimeMillis()}.mp4")
                
                val compileSuccess = VideoEncoder.compileVideo(
                    context = context,
                    scenes = updatedScenes,
                    outputPath = videoOutputFile.absolutePath,
                    audioPath = masterAudioPath
                ) { progress ->
                    _generationState.value = GenerationState.CompilingVideo(progress)
                }

                if (!compileSuccess || !videoOutputFile.exists()) {
                    _generationState.value = GenerationState.Error("MediaCodec failed to encode the video. Try again.")
                    return@launch
                }

                // Step 5: Save compiled item metadata to history database
                val durationSec = updatedScenes.sumOf { it.durationSec }
                val scenesType = Types.newParameterizedType(List::class.java, Scene::class.java)
                val scenesJson = moshi.adapter<List<Scene>>(scenesType).toJson(updatedScenes)

                val videoItem = VideoItem(
                    title = storyboard.title,
                    prompt = prompt,
                    videoPath = videoOutputFile.absolutePath,
                    thumbnailPath = updatedScenes.firstOrNull { it.localImagePath != null }?.localImagePath ?: "",
                    durationSec = durationSec,
                    scenesJson = scenesJson
                )

                val id = repository.insertVideo(videoItem)
                val savedVideo = videoItem.copy(id = id.toInt())

                Log.d(TAG, "AI Video Compilation complete. Saved with database id: $id")
                _generationState.value = GenerationState.Success(savedVideo)

                // Clean up master audio file to save device cache space
                if (masterAudioPath != null) {
                    try { File(masterAudioPath).delete() } catch (e: Exception) {}
                }

            } catch (e: Exception) {
                Log.e(TAG, "An exception occurred in the generation pipeline: ", e)
                _generationState.value = GenerationState.Error("An error occurred during video generation: ${e.localizedMessage}")
            }
        }
    }

    /**
     * Reset generation pipeline state back to idle.
     */
    fun resetState() {
        _generationState.value = GenerationState.Idle
        _currentGeneratingStoryboard.value = null
    }

    /**
     * Delete a video record and its associated physical files from memory storage.
     */
    fun deleteVideo(video: VideoItem) {
        viewModelScope.launch {
            try {
                // Delete main MP4 video file
                val vFile = File(video.videoPath)
                if (vFile.exists()) vFile.delete()

                // Delete local scene images saved for this story
                val scenesType = Types.newParameterizedType(List::class.java, Scene::class.java)
                val scenesAdapter = moshi.adapter<List<Scene>>(scenesType)
                val scenesList = scenesAdapter.fromJson(video.scenesJson)
                scenesList?.forEach { scene ->
                    if (scene.localImagePath != null) {
                        val imgFile = File(scene.localImagePath)
                        if (imgFile.exists()) imgFile.delete()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error cleaning up physical video assets", e)
            }

            // Remove database entry
            repository.deleteVideoById(video.id)
            Log.d(TAG, "Video item deleted from local database history: ${video.id}")
        }
    }
}
