package com.example.video

import android.content.Context
import android.graphics.*
import android.media.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import com.example.data.model.Scene
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer

object VideoEncoder {
    private const val TAG = "VideoEncoder"
    private const val VIDEO_MIME = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val AUDIO_MIME = MediaFormat.MIMETYPE_AUDIO_AAC

    // Target dimensions for high-quality vertical 9:16 video (ideal for social sharing)
    private const val WIDTH = 540
    private const val HEIGHT = 960
    private const val BIT_RATE = 2000000 // 2 Mbps
    private const val FRAME_RATE = 24
    private const val I_FRAME_INTERVAL = 1

    suspend fun compileVideo(
        context: Context,
        scenes: List<Scene>,
        outputPath: String,
        audioPath: String?, // Concatenated raw PCM WAV voiceover
        onProgress: (Float) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        Log.d(TAG, "Starting video compilation. Scenes: ${scenes.size}, Output: $outputPath")
        
        var videoEncoder: MediaCodec? = null
        var audioEncoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        
        var videoTrackIndex = -1
        var audioTrackIndex = -1
        
        try {
            // 1. Calculate durations and frames
            val sceneFramesList = scenes.map { (it.durationSec * FRAME_RATE) }
            val totalFrames = sceneFramesList.sum()
            if (totalFrames <= 0) {
                Log.e(TAG, "Total frames is 0")
                return@withContext false
            }

            // 2. Pre-load all scene bitmaps to ensure fast access and no delays during compilation
            val loadedBitmaps = Array<Bitmap?>(scenes.size) { null }
            for (i in scenes.indices) {
                val path = scenes[i].localImagePath
                if (path != null) {
                    val file = File(path)
                    if (file.exists()) {
                        val options = BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                        loadedBitmaps[i] = BitmapFactory.decodeFile(path, options)
                    }
                }
                // Fallback bitmap if missing
                if (loadedBitmaps[i] == null) {
                    loadedBitmaps[i] = createPlaceholderBitmap(scenes[i].imagePrompt)
                }
            }

            // 3. Set up MediaMuxer
            muxer = MediaMuxer(outputPath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            // 4. Set up Video Format & Encoder
            val videoFormat = MediaFormat.createVideoFormat(VIDEO_MIME, WIDTH, HEIGHT).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, FRAME_RATE)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL)
            }
            videoEncoder = MediaCodec.createEncoderByType(VIDEO_MIME)
            videoEncoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            videoEncoder.start()

            // 5. Set up Audio Encoder if we have an audio track
            var hasAudioTrack = false
            var audioFile: File? = null
            var pcmInputStream: FileInputStream? = null
            
