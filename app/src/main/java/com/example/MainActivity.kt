package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.example.data.database.VideoItem
import com.example.data.model.Scene
import com.example.data.model.Storyboard
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.GenerationState
import com.example.ui.viewmodel.VideoViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme(darkTheme = true, dynamicColor = false) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0C0C0E) // Premium deep cinematic black
                ) {
                    VideoGeneratorApp()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoGeneratorApp(viewModel: VideoViewModel = viewModel()) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(0) }
    val historyList by viewModel.videoHistory.collectAsState()
    val generationState by viewModel.generationState.collectAsState()
    val currentStoryboard by viewModel.currentGeneratingStoryboard.collectAsState()
    
    var activePlayingVideoPath by remember { mutableStateOf<String?>(null) }
    var activePlayingVideoTitle by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.MovieCreation,
                            contentDescription = "Logo",
                            tint = Color(0xFF00E5FF), // Vibrant Neon Cyan
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "VlogAI Studio",
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.SansSerif,
                            color = Color.White,
                            letterSpacing = 1.sp
                        )
                    }
                },
                actions = {
                    // Quick diagnostic key checker
                    IconButton(onClick = { viewModel.checkApiKey() }) {
                        Icon(
                            imageVector = if (generationState is GenerationState.ApiKeyMissing) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
                            contentDescription = "API Status",
                            tint = if (generationState is GenerationState.ApiKeyMissing) Color(0xFFFFB300) else Color(0xFF00E676)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0C0C0E),
                    titleContentColor = Color.White
                )
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFF121215),
                tonalElevation = 8.dp
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Filled.VideoCall, contentDescription = "Create") },
                    label = { Text("Studio") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF00E5FF),
                        selectedTextColor = Color(0xFF00E5FF),
                        indicatorColor = Color(0xFF1E2F35),
                        unselectedIconColor = Color.Gray,
                        unselectedTextColor = Color.Gray
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Filled.VideoLibrary, contentDescription = "Gallery") },
                    label = { Text("Gallery") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFFD500F9), // Neon Magenta/Purple
                        selectedTextColor = Color(0xFFD500F9),
                        indicatorColor = Color(0xFF331639),
                        unselectedIconColor = Color.Gray,
                        unselectedTextColor = Color.Gray
                    )
                )
            }
        },
        containerColor = Color(0xFF0C0C0E)
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            when (selectedTab) {
                0 -> CreatorTab(
                    viewModel = viewModel,
                    generationState = generationState,
                    currentStoryboard = currentStoryboard
                )
                1 -> HistoryTab(
                    videoHistory = historyList,
                    onPlayVideo = { path, title -> 
                        activePlayingVideoPath = path
                        activePlayingVideoTitle = title
                    },
                    onDeleteVideo = { viewModel.deleteVideo(it) }
                )
            }

            // Video Player Dialog overlay
            activePlayingVideoPath?.let { path ->
                VideoPlayerOverlay(
                    videoPath = path,
                    videoTitle = activePlayingVideoTitle ?: "Generated Video",
                    onDismiss = { activePlayingVideoPath = null }
                )
            }
        }
    }
}

