package cl.ejemplo.mitv.ui

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import cl.ejemplo.mitv.data.Canal
import cl.ejemplo.mitv.data.trackParamsFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

@Composable
fun PlayerScreen(
    canal: Canal,
    defaultHeaders: Map<String, String>,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val headers = remember(canal, defaultHeaders) { defaultHeaders + canal.headers }

    val player = remember(canal.id, headers) {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
        val sourceFactory = OkHttpDataSource.Factory(okHttp)
            .setDefaultRequestProperties(headers)
        ExoPlayer.Builder(context)
            .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context)
                    .setDataSourceFactory(sourceFactory)
                    .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(3)),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true, // gestiona el foco de audio para que nunca quede silenciado
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                trackSelectionParameters = trackParamsFor()
                volume = 1f
            }
    }

    var urlIndex by remember(canal.id) { mutableIntStateOf(0) }
    var failed by remember(canal.id) { mutableStateOf(false) }
    var retryKey by remember(canal.id) { mutableIntStateOf(0) }

    LaunchedEffect(player, canal, urlIndex, retryKey) {
        failed = false
        val idx = urlIndex.coerceIn(0, canal.urls.lastIndex)
        player.setMediaItem(MediaItem.fromUri(canal.urls[idx]))
        player.prepare()
        player.playWhenReady = true
    }

    LaunchedEffect(player, canal.id, urlIndex) {
        snapshotFlow { player.playbackState }.collectLatest { state ->
            if (state == Player.STATE_BUFFERING) {
                delay(25_000)
                if (
                    player.playbackState == Player.STATE_BUFFERING &&
                    player.playWhenReady &&
                    urlIndex < canal.urls.lastIndex
                ) {
                    urlIndex++
                }
            }
        }
    }

    DisposableEffect(player, canal) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (urlIndex < canal.urls.lastIndex) {
                    urlIndex++
                } else {
                    failed = true
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    DisposableEffect(Unit) {
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    BackHandler(onBack = onBack)

    Box(modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (failed) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.9f)),
                contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No se pudo reproducir ${canal.nombre}", color = MaterialTheme.colorScheme.onBackground)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { urlIndex = 0; retryKey++ }) { Text("Reintentar") }
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onBack) { Text("Volver") }
                }
            }
        }
    }
}
