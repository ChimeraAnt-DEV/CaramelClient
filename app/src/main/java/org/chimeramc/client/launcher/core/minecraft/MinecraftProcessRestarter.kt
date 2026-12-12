package org.chimeramc.client.core.minecraft

import org.chimeramc.client.util.AppLog

import org.chimeramc.client.util.ApiLevels

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
import org.chimeramc.client.R
import org.chimeramc.client.launcher.core.content.ScreenshotCapture
import org.chimeramc.client.ui.activities.BaseActivity
import org.chimeramc.client.ui.activities.MainActivity
import org.chimeramc.client.util.PersonalizationManager
import kotlin.system.exitProcess

private const val EXTRA_OLD_MAIN_PROCESS_PID = "org.chimeramc.client.extra.OLD_MAIN_PROCESS_PID"
const val EXTRA_LAST_FRAME = "org.chimeramc.client.extra.LAST_FRAME"
const val EXTRA_CLOSE_RESTART_ACTIVITY_ON_FIRST_DRAW =
    "org.chimeramc.client.extra.CLOSE_RESTART_ACTIVITY_ON_FIRST_DRAW"
const val ACTION_MAIN_ACTIVITY_FIRST_DRAWN =
    "org.chimeramc.client.action.MAIN_ACTIVITY_FIRST_DRAWN"
private const val CLOSE_AFTER_RELAUNCH_TIMEOUT_MS = 4000L
private const val LEGACY_LAUNCHER_RESTART_REQUEST_CODE = 0x1E72
private const val KILL_OLD_PROCESS_DELAY_MS = 300L
private const val RELAUNCH_AFTER_KILL_DELAY_MS = 700L
private const val TAG = "LauncherRestart"

/**
 * Whether the old process is still alive. A same-uid process always has a /proc/<pid> entry, and
 * the platform removes it on exit, so the directory's existence is the exit signal. A denied or
 * unreadable entry reads as "gone": the wait is bounded, and a false "gone" only means the relaunch
 * proceeds on schedule, which is the pre-existing behaviour.
 */
private val OLD_PROCESS_PROBE = ProcessExitWait.Probe { pid ->
    java.io.File("/proc/$pid").exists()
}

object MinecraftProcessRestarter {
    fun restartLauncherAfterMinecraftExit(context: Context) {
        val appContext = context.applicationContext
        val oldPid = Process.myPid()
        cancelLegacyLauncherRestart(appContext)

        val launched = java.util.concurrent.atomic.AtomicBoolean(false)
        val start = { frame: java.io.File? ->
            if (launched.compareAndSet(false, true)) {
                startRestartActivity(appContext, oldPid, frame)
            }
        }

        // The restart screen shows the last game frame, so it is captured here, before this
        // process dies. PixelCopy can fail (or never call back) on a window that is already
        // tearing down; the timeout starts the restart anyway, with the navy backdrop.
        val activity = context as? Activity
        if (activity != null && !activity.isFinishing) {
            val dir = java.io.File(appContext.cacheDir, "last-frame")
            Handler(Looper.getMainLooper()).postDelayed({ start(null) }, 450L)
            try {
                ScreenshotCapture.capture(activity, dir, object : ScreenshotCapture.Callback {
                    override fun onSaved(file: java.io.File?) = start(file)

                    override fun onFailed() = start(null)
                })
            } catch (t: Throwable) {
                start(null)
            }
        } else {
            start(null)
        }
    }

    private fun startRestartActivity(appContext: Context, oldPid: Int, lastFrame: java.io.File?) {
        val intent = Intent(appContext, LauncherRestartActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            putExtra(EXTRA_OLD_MAIN_PROCESS_PID, oldPid)
            if (lastFrame != null) putExtra(EXTRA_LAST_FRAME, lastFrame.absolutePath)
        }
        try {
            appContext.startActivity(intent)
        } catch (t: Throwable) {
            Process.killProcess(oldPid)
            exitProcess(0)
        }
    }

    fun cancelLegacyLauncherRestart(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pendingIntent = legacyLauncherRestartPendingIntent(context) ?: return

        try {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        } catch (t: Throwable) {
            AppLog.warnOnce("CaramelClient", "MinecraftProcessRestarter:cancelLegacyLauncherRestart", "Ignored a failure in cancelLegacyLauncherRestart", t)
        }
    }

