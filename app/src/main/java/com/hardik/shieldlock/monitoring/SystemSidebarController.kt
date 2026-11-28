package com.hardik.shieldlock.monitoring

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.text.Editable
import android.text.TextWatcher
import com.hardik.shieldlock.apps.AppCatalog
import com.hardik.shieldlock.apps.InstalledApp

/**
 * Optional device-wide edge launcher. It uses the user's existing overlay permission;
 * Android/OEM policy still controls whether launched activities can enter split/freeform mode.
 */
class SystemSidebarController(context: Context) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private var handle: View? = null
    private var panel: View? = null
    private var handleY = 0
    private var lastTapAt = 0L

    fun showHandle() {
        if (handle != null || !android.provider.Settings.canDrawOverlays(appContext)) return
        val view = TextView(appContext).apply {
            text = "‹"
            textSize = 30f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(40, 65, 105), 24f)
            contentDescription = "Open ShieldLock sidebar"
            setOnTouchListener(object : View.OnTouchListener {
                private var downY = 0f
                private var downX = 0f
                private var startY = 0
                private var moved = false
                private var openedBySwipe = false
                override fun onTouch(v: View, event: MotionEvent): Boolean {
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            downY = event.rawY
                            downX = event.rawX
                            startY = handleY
                            moved = false
                            openedBySwipe = false
                            return true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val delta = (event.rawY - downY).toInt()
                            val horizontal = event.rawX - downX
                            if (horizontal > dp(18).toFloat()) {
                                moved = true
                                openedBySwipe = true
                            }
                            if (kotlin.math.abs(delta) > 8) moved = true
                            if (kotlin.math.abs(delta) > 8 && !openedBySwipe) {
                                handleY = (startY + delta).coerceAtLeast(80)
                                updateHandlePosition()
                            }
                            return true
                        }
                        MotionEvent.ACTION_UP -> {
                            if (!moved || openedBySwipe) togglePanel()
                            return true
                        }
                    }
                    return true
                }
            })
        }
        val params = WindowManager.LayoutParams(
            dp(30), dp(112), overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = handleY.takeIf { it > 0 } ?: dp(260)
        }
        runCatching { windowManager.addView(view, params); handle = view }
    }

    fun hide() {
        closePanel()
        handle?.let { runCatching { windowManager.removeView(it) } }
        handle = null
    }

    private fun updateHandlePosition() {
        val view = handle ?: return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        params.y = handleY
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun togglePanel() {
        if (panel != null) closePanel() else openPanel()
    }

    private fun openPanel() {
        if (panel != null || !android.provider.Settings.canDrawOverlays(appContext)) return
        val root = FrameLayout(appContext).apply {
            setBackgroundColor(0x66000000)
            setOnClickListener { closePanel() }
        }
        val sheet = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(12), dp(12))
            background = rounded(Color.rgb(18, 27, 43), 0f, rightCorners = true)
            isClickable = true
            setOnClickListener { /* Keep taps inside the sidebar from closing it. */ }
        }
        val heading = TextView(appContext).apply {
            text = "Global Sidebar"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(8))
        }
        val hint = TextView(appContext).apply {
            text = "Open apps, use split screen or try a floating window"
            textSize = 12f
            setTextColor(0xFFB8C6DA.toInt())
            setPadding(0, 0, 0, dp(12))
        }
        sheet.addView(heading)
        sheet.addView(hint)
        val close = Button(appContext).apply {
            text = "Close sidebar"
            setOnClickListener { closePanel() }
        }
        sheet.addView(close, matchWrap())
        val search = EditText(appContext).apply {
            this.hint = "Search installed apps"
            setSingleLine(true)
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF9EACC0.toInt())
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(Color.rgb(35, 47, 66), 14f)
        }
        val scroll = ScrollView(appContext)
        val list = LinearLayout(appContext).apply { orientation = LinearLayout.VERTICAL }
        val apps = runCatching {
            AppCatalog(appContext).loadLaunchableUserApps(includeSystemApps = true)
        }.getOrDefault(emptyList())
        val recentPackages = appContext.getSharedPreferences("sidebar_recent_apps", Context.MODE_PRIVATE)
            .getString("packages", "")
            .orEmpty()
            .split("|")
            .filter { it.isNotBlank() }
        val recentRank = recentPackages.withIndex().associate { it.value to it.index }
        val pinnedPackages = appContext.getSharedPreferences("sidebar_pinned_apps", Context.MODE_PRIVATE)
            .getStringSet("packages", emptySet())
            .orEmpty()
            .toMutableSet()
        fun renderApps(query: String) {
            list.removeAllViews()
            val orderedApps = apps.sortedWith(
                compareBy<InstalledApp> { if (it.packageName in pinnedPackages) 0 else 1 }
                    .thenBy { recentRank[it.packageName] ?: Int.MAX_VALUE }
                    .thenBy { it.label.lowercase() }
            )
            val filtered = orderedApps.filter {
                it.label.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
            }
            filtered.forEach { app ->
                list.addView(appRow(app, app.packageName in pinnedPackages) { shouldPin ->
                    if (shouldPin) pinnedPackages.add(app.packageName)
                    else pinnedPackages.remove(app.packageName)
                    appContext.getSharedPreferences("sidebar_pinned_apps", Context.MODE_PRIVATE)
                        .edit().putStringSet("packages", pinnedPackages.toSet()).apply()
                    renderApps(query)
                })
            }
            if (filtered.isEmpty()) {
                list.addView(TextView(appContext).apply {
                    text = if (apps.isEmpty()) "No launchable apps found." else "No matching apps."
                    setTextColor(Color.WHITE)
                    setPadding(0, dp(16), 0, dp(16))
                })
            }
        }
        renderApps("")
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderApps(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        sheet.addView(search, matchWrap().apply { bottomMargin = dp(10); topMargin = dp(10) })
        scroll.addView(list)
        sheet.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        root.addView(sheet, FrameLayout.LayoutParams(dp(320), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START))
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        runCatching { windowManager.addView(root, params); panel = root }
    }

    private fun appRow(app: InstalledApp, pinned: Boolean, onPinToggle: (Boolean) -> Unit): View {
        val row = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(9), 0, dp(9))
        }
        val icon = ImageView(appContext).apply { setImageDrawable(app.icon) }
        row.addView(icon, LinearLayout.LayoutParams(dp(38), dp(38)))
        val actions = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), 0, 0, 0)
        }
        actions.addView(TextView(appContext).apply {
            text = app.label
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            maxLines = 1
        })
        val buttons = LinearLayout(appContext).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(actionButton("Open") { launch(app.packageName, LaunchMode.NORMAL) })
        buttons.addView(actionButton("Split") { launch(app.packageName, LaunchMode.SPLIT) })
        buttons.addView(actionButton("Float") { launch(app.packageName, LaunchMode.FLOAT) })
        buttons.addView(actionButton(if (pinned) "★" else "☆") {
            onPinToggle(!pinned)
        }.apply {
            contentDescription = if (pinned) "Unpin ${app.label}" else "Pin ${app.label}"
        })
        actions.addView(buttons)
        row.addView(actions, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun actionButton(label: String, action: () -> Unit): Button =
        Button(appContext).apply {
            text = label
            textSize = 10f
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener { action() }
        }

    private enum class LaunchMode { NORMAL, SPLIT, FLOAT }

    private fun launch(packageName: String, mode: LaunchMode) {
        val intent = appContext.packageManager.getLaunchIntentForPackage(packageName)
        if (intent == null) {
            closePanel()
            Toast.makeText(appContext, "This app cannot be opened.", Toast.LENGTH_LONG).show()
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val options = ActivityOptions.makeBasic()
        when (mode) {
            LaunchMode.NORMAL -> Unit
            LaunchMode.SPLIT -> {
                intent.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
                val width = appContext.resources.displayMetrics.widthPixels
                val height = appContext.resources.displayMetrics.heightPixels
                options.setLaunchBounds(Rect(width / 2, 0, width, height))
            }
            LaunchMode.FLOAT -> {
                val width = appContext.resources.displayMetrics.widthPixels
                val height = appContext.resources.displayMetrics.heightPixels
                options.setLaunchBounds(Rect(width / 5, height / 5, width * 4 / 5, height * 4 / 5))
            }
        }
        val launchResult = runCatching {
            // Launch while the user-visible overlay is still open; then dismiss it.
            appContext.startActivity(intent, options.toBundle())
            rememberRecentApp(packageName)
        }
        closePanel()
        launchResult.onFailure {
            val message = when (mode) {
                LaunchMode.SPLIT -> "Android could not start Split Screen on this device or for this app."
                LaunchMode.FLOAT -> "This phone did not allow a floating-window launch."
                LaunchMode.NORMAL -> "Android could not open this app."
            }
            Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun rememberRecentApp(packageName: String) {
        val preferences = appContext.getSharedPreferences("sidebar_recent_apps", Context.MODE_PRIVATE)
        val previous = preferences.getString("packages", "").orEmpty()
            .split("|")
            .filter { it.isNotBlank() && it != packageName }
        preferences.edit()
            .putString("packages", (listOf(packageName) + previous).take(12).joinToString("|"))
            .apply()
    }

    private fun closePanel() {
        panel?.let { runCatching { windowManager.removeView(it) } }
        panel = null
    }

    private fun overlayType() = if (Build.VERSION.SDK_INT >= 26)
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    else WindowManager.LayoutParams.TYPE_SYSTEM_ALERT

    private fun dp(value: Int): Int =
        (value * appContext.resources.displayMetrics.density).toInt()

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun rounded(color: Int, radius: Float, rightCorners: Boolean = false) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadii = if (rightCorners) floatArrayOf(0f, 0f, radius, radius, radius, radius, 0f, 0f)
            else FloatArray(8) { radius }
        }
}
