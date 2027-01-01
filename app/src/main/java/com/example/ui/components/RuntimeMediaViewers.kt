package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.R
import com.example.models.ActionValidator
import com.example.models.ElementAction
import com.example.models.ProjectList
import com.example.models.ProjectListItem
import com.example.data.PersianDateFormatter
import com.example.storage.ProjectIconProcessor
import kotlinx.coroutines.delay
import java.io.File

fun openUrlSafely(context: Context, rawUrl: String): UrlLaunchResult {
    val trimmed = rawUrl.trim()
    if (!ActionValidator.isValidHttpUrl(trimmed)) {
        return UrlLaunchResult.INVALID_URL
    }
    return try {
        val intent = Intent(Intent.ACTION_VIEW, trimmed.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        UrlLaunchResult.OPENED
    } catch (_: android.content.ActivityNotFoundException) {
        UrlLaunchResult.NO_BROWSER_FOUND
    } catch (_: SecurityException) {
        UrlLaunchResult.NO_BROWSER_FOUND
    } catch (_: Throwable) {
        UrlLaunchResult.NO_BROWSER_FOUND
    }
}

enum class UrlLaunchResult {
    OPENED,
    INVALID_URL,
    NO_BROWSER_FOUND
}

enum class EmailLaunchResult {
    OPENED_EMAIL_APP,
    INVALID_EMAIL,
    NO_EMAIL_APP_FOUND
}

fun composeEmailSafely(
    context: Context,
    recipientEmail: String,
    userEmail: String,
    subject: String,
    introMessage: String
): EmailLaunchResult {
    val cleanRecipient = recipientEmail.trim()
    val cleanUser = userEmail.trim()
    if (!com.example.models.EmailValidator.isValid(cleanRecipient) ||
        !com.example.models.EmailValidator.isValid(cleanUser)
    ) {
        return EmailLaunchResult.INVALID_EMAIL
    }
    val bodyBuilder = StringBuilder()
    if (introMessage.isNotBlank()) {
        bodyBuilder.append(introMessage.trim()).append("\n\n")
    }
    bodyBuilder.append("ایمیل کاربر جهت پاسخ: ").append(cleanUser)
    return try {
        val intent = Intent(Intent.ACTION_SENDTO, "mailto:".toUri()).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(cleanRecipient))
            if (subject.isNotBlank()) {
                putExtra(Intent.EXTRA_SUBJECT, subject.trim())
            }
            putExtra(Intent.EXTRA_TEXT, bodyBuilder.toString())
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        EmailLaunchResult.OPENED_EMAIL_APP
    } catch (_: android.content.ActivityNotFoundException) {
        EmailLaunchResult.NO_EMAIL_APP_FOUND
    } catch (_: Throwable) {
        EmailLaunchResult.NO_EMAIL_APP_FOUND
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun VideoPlayerDialog(
    videoFile: File,
    title: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var playbackError by remember(videoFile.absolutePath) { mutableStateOf<String?>(null) }
    var isBuffering by remember(videoFile.absolutePath) { mutableStateOf(true) }
    val errorFallbackText = stringResource(R.string.action_error_playback)
    val missingFileText = stringResource(R.string.action_error_media_missing)

    val fileExists = remember(videoFile.absolutePath) {
        videoFile.exists() && videoFile.isFile && videoFile.length() > 0L
    }

    val exoPlayer = remember(videoFile.absolutePath, fileExists) {
        if (!fileExists) {
            null
        } else {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(videoFile)))
                playWhenReady = true
                prepare()
            }
        }
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        if (exoPlayer == null) {
            playbackError = missingFileText
            isBuffering = false
            return@DisposableEffect onDispose { }
        }
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                playbackError = errorFallbackText
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
            }
        }
        exoPlayer.addListener(listener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("video_player_dialog")
        ) {
            when {
                playbackError != null || exoPlayer == null -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = playbackError ?: missingFileText,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                        Button(onClick = onDismiss) {
                            Text(stringResource(R.string.action_close))
                        }
                    }
                }

                else -> {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    player = exoPlayer
                                    useController = true
                                    controllerShowTimeoutMs = 4000
                                    layoutParams = FrameLayout.LayoutParams(
                                        FrameLayout.LayoutParams.MATCH_PARENT,
                                        FrameLayout.LayoutParams.MATCH_PARENT
                                    )
                                }
                            },
                            update = { view ->
                                if (view.player !== exoPlayer) {
                                    view.player = exoPlayer
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    if (isBuffering) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                }
            }

            // Top bar overlay
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title.ifBlank { stringResource(R.string.action_type_show_video) },
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("video_player_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close_viewer),
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ImageViewerDialog(
    imageFile: File,
    title: String,
    onDismiss: () -> Unit
) {
    var scale by remember(imageFile.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(imageFile.absolutePath) { mutableStateOf(Offset.Zero) }
    var loadFailed by remember(imageFile.absolutePath) { mutableStateOf(false) }
    val fileExists = remember(imageFile.absolutePath) {
        imageFile.exists() && imageFile.isFile && imageFile.length() > 0L
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("image_viewer_dialog")
        ) {
            if (!fileExists || loadFailed) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BrokenImage,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = stringResource(R.string.action_error_media_missing),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Button(onClick = onDismiss) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            } else {
                AsyncImage(
                    model = imageFile,
                    contentDescription = stringResource(R.string.cd_runtime_preview_image),
                    contentScale = ContentScale.Fit,
                    onError = { loadFailed = true },
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.2f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = nextScale
                                if (nextScale > 1f) {
                                    offset = Offset(
                                        x = offset.x + pan.x,
                                        y = offset.y + pan.y
                                    )
                                } else {
                                    offset = Offset.Zero
                                }
                            }
                        }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            }

            // Top overlay
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title.ifBlank { stringResource(R.string.action_type_show_image) },
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("image_viewer_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close_viewer),
                            tint = Color.White
                        )
                    }
                }
            }

            // Bottom hint overlay
            if (fileExists && !loadFailed) {
                Surface(
                    color = Color.Black.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp)
                ) {
                    Text(
                        text = stringResource(R.string.image_viewer_hint),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AudioPlayerDialog(
    audioFile: File,
    title: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isPlaying by remember(audioFile.absolutePath) { mutableStateOf(false) }
    var isCompleted by remember(audioFile.absolutePath) { mutableStateOf(false) }
    var isBuffering by remember(audioFile.absolutePath) { mutableStateOf(true) }
    var positionMs by remember(audioFile.absolutePath) { mutableLongStateOf(0L) }
    var durationMs by remember(audioFile.absolutePath) { mutableLongStateOf(0L) }
    var playbackError by remember(audioFile.absolutePath) { mutableStateOf<String?>(null) }

    val errorFallbackText = stringResource(R.string.action_error_playback)
    val missingFileText = stringResource(R.string.action_error_media_missing)
    val seekCd = stringResource(R.string.cd_media_seek)

    val fileExists = remember(audioFile.absolutePath) {
        audioFile.exists() && audioFile.isFile && audioFile.length() > 0L
    }

    val exoPlayer = remember(audioFile.absolutePath, fileExists) {
        if (!fileExists) {
            null
        } else {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(audioFile)))
                playWhenReady = true
                prepare()
            }
        }
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        if (exoPlayer == null) {
            playbackError = missingFileText
            isBuffering = false
            return@DisposableEffect onDispose { }
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) isCompleted = false
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                } else if (playbackState == Player.STATE_ENDED) {
                    isCompleted = true
                    isPlaying = false
                    positionMs = exoPlayer.duration.coerceAtLeast(0L)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                isPlaying = false
                playbackError = errorFallbackText
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
            }
        }
        exoPlayer.addListener(listener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, isPlaying) {
        while (exoPlayer != null && isPlaying) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val d = exoPlayer.duration
            if (d > 0L) durationMs = d
            delay(250L)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("audio_player_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = title.ifBlank { stringResource(R.string.action_type_play_music) },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (playbackError != null || exoPlayer == null) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = playbackError ?: missingFileText,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                } else {
                    if (isCompleted) {
                        Text(
                            text = stringResource(R.string.player_completed),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (isBuffering) {
                        Text(
                            text = stringResource(R.string.player_loading),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    val safeDuration = durationMs.coerceAtLeast(1L)
                    val progress = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Slider(
                                value = progress,
                                onValueChange = { fraction ->
                                    val seekTarget = (fraction * safeDuration).toLong()
                                    positionMs = seekTarget
                                    exoPlayer.seekTo(seekTarget)
                                    if (isCompleted) isCompleted = false
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { contentDescription = seekCd }
                                    .testTag("audio_seek_slider")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = formatDurationMs(positionMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatDurationMs(durationMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    FilledIconButton(
                        onClick = {
                            if (isCompleted) {
                                exoPlayer.seekTo(0L)
                                exoPlayer.play()
                                isCompleted = false
                            } else if (isPlaying) {
                                exoPlayer.pause()
                            } else {
                                exoPlayer.play()
                            }
                        },
                        modifier = Modifier
                            .size(56.dp)
                            .testTag("audio_play_pause_button")
                    ) {
                        Icon(
                            imageVector = when {
                                isCompleted -> Icons.Rounded.Replay
                                isPlaying -> Icons.Rounded.Pause
                                else -> Icons.Rounded.PlayArrow
                            },
                            contentDescription = stringResource(R.string.cd_play_pause_media),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("audio_player_close_button")
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

private fun formatDurationMs(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    val raw = "%02d:%02d".format(minutes, seconds)
    return PersianDateFormatter.toPersianDigits(raw)
}

@Composable
fun RuntimeMessageDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("runtime_message_dialog"),
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("runtime_message_ok_button")
            ) {
                Text(stringResource(R.string.action_ok))
            }
        }
    )
}

@Composable
fun RuntimeListDialog(
    list: ProjectList,
    itemActionsById: Map<Long, ElementAction>,
    onItemClick: (ProjectListItem) -> Unit,
    onDismiss: () -> Unit
) {
    val textColor = Color(ProjectIconProcessor.parseColorSafe(list.textColorHex))

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("runtime_list_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (list.isPremium) {
                    Icon(
                        imageVector = androidx.compose.material.icons.Icons.Rounded.Lock,
                        contentDescription = stringResource(R.string.phase75_premium_locked_title),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = list.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            if (list.items.isEmpty()) {
                Text(
                    text = stringResource(R.string.runtime_preview_list_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(list.itemSpacingDp.coerceIn(4, 20).dp)
                ) {
                    items(list.items, key = { it.id }) { item ->
                        val assignedAction = itemActionsById[item.id]
                        Surface(
                            color = Color.Transparent,
                            shape = RoundedCornerShape(12.dp),
                            tonalElevation = 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(list.effectiveGradientStyle.toComposeBrush(list.backgroundColorHex))
                                .clickable { onItemClick(item) }
                                .testTag("runtime_dialog_list_item_${item.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        color = textColor,
                                        fontSize = list.textSizeSp.coerceIn(12, 22).sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if (item.subtitle.isNotBlank()) {
                                        Text(
                                            text = item.subtitle,
                                            color = textColor.copy(alpha = 0.72f),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                                if (assignedAction != null) {
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        imageVector = assignedAction.actionType.iconVector(),
                                        contentDescription = stringResource(assignedAction.actionType.labelRes()),
                                        tint = textColor.copy(alpha = 0.8f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("runtime_list_dialog_close")
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
fun ExternalUrlConfirmDialog(
    url: String,
    onConfirmOpen: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("external_url_confirm_dialog"),
        icon = {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null
            )
        },
        title = {
            Text(stringResource(R.string.dialog_open_url_title))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.dialog_open_url_message, url),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = stringResource(R.string.notice_url_requires_internet),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmOpen,
                modifier = Modifier.testTag("confirm_open_url_button")
            ) {
                Text(stringResource(R.string.action_open_url_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun ContactUsDialog(
    recipientEmail: String,
    subject: String,
    introMessage: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var userEmail by remember { mutableStateOf("") }
    var emailError by remember { mutableStateOf<String?>(null) }
    val invalidEmailMsg = stringResource(R.string.action_error_email_invalid)
    val noEmailAppMsg = stringResource(R.string.action_error_no_email_app)

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("contact_us_dialog"),
        title = {
            Text(
                text = stringResource(R.string.dialog_contact_us_title),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (introMessage.isNotBlank()) {
                    Text(
                        text = introMessage,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    androidx.compose.material3.OutlinedTextField(
                        value = userEmail,
                        onValueChange = {
                            userEmail = it
                            emailError = null
                        },
                        label = { Text(stringResource(R.string.dialog_contact_us_user_email_label)) },
                        placeholder = { Text(stringResource(R.string.dialog_contact_us_user_email_hint)) },
                        singleLine = true,
                        isError = emailError != null,
                        supportingText = emailError?.let { err -> { Text(err) } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("contact_us_user_email_input")
                    )
                }
                Text(
                    text = stringResource(R.string.dialog_contact_us_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val result = composeEmailSafely(
                        context = context,
                        recipientEmail = recipientEmail,
                        userEmail = userEmail,
                        subject = subject,
                        introMessage = introMessage
                    )
                    when (result) {
                        EmailLaunchResult.OPENED_EMAIL_APP -> onDismiss()
                        EmailLaunchResult.INVALID_EMAIL -> emailError = invalidEmailMsg
                        EmailLaunchResult.NO_EMAIL_APP_FOUND -> emailError = noEmailAppMsg
                    }
                },
                modifier = Modifier.testTag("contact_us_submit_button")
            ) {
                Text(stringResource(R.string.dialog_contact_us_open_email_app))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun PremiumLockedDialog(
    lockedMessage: String?,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("premium_locked_dialog"),
        title = {
            Text(
                text = stringResource(R.string.phase75_premium_locked_title),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = lockedMessage?.takeIf { it.isNotBlank() }
                        ?: com.example.models.Phase75Copy.PREMIUM_ELEMENT_EXPLANATION_FA,
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "شناسه محصول: ${com.example.models.PREMIUM_PRODUCT_ID}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = com.example.models.Phase75Copy.PREMIUM_PAYMENT_PENDING_FA,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("premium_locked_ok_button")
            ) {
                Text(stringResource(R.string.action_ok))
            }
        }
    )
}
