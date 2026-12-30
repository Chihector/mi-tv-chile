package cl.ejemplo.mitv

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cl.ejemplo.mitv.data.AppUpdateManager
import cl.ejemplo.mitv.data.AppUpdateResult
import cl.ejemplo.mitv.data.Canal
import cl.ejemplo.mitv.data.M3uRepository
import cl.ejemplo.mitv.ui.HomeScreen
import cl.ejemplo.mitv.ui.MiTvTheme
import cl.ejemplo.mitv.ui.PlayerScreen
import cl.ejemplo.mitv.util.isTv
import java.io.File
import java.io.IOException
import kotlinx.coroutines.launch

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
    val scope = rememberCoroutineScope()

    var canales by remember { mutableStateOf<List<Canal>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<Canal?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var forceNext by remember { mutableStateOf(false) }
    var isUpdatingApp by remember { mutableStateOf(false) }
    var appUpdateStatus by remember { mutableStateOf<String?>(null) }
    var pendingApk by remember { mutableStateOf<File?>(null) }

    fun installApk(apk: File) {
        context.startActivity(AppUpdateManager.installerIntent(context, apk))
        appUpdateStatus = "Descarga lista. Confirma la instalación en Android."
    }

    val installPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        val apk = pendingApk
        if (apk != null && context.packageManager.canRequestPackageInstalls()) {
            pendingApk = null
            try {
                installApk(apk)
            } catch (error: ActivityNotFoundException) {
                appUpdateStatus = error.message ?: "No se encontró el instalador de paquetes."
            } catch (error: SecurityException) {
                appUpdateStatus = error.message ?: "Android no permitió abrir el instalador."
            }
        } else {
            appUpdateStatus = "Permite instalar aplicaciones para continuar."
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
            isTv = tv,
            onBack = { selected = null },
        )
    } else {
        HomeScreen(
            canales = canales,
            isTv = tv,
            isLoading = loading,
            error = error,
            isUpdatingApp = isUpdatingApp,
            appUpdateStatus = appUpdateStatus,
            onSelect = { selected = it },
            onRetry = { forceNext = true; reloadKey++ },
            onRefresh = { forceNext = true; reloadKey++ },
            onUpdateApp = {
                if (!isUpdatingApp) {
                    scope.launch {
                        isUpdatingApp = true
                        appUpdateStatus = "Buscando una versión en GitHub…"
                        try {
                            when (val result = AppUpdateManager.downloadLatest(context.applicationContext)) {
                                AppUpdateResult.UpToDate -> {
                                    appUpdateStatus = "La aplicación ya está actualizada."
                                }
                                is AppUpdateResult.Downloaded -> {
                                    pendingApk = result.apk
                                    appUpdateStatus = "Versión ${result.version} descargada."
                                    if (!context.packageManager.canRequestPackageInstalls()) {
                                        appUpdateStatus = "Autoriza la instalación para continuar."
                                        installPermissionLauncher.launch(
                                            Intent(
                                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                Uri.parse("package:${context.packageName}"),
                                            ),
                                        )
                                    } else {
                                        installApk(result.apk)
                                    }
                                }
                            }
                        } catch (error: IOException) {
                            appUpdateStatus = error.message ?: "No se pudo descargar la actualización."
                        } catch (error: ActivityNotFoundException) {
                            appUpdateStatus = error.message ?: "No se encontró el instalador de paquetes."
                        } catch (error: SecurityException) {
                            appUpdateStatus = error.message ?: "Android no permitió instalar la actualización."
                        } finally {
                            isUpdatingApp = false
                        }
                    }
                }
            },
        )
    }
}
