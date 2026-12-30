package cl.ejemplo.mitv.util

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.app.UiModeManager

fun isTv(context: Context): Boolean {
    val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val tvMode = uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val leanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    return tvMode || leanback
}