@Composable
fun CreatorTab(
    viewModel: VideoViewModel,
    generationState: GenerationState,
    currentStoryboard: Storyboard?
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var promptText by remember { mutableStateOf("") }

    // Preset ideas to make generating videos effortless and fun
    val promptPresets = listOf(
        PresetItem("🌌 Space Epic", "A lone spacecraft discovering a shimmering galaxy portal, cosmic nebula stars, cinematic 8k"),
        PresetItem("🌆 Cyber Rain", "A neon-lit futuristic cyberpunk street with reflections on wet roads, rain pattering, cyan and violet lights"),
        PresetItem("🦁 Animal Quest", "A majestic lion standing proudly on a high rock overlooking the African savanna at majestic orange sunset"),
        PresetItem("👻 Ghost House", "A scary, dark haunted Victorian house on a stormy night, bolts of lightning lighting up cobweb windows"),
        PresetItem("🌅 Daily Wisdom", "An inspiring quote about hope displayed over peaceful ocean waves gently crashing on sand at sunrise")
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Step 0: Diagnostic API warning
        if (generationState is GenerationState.ApiKeyMissing) {
            item {
                ApiKeyWarningCard()
            }
        }

        // Prompt Input Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF141418)),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xFF222228)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = "Enter AI Prompt",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Describe the video you want to generate. Be specific with visual styles, camera moves, and narration tone.",
                        fontSize = 12.sp,
                        color = Color.Gray
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = promptText,
                        onValueChange = { promptText = it },
                        placeholder = { Text("E.g., An astronaut playing guitar on a peaceful moon beach...") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp)
                            .testTag("prompt_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF00E5FF),
                            unfocusedBorderColor = Color(0xFF33333F),
                            focusedContainerColor = Color(0xFF0C0C0E),
                            unfocusedContainerColor = Color(0xFF0C0C0E)
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { keyboardController?.hide() })
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // Big Action Button
                    Button(
                        onClick = {
                            if (promptText.isNotBlank()) {
                                keyboardController?.hide()
                                viewModel.generateVideo(promptText.trim())
                            }
                        },
                        enabled = promptText.isNotBlank() && generationState !is GenerationState.GeneratingStoryboard &&
                                generationState !is GenerationState.GeneratingImages &&
                                generationState !is GenerationState.SynthesizingAudio &&
                                generationState !is GenerationState.CompilingVideo,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("generate_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF00E5FF),
                            contentColor = Color.Black,
                            disabledContainerColor = Color(0xFF1A3F45)
                        )
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Generate Watermark-Free Video",
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }

        // Active Generation Pipeline
        if (generationState !is GenerationState.Idle && generationState !is GenerationState.ApiKeyMissing) {
            item {
                PipelineProgressCard(
                    state = generationState,
                    storyboard = currentStoryboard,
                    onReset = { viewModel.resetState() }
                )
            }
        }

        // Presets Library
        item {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                Text(
                    text = "Cinematic Presets & Ideas",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(promptPresets) { preset ->
                        PresetChip(
                            preset = preset,
                            onClick = {
                                promptText = preset.prompt
                            }
                        )
                    }
                }
            }
        }

        // Show Storyboard Script Preview before compilation
        if (currentStoryboard != null) {
            item {
                StoryboardPreviewCard(storyboard = currentStoryboard)
            }
        }

        item {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
fun PipelineProgressCard(
    state: GenerationState,
    storyboard: Storyboard?,
    onReset: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF121420)), // Slate-blue backdrop
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color(0xFF1F2847)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "AI Render Pipeline",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = Color(0xFF00E5FF)
                )

                if (state is GenerationState.Success || state is GenerationState.Error) {
                    IconButton(
                        onClick = onReset,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.LightGray)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Pulse Loading Ring Animation
            if (state !is GenerationState.Success && state !is GenerationState.Error) {
                CircularProgressIndicator(
                    color = Color(0xFF00E5FF),
                    strokeWidth = 4.dp,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            // Descriptive Step Indicator
            when (state) {
                is GenerationState.GeneratingStoryboard -> {
                    PipelineStepRow(stepNum = 1, text = "Writing storyboard screenplay...", active = true)
                    PipelineStepRow(stepNum = 2, text = "Generating scene artworks...", active = false)
                    PipelineStepRow(stepNum = 3, text = "Synthesizing AI Voiceover...", active = false)
                    PipelineStepRow(stepNum = 4, text = "Compiling hardware H.264 MP4...", active = false)
                }
                is GenerationState.GeneratingImages -> {
                    PipelineStepRow(stepNum = 1, text = "Storyboard written!", done = true)
                    PipelineStepRow(stepNum = 2, text = "Rendering artwork ${state.currentScene} of ${state.totalScenes}...", active = true)
                    PipelineStepRow(stepNum = 3, text = "Synthesizing AI Voiceover...", active = false)
                    PipelineStepRow(stepNum = 4, text = "Compiling hardware H.264 MP4...", active = false)
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { state.currentScene.toFloat() / state.totalScenes.toFloat() },
                        modifier = Modifier.fillMaxWidth().clip(CircleShape),
                        color = Color(0xFFD500F9),
                        trackColor = Color(0xFF22112C)
                    )
                }
                is GenerationState.SynthesizingAudio -> {
                    PipelineStepRow(stepNum = 1, text = "Storyboard written!", done = true)
                    PipelineStepRow(stepNum = 2, text = "Scene artworks complete!", done = true)
                    PipelineStepRow(stepNum = 3, text = "Synthesizing AI voiceover...", active = true)
                    PipelineStepRow(stepNum = 4, text = "Compiling hardware H.264 MP4...", active = false)
                }
                is GenerationState.CompilingVideo -> {
                    PipelineStepRow(stepNum = 1, text = "Storyboard written!", done = true)
                    PipelineStepRow(stepNum = 2, text = "Scene artworks complete!", done = true)
                    PipelineStepRow(stepNum = 3, text = "AI voiceover complete!", done = true)
                    PipelineStepRow(stepNum = 4, text = "Assembling high-res frames to MP4...", active = true)

                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth().clip(CircleShape),
                        color = Color(0xFF00E5FF),
                        trackColor = Color(0xFF0A2228)
                    )
                }
                is GenerationState.Success -> {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Success",
                        tint = Color(0xFF00E676),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Video Generated Successfully!",
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        fontSize = 16.sp
                    )
                    Text(
                        text = "No Watermarks! Check your Gallery tab to play and share.",
                        fontSize = 12.sp,
                        color = Color.LightGray,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
                is GenerationState.Error -> {
                    Icon(
                        imageVector = Icons.Filled.Error,
                        contentDescription = "Error",
                        tint = Color(0xFFFF1744),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Compilation Failed",
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        fontSize = 16.sp
                    )
                    Text(
                        text = state.message,
                        fontSize = 12.sp,
                        color = Color(0xFFFF8A80),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
                else -> {}
            }
        }
    }
}

@Composable
fun PipelineStepRow(
    stepNum: Int,
    text: String,
    active: Boolean = false,
    done: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(
                    when {
                        done -> Color(0xFF00E676)
                        active -> Color(0xFF00E5FF)
                        else -> Color(0xFF222228)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            if (done) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(14.dp))
            } else {
                Text(
                    text = stepNum.toString(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (active) Color.Black else Color.Gray
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            color = when {
                done -> Color.Gray
                active -> Color.White
                else -> Color.DarkGray
            }
        )
    }
}

@Composable
fun StoryboardPreviewCard(storyboard: Storyboard) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF141418)),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color(0xFF222228)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Screenplay Storyboard: ${storyboard.title}",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Genre: ${storyboard.genre} • ${storyboard.scenes.size} Scenes",
                fontSize = 11.sp,
                color = Color.Gray
            )
            Spacer(modifier = Modifier.height(12.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(storyboard.scenes) { scene ->
                    ScenePreviewCard(scene = scene)
                }
            }
        }
    }
}

