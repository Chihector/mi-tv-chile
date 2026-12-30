package cl.ejemplo.mitv.data

import androidx.media3.common.TrackSelectionParameters

fun trackParamsFor(): TrackSelectionParameters =
    TrackSelectionParameters.Builder()
        .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
        .setMaxVideoBitrate(Int.MAX_VALUE)
        .setPreferredAudioLanguage("es")
        .build()