    private fun legacyLauncherRestartPendingIntent(context: Context): PendingIntent? {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        val flags = PendingIntent.FLAG_NO_CREATE or
            if (ApiLevels.atLeastM()) {
                PendingIntent.FLAG_IMMUTABLE
            } else {
                0
            }
        return PendingIntent.getActivity(
            context,
            LEGACY_LAUNCHER_RESTART_REQUEST_CODE,
            intent,
            flags
        )
    }
}

class LauncherRestartActivity : BaseActivity() {
    private var handled = false
    private val dotsHandler = Handler(Looper.getMainLooper())
    private var closeReceiverRegistered = false
    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_MAIN_ACTIVITY_FIRST_DRAWN) {
                hideSystemUI()
                finish()
                overridePendingTransition(0, 0)
            }
        }
    }

    override fun shouldSkipNavBar(): Boolean = true

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        registerCloseReceiver()
        setupRestartUi()
        restartLauncher(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        restartLauncher(intent)
    }

    private fun restartLauncher(sourceIntent: Intent?) {
        if (handled) return
        handled = true

        val oldPid = sourceIntent?.getIntExtra(EXTRA_OLD_MAIN_PROCESS_PID, -1) ?: -1

        val mainHandler = Handler(Looper.getMainLooper())

        mainHandler.postDelayed({
            hideSystemUI()
            if (oldPid > 0 && oldPid != Process.myPid()) {
                Process.killProcess(oldPid)
                hideSystemUI()
                // Do not assume a fixed delay is enough for the old process to be gone:
                // starting MainActivity while the old process still holds the app's storage and the
                // game's files is the race the restart exists to avoid. The wait runs off the main
                // thread so the restart screen stays responsive, and it is bounded so a process that
                // refuses to die cannot hang the relaunch forever.
                awaitOldProcessExit(oldPid, mainHandler)
                return@postDelayed
            }
            scheduleRelaunch(mainHandler)
        }, KILL_OLD_PROCESS_DELAY_MS)
    }

    /**
     * Waits for the old process to exit, then relaunches. A timeout is logged and the relaunch
     * proceeds anyway: a blank screen is worse than a possible overlap, and the log names the case
     * so a report of "it restarted twice" has a cause.
     */
    private fun awaitOldProcessExit(oldPid: Int, mainHandler: Handler) {
        Thread({
            val exited = ProcessExitWait.await(oldPid, OLD_PROCESS_PROBE,
                ProcessExitWait.DEFAULT_TIMEOUT_MS)
            if (!exited) {
                android.util.Log.w(TAG, "old process $oldPid still alive after "
                    + ProcessExitWait.DEFAULT_TIMEOUT_MS + "ms; relaunching anyway")
            }
            mainHandler.post { scheduleRelaunch(mainHandler) }
        }, "launcher-restart-wait").apply { isDaemon = true }.start()
    }

    private fun scheduleRelaunch(mainHandler: Handler) {
        if (isFinishingOrGone()) return
        hideSystemUI()
        mainHandler.postDelayed({ hideSystemUI() }, 120L)
        mainHandler.postDelayed({ hideSystemUI() }, 360L)
        mainHandler.postDelayed({
            if (isFinishingOrGone()) return@postDelayed
            hideSystemUI()
            try {
                startActivity(Intent(this, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION
                    )
                    putExtra(EXTRA_CLOSE_RESTART_ACTIVITY_ON_FIRST_DRAW, true)
                })
            } catch (t: Throwable) {
                // Nothing else will close this screen if the launcher cannot be started.
                android.util.Log.w(TAG, "Could not restart the launcher", t)
                finish()
                return@postDelayed
            }
            overridePendingTransition(0, 0)
            // The close broadcast is the fast path; this is the guarantee that the restart screen
            // can never outlive the launcher it handed over to.
            mainHandler.postDelayed({
                if (!isFinishingOrGone()) finish()
            }, CLOSE_AFTER_RELAUNCH_TIMEOUT_MS)
        }, RELAUNCH_AFTER_KILL_DELAY_MS)
    }

    private fun isFinishingOrGone(): Boolean = isFinishing || (ApiLevels.atLeast(17) && isDestroyed)

    private fun registerCloseReceiver() {
        if (closeReceiverRegistered) return
        try {
            ContextCompat.registerReceiver(
                this,
                closeReceiver,
                IntentFilter(ACTION_MAIN_ACTIVITY_FIRST_DRAWN),
                RECEIVER_NOT_EXPORTED
            )
            closeReceiverRegistered = true
        } catch (t: Throwable) {
            android.util.Log.w(TAG, "Could not register the close receiver; the timeout will close", t)
        }
    }

    private fun setupRestartUi() {
        val accent = ContextCompat.getColor(this, R.color.primary)
        val background = ContextCompat.getColor(this, R.color.launcher_backdrop)

        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.statusBarColor = background
        window.navigationBarColor = background
        if (ApiLevels.atLeastQ()) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE

        val root = FrameLayout(this).apply { setBackgroundColor(background) }

        // The last frame the game presented, when the capture succeeded. It is the real screen,
        // not a stock image: the restart happens right after the player leaves that screen.
        val framePath = intent.getStringExtra(EXTRA_LAST_FRAME)
        if (!framePath.isNullOrEmpty()) {
            val frame = try {
                BitmapFactory.decodeFile(framePath)
            } catch (t: Throwable) {
                null
            }
            if (frame != null) {
                root.addView(
                    ImageView(this).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setImageBitmap(frame)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }
        }

        // The game dims under a black veil that fades in, so the transition reads as the world
        // going away rather than a hard cut to a new screen.
        val scrim = View(this).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
        }
        root.addView(
            scrim,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // A soft grey pool in the middle keeps the message legible over a bright world.
        val glow = View(this).apply {
            setBackground(GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                colors = intArrayOf(0x66808080, 0x00808080)
                gradientRadius = dp(230).toFloat()
                setGradientCenter(0.5f, 0.5f)
            })
        }
        root.addView(
            glow,
            FrameLayout.LayoutParams(dp(460), dp(460), Gravity.CENTER)
        )

        val label = TextView(this).apply {
            text = getString(R.string.launcher_restart_going_back)
            setTextColor(if (accent != 0) accent else Color.parseColor("#FF9F1C"))
            textSize = 18f
            gravity = Gravity.CENTER
            includeFontPadding = false
            typeface = try {
                ResourcesCompat.getFont(this@LauncherRestartActivity, R.font.pressstart2p)
            } catch (t: Throwable) {
                Typeface.DEFAULT_BOLD
            }
            alpha = 0f
        }
        root.addView(
            label,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply {
                leftMargin = dp(32)
                rightMargin = dp(32)
            }
        )

        // The client mark stays in the corner of the screen the player is returning to.
        root.addView(
            ImageView(this).apply {
                setImageResource(R.mipmap.ic_launcher)
                contentDescription = getString(R.string.splash_logo_desc)
            },
            FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.START).apply {
                leftMargin = dp(20)
                topMargin = dp(20)
            }
        )

        setContentView(root)
        scrim.animate().alpha(0.82f).setDuration(650L).start()
        label.animate().alpha(1f).setStartDelay(220L).setDuration(320L).start()
        animateDots(label)
    }

    /** Cycles one to three dots, the way the in-game "Saving world" line does. */
    private fun animateDots(label: TextView) {
        val base = getString(R.string.launcher_restart_going_back)
        val frames = arrayOf(base, "$base.", "$base..", "$base...")
        var index = 0
        val tick = object : Runnable {
            override fun run() {
                if (isFinishing || (ApiLevels.atLeast(17) && isDestroyed)) return
                label.text = frames[index % frames.size]
                index++
                dotsHandler.postDelayed(this, 380L)
            }
        }
        dotsHandler.post(tick)
    }

    private fun isDarkMode(): Boolean {
        val mode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(
            alpha.coerceIn(0, 255),
            Color.red(color),
            Color.green(color),
            Color.blue(color)
        )
    }

    private fun blendColors(from: Int, to: Int, ratio: Float): Int {
        val boundedRatio = ratio.coerceIn(0f, 1f)
        val inverse = 1f - boundedRatio
        return Color.rgb(
            (Color.red(from) * inverse + Color.red(to) * boundedRatio).toInt(),
            (Color.green(from) * inverse + Color.green(to) * boundedRatio).toInt(),
            (Color.blue(from) * inverse + Color.blue(to) * boundedRatio).toInt()
        )
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density + 0.5f).toInt()
    }

    override fun onDestroy() {
        dotsHandler.removeCallbacksAndMessages(null)
        if (closeReceiverRegistered) {
            try {
                unregisterReceiver(closeReceiver)
            } catch (t: IllegalArgumentException) {
                android.util.Log.w(TAG, "Close receiver was already unregistered", t)
            }
            closeReceiverRegistered = false
        }
        super.onDestroy()
    }
}