@Composable
fun ScenePreviewCard(scene: Scene) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E24)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .width(220.dp)
            .height(280.dp)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .background(Color.Black)
            ) {
                if (scene.localImagePath != null) {
                    AsyncImage(
                        model = scene.localImagePath,
                        contentDescription = "Scene Image",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF311B92), Color(0xFF006064))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // Scene count badge
                Box(
                    modifier = Modifier
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "SCENE ${scene.sceneNumber}",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF00E5FF)
                    )
                }
            }

            Column(modifier = Modifier.padding(8.dp)) {
                Text(
                    text = "VISUAL ART PROMPT",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.Gray
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = scene.imagePrompt,
                    fontSize = 11.sp,
                    color = Color.LightGray,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 13.sp
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "VOICEOVER / CAPTION",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.Gray
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "\"${scene.narration}\"",
                    fontSize = 11.sp,
                    color = Color(0xFFE040FB), // Soft neon purple
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 13.sp
                )
            }
        }
    }
}

@Composable
fun PresetChip(preset: PresetItem, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF1A1A22))
            .border(BorderStroke(1.dp, Color(0xFF2D2D3B)), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = preset.label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun ApiKeyWarningCard() {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF261D15)), // Amber brown backdrop
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFF5D4037)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = Color(0xFFFFB300),
                modifier = Modifier.size(36.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = "Gemini API Key Missing",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Please configure your GEMINI_API_KEY inside the Secrets panel of Google AI Studio. It is 100% secure and enables free high-quality video compilation locally on your device.",
                    fontSize = 11.sp,
                    color = Color.LightGray,
                    lineHeight = 14.sp
                )
            }
        }
    }
}

