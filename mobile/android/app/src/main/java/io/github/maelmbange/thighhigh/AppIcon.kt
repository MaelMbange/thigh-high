package io.github.maelmbange.thighhigh

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color

/**
 * The launcher icons the user can pick in Settings. Each one is an `activity-alias`
 * of MainActivity in the manifest; exactly one of them is enabled at a time.
 */
enum class AppIcon(
    val alias: String,
    @StringRes val label: Int,
    val top: Color,
    val bottom: Color,
    val diagonal: Boolean = false,
) {
    Night(".IconNight", R.string.app_icon_night, Color(0xFF1B2340), Color(0xFF0E1426)),
    Black(".IconBlack", R.string.app_icon_black, Color(0xFF151515), Color(0xFF151515)),
    Cream(".IconCream", R.string.app_icon_cream, Color(0xFFEAE3DA), Color(0xFFEAE3DA)),
    Pink(".IconPink", R.string.app_icon_pink, Color(0xFFF7D9E3), Color(0xFFEFC3D3)),
    Sky(".IconSky", R.string.app_icon_sky, Color(0xFFBBD5EC), Color(0xFF98BEE2)),
    Gradient(".IconGradient", R.string.app_icon_gradient, Color(0xFFF2B6CD), Color(0xFFA9CFF0), diagonal = true);

    private fun component(context: Context) =
        ComponentName(context.packageName, context.packageName + alias)

    companion object {
        /** The icon whose launcher entry is enabled now (Night, the manifest default, if none is set). */
        fun current(context: Context): AppIcon {
            val pm = context.packageManager
            return entries.firstOrNull {
                pm.getComponentEnabledSetting(it.component(context)) ==
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } ?: Night
        }

        /**
         * Enables [icon]'s launcher entry and disables the others. The new entry is
         * enabled first so the app always keeps one; the launcher refreshes within seconds.
         */
        fun set(context: Context, icon: AppIcon) {
            val pm = context.packageManager
            pm.setComponentEnabledSetting(
                icon.component(context),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            entries.filter { it != icon }.forEach {
                pm.setComponentEnabledSetting(
                    it.component(context),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }
}
