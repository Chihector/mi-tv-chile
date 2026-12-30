package cl.ejemplo.mitv

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.content.FileProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cl.ejemplo.mitv.data.AppUpdateRepository
import cl.ejemplo.mitv.data.AppUpdateResult
import cl.ejemplo.mitv.data.Canal
import cl.ejemplo.mitv.data.M3uRepository
import cl.ejemplo.mitv.ui.HomeScreen
import cl.ejemplo.mitv.ui.MiTvTheme
import cl.ejemplo.mitv.ui.PlayerScreen
import cl.ejemplo.mitv.util.isTv
import kotlinx.coroutines.launch
import org.json.JSONException
import java.io.File
import java.io.IOException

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
    val updateRepository = remember { AppUpdateRepository(context.applicationContext) }
    val tv = remember { isTv(context) }
    val scope = rememberCoroutineScope()

    var canales by remember { mutableStateOf<List<Canal>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<Canal?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var forceNext by remember { mutableStateOf(false) }
    var checkingAppUpdate by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var downloadedUpdate by remember { mutableStateOf<Pair<File, String>?>(null) }

    val checkAppUpdate = {
        if (!checkingAppUpdate) {
            scope.launch {
                checkingAppUpdate = true
                updateStatus = "Buscando actualización…"
                downloadedUpdate = null
                try {
                    when (val result = updateRepository.checkAndDownload()) {
                        is AppUpdateResult.UpToDate -> {
                            updateStatus = "La app ya está actualizada (${result.version})"
                        }
                        is AppUpdateResult.Downloaded -> {
                            downloadedUpdate = result.apk to result.version
                            updateStatus = "Versión ${result.version} descargada"
                        }
                    }
                } catch (error: IOException) {
                    updateStatus = error.message ?: "No se pudo buscar la actualización"
                } catch (_: JSONException) {
                    updateStatus = "GitHub devolvió información de versión inválida"
                } finally {
                    checkingAppUpdate = false
                }
            }
        }
    }

    val installAppUpdate = {
        val update = downloadedUpdate
        if (update != null) {
            if (!context.packageManager.canRequestPackageInstalls()) {
                updateStatus = "Permite instalar desde Mi TV Chile en Ajustes y luego pulsa Instalar"
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } else {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    update.first,
                )
                val intent = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
        }
    }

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
            isCheckingAppUpdate = checkingAppUpdate,
            appUpdateStatus = updateStatus,
            appUpdateVersion = downloadedUpdate?.second,
            onCheckAppUpdate = checkAppUpdate,
            onInstallAppUpdate = installAppUpdate,
        )
    }
}
