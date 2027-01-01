package org.chimeramc.client.core.minecraft

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.chimeramc.client.R
import org.chimeramc.client.launcher.ui.views.CaramelWordmarkView

/**
 * Covers the game window until the engine draws its first frame.
 *
 * <p>The loading screen finishes as soon as the game activity is started, and the engine then
 * spends seconds mapping libraries before it draws anything. With no surface of its own that gap is
 * a plain black window. This overlay is attached before the game's {@code onCreate} and removed
 * from {@code tick()}, so the wait shows the same wordmark as the launch screen.
 */
internal object GameStartOverlay {

    fun show(activity: Activity): View {
        val density = activity.resources.displayMetrics.density
        val root = FrameLayout(activity).apply {
            setBackgroundColor(ContextCompat.getColor(activity, R.color.launcher_backdrop))
            // Swallow touches aimed at a game that is not listening yet.
            isClickable = true
        }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        column.addView(CaramelWordmarkView(activity).apply {
            setTextColor(ContextCompat.getColor(activity, R.color.on_header_gradient))
        })
        column.addView(TextView(activity).apply {
            text = activity.getString(R.string.minecraft_loading_title)
            setTextColor(ContextCompat.getColor(activity, R.color.text_secondary_light))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, (16 * density).toInt(), 0, 0)
        })
        root.addView(
            column,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        (activity.window.decorView as? ViewGroup)?.addView(
            root,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        return root
    }

    fun hide(overlay: View?) {
        if (overlay == null) return
        overlay.post { (overlay.parent as? ViewGroup)?.removeView(overlay) }
    }
}
