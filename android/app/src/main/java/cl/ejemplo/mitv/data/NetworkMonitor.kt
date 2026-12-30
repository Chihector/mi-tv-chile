package cl.ejemplo.mitv.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.media3.common.TrackSelectionParameters

fun isOnCellular(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
}

fun trackParamsFor(context: Context): TrackSelectionParameters =
    TrackSelectionParameters.Builder()
        .setMaxVideoSize(Int.MAX_VALUE, if (isOnCellular(context)) 720 else 1080)
        .setMaxVideoBitrate(if (isOnCellular(context)) 2_500_000 else Int.MAX_VALUE)
        .setPreferredAudioLanguage("es")
        .build()
