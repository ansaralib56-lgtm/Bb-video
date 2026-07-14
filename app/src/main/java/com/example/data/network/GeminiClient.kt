package com.example.data.network

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.data.model.Storyboard
import com.example.data.model.Scene
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

// --- Gemini API Request/Response Data Classes for Moshi ---

@JsonClass(generateAdapter = true)
data class GeminiRequest(
    val contents: List<GeminiContent>,
    val generationConfig: GeminiGenerationConfig? = null,
    val systemInstruction: GeminiContent? = null
)

@JsonClass(generateAdapter = true)
data class GeminiContent(
    val parts: List<GeminiPart>
)

@JsonClass(generateAdapter = true)
data class GeminiPart(
    val text: String? = null,
    val inlineData: GeminiInlineData? = null
)

@JsonClass(generateAdapter = true)
data class GeminiInlineData(
    val mimeType: String,
    val data: String
)

@JsonClass(generateAdapter = true)
data class GeminiGenerationConfig(
    val responseMimeType: String? = null,
    val responseModalities: List<String>? = null,
    val imageConfig: GeminiImageConfig? = null,
    val temperature: Float? = null
)

@JsonClass(generateAdapter = true)
data class GeminiImageConfig(
    val aspectRatio: String? = null,
    val imageSize: String? = null
)

@JsonClass(generateAdapter = true)
data class GeminiResponse(
    val candidates: List<GeminiCandidate>?
)

@JsonClass(generateAdapter = true)
data class GeminiCandidate(
    val content: GeminiContent?
)

// --- Retrofit API Service Interface ---

interface GeminiApiService {
    @POST("v1beta/models/{model}:generateContent")
    suspend fun generateContent(
        @Path("model") model: String,
        @Query("key") apiKey: String,
        @Body request: GeminiRequest
    ): GeminiResponse
}

// --- Network Client Implementation ---

object GeminiClient {
    private const val TAG = "GeminiClient"
    private const val BASE_URL = "https://generativelanguage.googleapis.com/"

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .addInterceptor(HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.HEADERS
        })
        .build()

    private val apiService: GeminiApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GeminiApiService::class.java)
    }

    /**
     * Checks if the API key is configured.
     */
    fun isApiKeyAvailable(): Boolean {
        val key = BuildConfig.GEMINI_API_KEY
        return key.isNotEmpty() && key != "MY_GEMINI_API_KEY"
    }

    /**
     * Step 1: Generate a structured video storyboard (3-4 scenes) based on user prompt.
     */
    suspend fun generateStoryboard(userPrompt: String): Storyboard? {
        if (!isApiKeyAvailable()) {
            Log.e(TAG, "API Key is missing!")
            return null
        }

        val apiKey = BuildConfig.GEMINI_API_KEY
        val systemInstruction = """
            You are an expert cinematic movie and short-form video script writer.
            Create a highly engaging storyboard split into exactly 3 or 4 scenes for a video based on the user's prompt.
            For each scene, provide:
            1. An imagePrompt: a descriptive prompt for an AI image generator. It MUST be descriptive, styling-specific (e.g. cinematic, 3D render, cyberpunk, soft lights), and visually beautiful.
            2. A narration: a short, catchy, engaging caption or quote (1-2 sentences) to be displayed as subtitles on screen and spoken as a voiceover.
            3. A durationSec: duration for this scene in seconds (usually 3 to 5 seconds).
            
            You MUST return ONLY valid JSON matching this schema:
            {
              "title": "A short, engaging title for the video",
              "genre": "Epic/Cinematic/Quote/Suspense",
              "scenes": [
                {
                  "sceneNumber": 1,
                  "imagePrompt": "Detailed artistic image generation prompt...",
                  "narration": "Captivating voiceover caption...",
                  "durationSec": 4
                }
              ]
            }
            Do not wrap the JSON in markdown formatting. Do not include any text other than the raw JSON.
        """.trimIndent()

        val requestBody = GeminiRequest(
            contents = listOf(
                GeminiContent(parts = listOf(GeminiPart(text = "Prompt: $userPrompt")))
            ),
            generationConfig = GeminiGenerationConfig(
                responseMimeType = "application/json",
                temperature = 0.7f
            ),
            systemInstruction = GeminiContent(parts = listOf(GeminiPart(text = systemInstruction)))
        )

        return try {
            val response = apiService.generateContent(
                model = "gemini-3.5-flash",
                apiKey = apiKey,
                request = requestBody
            )
            val jsonText = response.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
                ?: return null

            Log.d(TAG, "Raw Storyboard JSON: $jsonText")

            // Parse JSON cleanly, stripping codeblock markdown if model returned it despite instructions
            val sanitizedJson = sanitizeJson(jsonText)
            val adapter = moshi.adapter(Storyboard::class.java)
            adapter.fromJson(sanitizedJson)
        } catch (e: Exception) {
            Log.e(TAG, "Error generating storyboard: ", e)
            null
        }
    }

    /**
     * Step 2: Generate an artwork image for a scene using Gemini's image model.
     */
    suspend fun generateImage(imagePrompt: String, aspectRatio: String = "1:1"): Bitmap? {
        if (!isApiKeyAvailable()) {
            Log.e(TAG, "API Key is missing!")
            return null
        }

        val apiKey = BuildConfig.GEMINI_API_KEY
        val requestBody = GeminiRequest(
            contents = listOf(
                GeminiContent(parts = listOf(GeminiPart(text = "Generate a visually stunning, high-quality image of: $imagePrompt")))
            ),
            generationConfig = GeminiGenerationConfig(
                imageConfig = GeminiImageConfig(
                    aspectRatio = aspectRatio,
                    imageSize = "1K"
                ),
                responseModalities = listOf("TEXT", "IMAGE")
            )
        )

        return try {
            // Using gemini-2.5-flash-image for standard, robust on-device image generation
            val response = apiService.generateContent(
                model = "gemini-2.5-flash-image",
                apiKey = apiKey,
                request = requestBody
            )

            val part = response.candidates?.firstOrNull()?.content?.parts?.firstOrNull { it.inlineData != null }
            val inlineData = part?.inlineData

            if (inlineData != null) {
                val imageBytes = Base64.decode(inlineData.data, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
            } else {
                Log.e(TAG, "No image data found in response parts.")
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error generating image: ", e)
            null
        }
    }

    /**
     * Sanitizes response strings by removing markdown code block ticks.
     */
    private fun sanitizeJson(raw: String): String {
        var clean = raw.trim()
        if (clean.startsWith("```json")) {
            clean = clean.removePrefix("```json")
        } else if (clean.startsWith("```")) {
            clean = clean.removePrefix("```")
        }
        if (clean.endsWith("```")) {
            clean = clean.removeSuffix("```")
        }
        return clean.trim()
    }
}