            if (audioPath != null) {
                audioFile = File(audioPath)
                if (audioFile.exists() && audioFile.length() > 0) {
                    try {
                        pcmInputStream = FileInputStream(audioFile)
                        // Skip WAV header (44 bytes) to get to raw PCM data
                        if (audioFile.name.endsWith(".wav", ignoreCase = true)) {
                            pcmInputStream.skip(44)
                        }
                        
                        val audioFormat = MediaFormat.createAudioFormat(AUDIO_MIME, 24000, 1).apply {
                            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                            setInteger(MediaFormat.KEY_BIT_RATE, 64000)
                            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1024 * 16)
                        }
                        audioEncoder = MediaCodec.createEncoderByType(AUDIO_MIME)
                        audioEncoder.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                        audioEncoder.start()
                        hasAudioTrack = true
                        Log.d(TAG, "Audio encoder started successfully.")
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to initialize audio encoder. Encoding as video-only.", e)
                        hasAudioTrack = false
                        audioEncoder = null
                    }
                }
            }

            // 6. Allocate reusable pixel buffers
            val frameBitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(frameBitmap)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            val yuvBuffer = ByteArray(WIDTH * HEIGHT * 3 / 2)
            val argbPixels = IntArray(WIDTH * HEIGHT)

            // Setup subtitle visual resources
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 28f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(3f, 1f, 1f, Color.BLACK)
            }
            
            val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
            }

            // Muxer state management
            var videoTrackAdded = false
            var audioTrackAdded = (hasAudioTrack == false) // if no audio, we consider it added/not needed
            var muxerStarted = false

            val videoBufferInfo = MediaCodec.BufferInfo()
            val audioBufferInfo = MediaCodec.BufferInfo()

            // 7. Core Encoding Loop
            var frameCount = 0
            var videoInputDone = false
            var videoOutputDone = false
            var audioInputDone = !hasAudioTrack
            var audioOutputDone = !hasAudioTrack

            var audioPresentationTimeUs = 0L
            val audioInputBuffer = ByteArray(1024 * 4) // Reusable PCM input buffer
            var totalBytesRead = 0

            // Keep track of which scene we are currently on
            var currentSceneIndex = 0
            var framesInCurrentScene = 0

            while (!videoOutputDone || !audioOutputDone) {
                // FEED VIDEO ENCODER
                if (!videoInputDone) {
                    val inputBufIndex = videoEncoder.dequeueInputBuffer(1000)
                    if (inputBufIndex >= 0) {
                        if (frameCount >= totalFrames) {
                            // Signal EOS (End Of Stream)
                            videoEncoder.queueInputBuffer(inputBufIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            videoInputDone = true
                            Log.d(TAG, "Video input signaled EOS.")
                        } else {
                            // Determine current scene & progression inside this scene
                            var tempFrames = 0
                            var targetSceneIdx = 0
                            for (s in sceneFramesList.indices) {
                                if (frameCount < tempFrames + sceneFramesList[s]) {
                                    targetSceneIdx = s
                                    framesInCurrentScene = frameCount - tempFrames
                                    break
                                }
                                tempFrames += sceneFramesList[s]
                            }
                            
                            currentSceneIndex = targetSceneIdx
                            val sceneFrames = sceneFramesList[currentSceneIndex]
                            val progress = framesInCurrentScene.toFloat() / sceneFrames.toFloat()

                            // DRAW CANVAS FRAME
                            canvas.drawColor(Color.BLACK)

                            val sceneBitmap = loadedBitmaps[currentSceneIndex]
                            if (sceneBitmap != null) {
                                // Ken Burns animation (slow pan & zoom)
                                val baseScale = calculateAspectFillScale(sceneBitmap.width, sceneBitmap.height, WIDTH, HEIGHT)
                                val animatedScale = baseScale * (1.0f + 0.12f * progress) // slow zoom in
                                val dx = -((sceneBitmap.width * animatedScale - WIDTH) / 2f) + (15f * progress) // slight pan
                                val dy = -((sceneBitmap.height * animatedScale - HEIGHT) / 2f)

                                val matrix = Matrix().apply {
                                    postScale(animatedScale, animatedScale)
                                    postTranslate(dx, dy)
                                }
                                canvas.drawBitmap(sceneBitmap, matrix, paint)
                            }

                            // Apply bottom dark vignette overlay for caption legibility
                            val gradient = LinearGradient(
                                0f, (HEIGHT - 260).toFloat(), 
                                0f, HEIGHT.toFloat(),
                                Color.TRANSPARENT, Color.parseColor("#CC000000"), 
                                Shader.TileMode.CLAMP
                            )
                            gradientPaint.shader = gradient
                            canvas.drawRect(0f, (HEIGHT - 280).toFloat(), WIDTH.toFloat(), HEIGHT.toFloat(), gradientPaint)

                            // Render narration text nicely wrapped
                            val narrationText = scenes[currentSceneIndex].narration
                            val textLayout = StaticLayout.Builder.obtain(
                                narrationText, 0, narrationText.length, textPaint, WIDTH - 64
                            ).setAlignment(Layout.Alignment.ALIGN_CENTER).build()

                            canvas.save()
                            // Center subtitles at the bottom
                            canvas.translate(32f, (HEIGHT - textLayout.height - 48).toFloat())
                            textLayout.draw(canvas)
                            canvas.restore()

                            // Render a elegant "VlogAI" watermark in the top-right corner
                            val watermarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = Color.parseColor("#80FFFFFF") // 50% opacity white
                                textSize = 18f
                                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                            }
                            canvas.drawText("VlogAI", WIDTH - 80f, 40f, watermarkPaint)

                            // Convert ARGB Bitmap to NV12 SemiPlanar format
                            frameBitmap.getPixels(argbPixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
                            encodeYUV420SP(yuvBuffer, argbPixels, WIDTH, HEIGHT)

                            // Push NV12 buffer into encoder
                            val inputBuffer = videoEncoder.getInputBuffer(inputBufIndex)!!
                            inputBuffer.clear()
                            inputBuffer.put(yuvBuffer)
                            
                            val ptsUs = (frameCount * 1000000L) / FRAME_RATE
                            videoEncoder.queueInputBuffer(inputBufIndex, 0, yuvBuffer.size, ptsUs, 0)
                            
                            frameCount++
                            onProgress(0.1f + 0.7f * (frameCount.toFloat() / totalFrames.toFloat()))
                        }
                    }
                }

                // FEED AUDIO ENCODER
                if (hasAudioTrack && !audioInputDone && audioEncoder != null && pcmInputStream != null) {
                    val inputBufIndex = audioEncoder.dequeueInputBuffer(1000)
                    if (inputBufIndex >= 0) {
                        val inputBuffer = audioEncoder.getInputBuffer(inputBufIndex)!!
                        inputBuffer.clear()
                        
                        val bytesRead = pcmInputStream.read(audioInputBuffer)
                        if (bytesRead == -1) {
                            // End of file
                            audioEncoder.queueInputBuffer(inputBufIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            audioInputDone = true
                            Log.d(TAG, "Audio input signaled EOS.")
                        } else {
                            inputBuffer.put(audioInputBuffer, 0, bytesRead)
                            
                            // 24000Hz, 1 channel (mono), 16-bit (2 bytes per sample)
                            val samplesRead = bytesRead / 2
                            val durationUs = (samplesRead * 1000000L) / 24000
                            
                            audioEncoder.queueInputBuffer(inputBufIndex, 0, bytesRead, audioPresentationTimeUs, 0)
                            audioPresentationTimeUs += durationUs
                            totalBytesRead += bytesRead
                        }
                    }
                }

                // DEQUEUE VIDEO OUTPUT
                if (!videoOutputDone) {
                    val outBufIndex = videoEncoder.dequeueOutputBuffer(videoBufferInfo, 1000)
                    if (outBufIndex >= 0) {
                        val encodedData = videoEncoder.getOutputBuffer(outBufIndex)!!
                        
                        if (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            videoBufferInfo.size = 0 // handled config
                        }
                        
                        if (videoBufferInfo.size > 0) {
                            if (muxerStarted && videoTrackIndex >= 0) {
                                encodedData.position(videoBufferInfo.offset)
                                encodedData.limit(videoBufferInfo.offset + videoBufferInfo.size)
                                muxer.writeSampleData(videoTrackIndex, encodedData, videoBufferInfo)
                            }
                        }
                        
                        videoEncoder.releaseOutputBuffer(outBufIndex, false)
                        
                        if (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            videoOutputDone = true
                            Log.d(TAG, "Video output received EOS.")
                        }
                    } else if (outBufIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        videoTrackIndex = muxer.addTrack(videoEncoder.outputFormat)
                        videoTrackAdded = true
                        Log.d(TAG, "Video track added. Index: $videoTrackIndex")
                        
                        if (videoTrackAdded && audioTrackAdded && !muxerStarted) {
                            muxer.start()
                            muxerStarted = true
                            Log.d(TAG, "MediaMuxer started (Video format change trigger).")
                        }
                    }
                }

                // DEQUEUE AUDIO OUTPUT
                if (hasAudioTrack && !audioOutputDone && audioEncoder != null) {
                    val outBufIndex = audioEncoder.dequeueOutputBuffer(audioBufferInfo, 1000)
                    if (outBufIndex >= 0) {
                        val encodedData = audioEncoder.getOutputBuffer(outBufIndex)!!
                        
                        if (audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            audioBufferInfo.size = 0
                        }
                        
                        if (audioBufferInfo.size > 0) {
                            if (muxerStarted && audioTrackIndex >= 0) {
                                encodedData.position(audioBufferInfo.offset)
                                encodedData.limit(audioBufferInfo.offset + audioBufferInfo.size)
                                muxer.writeSampleData(audioTrackIndex, encodedData, audioBufferInfo)
                            }
                        }
                        
                        audioEncoder.releaseOutputBuffer(outBufIndex, false)
                        
                        if (audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            audioOutputDone = true
                            Log.d(TAG, "Audio output received EOS.")
                        }
                    } else if (outBufIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        audioTrackIndex = muxer.addTrack(audioEncoder.outputFormat)
                        audioTrackAdded = true
                        Log.d(TAG, "Audio track added. Index: $audioTrackIndex")
                        
                        if (videoTrackAdded && audioTrackAdded && !muxerStarted) {
                            muxer.start()
                            muxerStarted = true
                            Log.d(TAG, "MediaMuxer started (Audio format change trigger).")
                        }
                    }
                }
            }

            Log.d(TAG, "Encoding loops finished successfully. Releasing resources.")
            
            // Clean up resources cleanly
            try { pcmInputStream?.close() } catch (e: Exception) {}
            
            loadedBitmaps.forEach { it?.recycle() }
            frameBitmap.recycle()

            onProgress(0.95f)
            return@withContext true
        } catch (e: Exception) {
            Log.e(TAG, "Error compiling video: ", e)
            return@withContext false
        } finally {
            try {
                videoEncoder?.stop()
                videoEncoder?.release()
            } catch (e: Exception) {}
            try {
                audioEncoder?.stop()
                audioEncoder?.release()
            } catch (e: Exception) {}
            try {
                muxer?.stop()
                muxer?.release()
            } catch (e: Exception) {}
        }
    }

    /**
     * Converts raw ARGB pixel array into NV12 (YUV420SemiPlanar) buffer required by Android encoders.
     */
    private fun encodeYUV420SP(yuv420sp: ByteArray, argb: IntArray, width: Int, height: Int) {
        val frameSize = width * height
        var yIndex = 0
        var uvIndex = frameSize

        var r: Int
        var g: Int
        var b: Int
        var y: Int
        var u: Int
        var v: Int
        var index = 0

        for (j in 0 until height) {
            for (i in 0 until width) {
                val color = argb[index++]
                r = (color shr 16) and 0xff
                g = (color shr 8) and 0xff
                b = color and 0xff

                // RGB to YUV formula
                y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128

                yuv420sp[yIndex++] = (if (y < 0) 0 else if (y > 255) 255 else y).toByte()
                if (j % 2 == 0 && i % 2 == 0) {
                    yuv420sp[uvIndex++] = (if (u < 0) 0 else if (u > 255) 255 else u).toByte() // U
                    yuv420sp[uvIndex++] = (if (v < 0) 0 else if (v > 255) 255 else v).toByte() // V
                }
            }
        }
    }

    /**
     * Helper to calculate aspect fill scale factor.
     */
    private fun calculateAspectFillScale(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Float {
        val scaleX = dstW.toFloat() / srcW.toFloat()
        val scaleY = dstH.toFloat() / srcH.toFloat()
        return Math.max(scaleX, scaleY)
    }

    /**
     * Creates a fallback colorful visual graphic if image generation fails or is offline.
     */
    private fun createPlaceholderBitmap(prompt: String): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        
        // Dynamic abstract colorful gradient
        val colors = intArrayOf(
            Color.parseColor("#121212"), 
            Color.parseColor("#311B92"), 
            Color.parseColor("#006064"),
            Color.parseColor("#1B5E20")
        )
        val randomIdx1 = (prompt.hashCode() % colors.size).let { if (it < 0) -it else it }
        val randomIdx2 = ((prompt.hashCode() + 1) % colors.size).let { if (it < 0) -it else it }
        
        val gradient = LinearGradient(
            0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(),
            colors[randomIdx1], colors[randomIdx2], Shader.TileMode.CLAMP
        )
        val paint = Paint().apply { shader = gradient }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)

        // Draw geometric decorative accents
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = 25
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawCircle(WIDTH / 2f, HEIGHT / 2f, 150f, accentPaint)
        canvas.drawCircle(WIDTH / 2f, HEIGHT / 2f, 300f, accentPaint)

        // Draw bold thematic label
        val wordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = 60
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val cleanLabel = if (prompt.length > 25) prompt.take(25) + "..." else prompt
        canvas.drawText(cleanLabel, WIDTH / 2f, HEIGHT / 2f, wordPaint)

        return bitmap
    }
}
