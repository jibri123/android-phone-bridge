package io.github.hsd221.phonebridge

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import io.github.hsd221.phonebridge.ui.Tone

internal object AppVisuals {
    fun label(context: Context, pkg: String): String = try {
        context.packageManager.let { it.getApplicationLabel(it.getApplicationInfo(pkg, 0)).toString() }
    } catch (_: PackageManager.NameNotFoundException) { pkg }
    fun icon(context: Context, pkg: String): Drawable = try { context.packageManager.getApplicationIcon(pkg) }
        catch (_: PackageManager.NameNotFoundException) { context.packageManager.defaultActivityIcon }
    fun access(context: Context, access: AppAccess): String = context.getString(when {
        access.read && access.operate -> R.string.access_both
        access.read -> R.string.access_read
        access.operate -> R.string.access_operate
        else -> R.string.access_denied
    })
    fun tone(access: AppAccess) = when { access.read && access.operate -> Tone.OK; access.read || access.operate -> Tone.WARN; else -> Tone.OFF }
}
