package com.example.video

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.data.model.Scene
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.resume

object AudioSynthesizer {
    private const val TAG = "AudioSynthesizer"

    /**
     * Integrates TextToSpeech to synthesize individual scene narrations and merges them
     * into a master PCM audio track synced precisely with the video scenes.
     */
    suspend fun synthesizeVoiceover(
        context: Context,
        scenes: List<Scene>,
        onProgress: (Float) -> Unit
    ): String? {
        Log.d(TAG, "Initializing TextToSpeech Voiceover Generation...")
        
        var tts: TextToSpeech? = null
        try {
            // Step 1: Initialize TTS
            tts = suspendCancellableCoroutine { continuation ->
                var localTts: TextToSpeech? = null
                localTts = TextToSpeech(context) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        localTts?.language = Locale.US
                        continuation.resume(localTts)
                    } else {
                        Log.e(TAG, "Failed to initialize TextToSpeech Engine.")
                        continuation.resume(null)
                    }
                }
            }

            if (tts == null) return null

            val tempFiles = ArrayList<File>()
            val totalScenes = scenes.size

            // Step 2: Synthesize each scene's narration to a WAV file
            for (i in scenes.indices) {
                onProgress(0.1f + 0.3f * (i.toFloat() / totalScenes.toFloat()))
                val scene = scenes[i]
                val text = scene.narration
                
                val tempFile = File(context.cacheDir, "scene_speech_$i.wav")
                if (tempFile.exists()) tempFile.delete()

                val success = suspendCancellableCoroutine<Boolean> { continuation ->
                    val utteranceId = "scene_utterance_$i"
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        
                        override fun onDone(id: String?) {
                            if (id == utteranceId) {
                                Log.d(TAG, "Completed TTS synthesis for scene $i")
                                continuation.resume(true)
                            }
                        }

                        override fun onError(id: String?) {
                            if (id == utteranceId) {
                                Log.e(TAG, "Error in TTS synthesis for scene $i")
                                continuation.resume(false)
                            }
                        }
                    })