@Composable
fun HistoryTab(
    videoHistory: List<VideoItem>,
    onPlayVideo: (String, String) -> Unit,
    onDeleteVideo: (VideoItem) -> Unit
) {
    val context = LocalContext.current

    if (videoHistory.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.VideoLibrary,
                    contentDescription = null,
                    tint = Color.DarkGray,
                    modifier = Modifier.size(72.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "No AI Videos Created Yet",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Your synthesized watermark-free videos will show up here. Go to the Studio tab to write your first prompt!",
                    color = Color.Gray,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(videoHistory) { video ->
                VideoHistoryCard(
                    video = video,
                    onClick = { onPlayVideo(video.videoPath, video.title) },
                    onShare = { shareVideoFile(context, video.videoPath) },
                    onDelete = { onDeleteVideo(video) }
                )
            }
        }
    }
}

@Composable
fun VideoHistoryCard(
    video: VideoItem,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val formattedDate = remember(video.createdAt) {
        val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
        sdf.format(Date(video.createdAt))
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF141418)),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFF222228)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .background(Color.Black)
            ) {
                // Video thumbnail loading with Coil AsyncImage
                if (video.thumbnailPath.isNotEmpty() && File(video.thumbnailPath).exists()) {
                    AsyncImage(
                        model = video.thumbnailPath,
                        contentDescription = "Video Thumbnail",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF212121), Color(0xFF0D0D0D))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Movie,
                            contentDescription = null,
                            tint = Color.Gray,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                // Play Icon overlay
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f))
                        .align(Alignment.Center),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Play",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Duration badge
                Box(
                    modifier = Modifier
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.8f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .align(Alignment.BottomEnd)
                ) {
                    Text(
                        text = "${video.durationSec}s",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = video.title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = video.prompt,
                    fontSize = 11.sp,
                    color = Color.Gray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formattedDate,
                        fontSize = 9.sp,
                        color = Color.DarkGray
                    )

                    Row {
                        IconButton(
                            onClick = onShare,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Share,
                                contentDescription = "Share",
                                tint = Color(0xFF00E5FF),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Delete",
                                tint = Color(0xFFFF1744),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Standard secure File Sharing on Android using FileProvider Content URIs.
 */
fun shareVideoFile(context: Context, filePath: String) {
    try {
        val file = File(filePath)
        if (!file.exists()) return

        val contentUri: Uri = FileProvider.getUriForFile(
            context,
            "com.aistudio.aivideogen.gkqrxp.fileprovider",
            file
        )

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(Intent.EXTRA_SUBJECT, "AI Generated Video with VlogAI")
            putExtra(Intent.EXTRA_TEXT, "Generated 100% free with VlogAI without any watermarks!")
        }

        val chooser = Intent.createChooser(intent, "Share AI Video via:")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    } catch (e: Exception) {
        Log.e("MainActivity", "Error sharing video file", e)
    }
}

/**
 * Looping native VideoPlayer embedded in Jetpack Compose layout.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoPlayerOverlay(
    videoPath: String,
    videoTitle: String,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            // Android VideoView implementation
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoPath(videoPath)
                        val controller = MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        setOnPreparedListener { mp ->
                            mp.isLooping = true
                            start()
                        }
                    }
                },
                update = { videoView ->
                    videoView.setVideoPath(videoPath)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(9f / 16f) // Maintain vertical cinematic frame
                    .align(Alignment.Center)
            )

            // Header controls overlay
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)
                        )
                    )
                    .padding(16.dp)
                    .padding(top = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }

                Text(
                    text = videoTitle,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                )

                val context = LocalContext.current
                IconButton(onClick = { shareVideoFile(context, videoPath) }) {
                    Icon(Icons.Filled.Share, contentDescription = "Share", tint = Color(0xFF00E5FF))
                }
            }
        }
    }
}

data class PresetItem(val label: String, val prompt: String)
