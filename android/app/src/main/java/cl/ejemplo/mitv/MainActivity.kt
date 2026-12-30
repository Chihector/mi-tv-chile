package cl.ejemplo.mitv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cl.ejemplo.mitv.data.Canal
import cl.ejemplo.mitv.data.M3uRepository
import cl.ejemplo.mitv.ui.HomeScreen
import cl.ejemplo.mitv.ui.MiTvTheme
import cl.ejemplo.mitv.ui.PlayerScreen
import cl.ejemplo.mitv.util.isTv

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MiTvTheme { MiTvApp() }
        }
    }
}

@Composable
private fun MiTvApp() {
    val context = LocalContext.current
    val repo = remember { M3uRepository(context.applicationContext) }
    val tv = remember { isTv(context) }

    var canales by remember { mutableStateOf<List<Canal>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<Canal?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var forceNext by remember { mutableStateOf(false) }

    LaunchedEffect(reloadKey) {
        loading = true
        error = null
        val force = forceNext
        forceNext = false
        repo.load(force = force).fold(
            onSuccess = { canales = it },
            onFailure = { error = it.message ?: "Error al cargar la lista" },
        )
        loading = false
    }

    val canal = selected
    if (canal != null) {
        PlayerScreen(
            canal = canal,
            defaultHeaders = emptyMap(),
            isTv = tv,
            onBack = { selected = null },
        )
    } else {
        HomeScreen(
            canales = canales,
            isTv = tv,
            isLoading = loading,
            error = error,
            onSelect = { selected = it },
            onRetry = { forceNext = true; reloadKey++ },
            onRefresh = { forceNext = true; reloadKey++ },
        )
    }
}