                    val params = Bundle().apply {
                        putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
                    }
                    val result = tts.synthesizeToFile(text, params, tempFile, utteranceId)
                    if (result == TextToSpeech.ERROR) {
                        Log.e(TAG, "TTS synthesizeToFile call failed instantly.")
                        continuation.resume(false)
                    }
                }

                if (success && tempFile.exists() && tempFile.length() > 44) {
                    tempFiles.add(tempFile)
                } else {
                    Log.e(TAG, "Failed scene synthesis, creating fallback short silent wave for scene $i")
                    val fallbackFile = createSilentWav(context, i, scene.durationSec)
                    if (fallbackFile != null) tempFiles.add(fallbackFile)
                }
            }

            onProgress(0.45f)

            // Step 3: Concat and pad raw PCM bytes to match scene duration exactly
            if (tempFiles.isEmpty()) {
                Log.e(TAG, "No audio files generated.")
                return null
            }

            val masterFile = File(context.cacheDir, "master_voiceover.wav")
            if (masterFile.exists()) masterFile.delete()

            // Read WAV header details from the first file
            val wavInfo = readWavHeader(tempFiles[0])
            Log.d(TAG, "Detected TTS wav parameters: sampleRate=${wavInfo.sampleRate}, channels=${wavInfo.channels}, bitsPerSample=${wavInfo.bitsPerSample}")

            FileOutputStream(masterFile).use { outputStream ->
                // Write standard WAV header (44 bytes placeholder)
                val header = ByteArray(44)
                outputStream.write(header)

                var totalDataBytes = 0

                for (i in scenes.indices) {
                    val sceneFile = tempFiles[i]
                    val durationSec = scenes[i].durationSec
                    
                    val bytesPerSecond = wavInfo.sampleRate * wavInfo.channels * (wavInfo.bitsPerSample / 8)
                    val targetSceneBytes = durationSec * bytesPerSecond

                    val fileDataBytes = sceneFile.length().toInt() - 44 // Raw PCM data length
                    
                    // Copy actual voiceover PCM bytes
                    FileInputStream(sceneFile).use { fis ->
                        fis.skip(44) // Skip header
                        val buffer = ByteArray(4096)
                        var bytesRead: Int
                        var written = 0
                        while (fis.read(buffer).also { bytesRead = it } != -1) {
                            outputStream.write(buffer, 0, bytesRead)
                            written += bytesRead
                        }

                        // Pad with zeros (silence) to fill up the target scene duration
                        val paddingNeeded = targetSceneBytes - written
                        if (paddingNeeded > 0) {
                            val silenceBuffer = ByteArray(4096) // zeros
                            var remaining = paddingNeeded
                            while (remaining > 0) {
                                val writeSize = Math.min(silenceBuffer.size, remaining)
                                outputStream.write(silenceBuffer, 0, writeSize)
                                remaining -= writeSize
                            }
                            totalDataBytes += targetSceneBytes
                            Log.d(TAG, "Scene $i audio padded with $paddingNeeded silence bytes.")
                        } else {
                            totalDataBytes += written
                        }
                    }
                    
                    // Delete scene specific temporary files
                    try { sceneFile.delete() } catch (e: Exception) {}
                }

                // Rewrite correct WAV header at start
                writeWavHeader(masterFile, totalDataBytes, wavInfo)
            }

            Log.d(TAG, "Master Voiceover Compiled successfully. File size: ${masterFile.length()}")
            onProgress(0.55f)
            return masterFile.absolutePath

        } catch (e: Exception) {
            Log.e(TAG, "Error in voiceover synthesis: ", e)
            return null
        } finally {
            try {
                tts?.shutdown()
            } catch (e: Exception) {}
        }
    }

    private data class WavHeaderInfo(
        val sampleRate: Int,
        val channels: Int,
        val bitsPerSample: Int
    )

    private fun readWavHeader(file: File): WavHeaderInfo {
        val header = ByteArray(44)
        FileInputStream(file).use { fis ->
            fis.read(header)
        }
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        
        val channels = buffer.getShort(22).toInt()
        val sampleRate = buffer.getInt(24)
        val bitsPerSample = buffer.getShort(34).toInt()
        
        return WavHeaderInfo(
            sampleRate = if (sampleRate <= 0) 24000 else sampleRate,
            channels = if (channels <= 0) 1 else channels,
            bitsPerSample = if (bitsPerSample <= 0) 16 else bitsPerSample
        )
    }

    private fun writeWavHeader(file: File, totalDataBytes: Int, info: WavHeaderInfo) {
        val totalAudioLen = totalDataBytes.toLong()
        val totalDataLen = totalAudioLen + 36
        val longSampleRate = info.sampleRate.toLong()
        val channels = info.channels
        val byteRate = longSampleRate * channels * (info.bitsPerSample / 8)

        val header = ByteArray(44)
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)

        buffer.put("RIFF".toByteArray())             // ChunkID
        buffer.putInt(totalDataLen.toInt())          // ChunkSize
        buffer.put("WAVE".toByteArray())             // Format
        buffer.put("fmt ".toByteArray())             // Subchunk1ID
        buffer.putInt(16)                            // Subchunk1Size (16 for PCM)
        buffer.putShort(1.toShort())                 // AudioFormat (1 for PCM)
        buffer.putShort(channels.toShort())          // NumChannels
        buffer.putInt(longSampleRate.toInt())        // SampleRate
        buffer.putInt(byteRate.toInt())              // ByteRate
        buffer.putShort((channels * (info.bitsPerSample / 8)).toShort()) // BlockAlign
        buffer.putShort(info.bitsPerSample.toShort()) // BitsPerSample
        buffer.put("data".toByteArray())             // Subchunk2ID
        buffer.putInt(totalAudioLen.toInt())         // Subchunk2Size

        val raf = RandomAccessFile(file, "rw")
        raf.seek(0)
        raf.write(header)
        raf.close()
    }

    private fun createSilentWav(context: Context, sceneIdx: Int, durationSec: Int): File? {
        val file = File(context.cacheDir, "scene_speech_$sceneIdx.wav")
        try {
            val sampleRate = 24000
            val channels = 1
            val bitsPerSample = 16
            val bytesPerSecond = sampleRate * channels * (bitsPerSample / 8)
            val totalBytes = durationSec * bytesPerSecond

            FileOutputStream(file).use { fos ->
                fos.write(ByteArray(44)) // header placeholder
                val buffer = ByteArray(4096)
                var remaining = totalBytes
                while (remaining > 0) {
                    val size = Math.min(buffer.size, remaining)
                    fos.write(buffer, 0, size)
                    remaining -= size
                }
            }
            writeWavHeader(file, totalBytes, WavHeaderInfo(sampleRate, channels, bitsPerSample))
            return file
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create silent WAV", e)
            return null
        }
    }
}
