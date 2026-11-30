package com.minimallauncher.app.ui

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.bluetooth.BluetoothA2dp
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.UserHandle
import android.provider.CalendarContract
import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.content.ContextCompat
import androidx.core.view.GestureDetectorCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.minimallauncher.app.R
import com.minimallauncher.app.data.AppRepository
import com.minimallauncher.app.data.PrefsManager
import com.minimallauncher.app.databinding.ActivityMainBinding
import com.minimallauncher.app.databinding.LayoutAppOptionsSheetBinding
import com.minimallauncher.app.model.AppInfo
import com.minimallauncher.app.model.LauncherListItem
import com.minimallauncher.app.model.PopUpFolder
import com.minimallauncher.app.service.MinimalAccessibilityService
import com.minimallauncher.app.service.MinimalNotificationListener
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PrefsManager
    private lateinit var repository: AppRepository
    private lateinit var adapter: AppListAdapter
    private lateinit var layoutManager: LinearLayoutManager
    private lateinit var gestureDetector: GestureDetectorCompat

    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var appWidgetHost: AppWidgetHost

    private var allApps: List<AppInfo> = emptyList()
    private var currentItems: List<LauncherListItem> = emptyList()
    private var showingAllAppsDrawer: Boolean = false
    private var batteryPct: Int = -1
    private var headphonesConnected: Boolean = false

    // Multi-touch 3-finger swipe-down tracking
    private var threeFingerStartY: Float? = null
    private var threeFingerTriggered: Boolean = false
    private var touchStartedInRecyclerView: Boolean = false

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (level >= 0 && scale > 0) batteryPct = (level * 100) / scale
                    updateDateAndBattery()
                }
                Intent.ACTION_TIME_TICK, Intent.ACTION_DATE_CHANGED -> {
                    updateDateAndBattery()
                    refreshCalendarAgenda()
                }
                Intent.ACTION_HEADSET_PLUG -> {
                    headphonesConnected = intent.getIntExtra("state", 0) == 1 || isHeadsetConnectedNow()
                    filterAndRender(binding.searchInput.text?.toString()?.trim().orEmpty())
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothA2dp.EXTRA_STATE, BluetoothA2dp.STATE_DISCONNECTED)
                    headphonesConnected = state == BluetoothA2dp.STATE_CONNECTED || isHeadsetConnectedNow()
                    filterAndRender(binding.searchInput.text?.toString()?.trim().orEmpty())
                }
            }
        }
    }

    private val launcherAppsCallback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String?, user: UserHandle?) = reloadApps()
        override fun onPackageAdded(packageName: String?, user: UserHandle?) = reloadApps()
        override fun onPackageChanged(packageName: String?, user: UserHandle?) = reloadApps()
        override fun onPackagesAvailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = reloadApps()
        override fun onPackagesUnavailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = reloadApps()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        repository = AppRepository(this, prefs)
        appWidgetManager = AppWidgetManager.getInstance(this)
        appWidgetHost = AppWidgetHost(this, WIDGET_HOST_ID)

        setupDisplayCutoutAndInsets()
        setupRecyclerView()
        setupSearch()
        setupAlphabetScroller()
        setupMediaControls()
        setupGestures()

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.calendarAgendaText.setOnClickListener { openCalendarApp() }

        headphonesConnected = isHeadsetConnectedNow()

        val launcherApps = getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        launcherApps.registerCallback(launcherAppsCallback)

        observeNotificationsAndMedia()
        reloadApps()
    }

    private fun isHeadsetConnectedNow(): Boolean {
        val audioMgr = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val devices = audioMgr.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return devices.any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!prefs.cleanHomeOnlyUntilSwipe) {
            showingAllAppsDrawer = true
        }
        headphonesConnected = isHeadsetConnectedNow()
        repository.clearIconCacheIfPackChanged()
        applyUserPreferences()
        updateDateAndBattery()
        refreshCalendarAgenda()
        renderWidgetStack()
        filterAndRender(binding.searchInput.text?.toString()?.trim().orEmpty())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (prefs.cleanHomeOnlyUntilSwipe) {
            showingAllAppsDrawer = false
        }
        binding.searchInput.setText("")
        hideKeyboard()
        applyUserPreferences()
        filterAndRender("")
    }

    override fun onStart() {
        super.onStart()
        try { appWidgetHost.startListening() } catch (_: Exception) {}
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_HEADSET_PLUG)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(this, systemReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onStop() {
        super.onStop()
        try { appWidgetHost.stopListening() } catch (_: Exception) {}
        try { unregisterReceiver(systemReceiver) } catch (_: IllegalArgumentException) {}
    }

    override fun onDestroy() {
        val launcherApps = getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        launcherApps.unregisterCallback(launcherAppsCallback)
        super.onDestroy()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (handleThreeFingerSwipeDown(ev)) {
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun handleThreeFingerSwipeDown(ev: MotionEvent): Boolean {
        val pointerCount = ev.pointerCount
        val thresholdPx = 56f * resources.displayMetrics.density
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                threeFingerStartY = null
                threeFingerTriggered = false
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_MOVE -> {
                if (pointerCount >= 3 && !threeFingerTriggered) {
                    if (threeFingerStartY == null) {
                        threeFingerStartY = averageY(ev, 3)
                    } else {
                        val currentY = averageY(ev, 3)
                        if (currentY - (threeFingerStartY ?: currentY) > thresholdPx) {
                            threeFingerTriggered = true
                            executeGestureAction(prefs.threeFingerSwipeDownAction)
                            return true
                        }
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (pointerCount - 1 < 3) {
                    threeFingerStartY = null
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                threeFingerStartY = null
                threeFingerTriggered = false
            }
        }
        return false
    }

    private fun averageY(ev: MotionEvent, count: Int): Float {
        var sum = 0f
        val n = minOf(count, ev.pointerCount)
        for (i in 0 until n) {
            sum += ev.getY(i)
        }
        return sum / n.coerceAtLeast(1)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            !binding.searchInput.text.isNullOrEmpty() -> {
                binding.searchInput.setText("")
                hideKeyboard()
            }
            showingAllAppsDrawer && prefs.cleanHomeOnlyUntilSwipe -> {
                showingAllAppsDrawer = false
                applyUserPreferences()
                filterAndRender("")
            }
        }
    }

    private fun setupDisplayCutoutAndInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            windowInsets
        }
    }

    private fun renderWidgetStack() {
        val ids = prefs.getWidgetIds()
        binding.widgetStackContainer.removeAllViews()
        if (ids.isEmpty()) {
            binding.widgetStackScroll.visibility = View.GONE
            return
        }
        binding.widgetStackScroll.visibility = View.VISIBLE
        val density = resources.displayMetrics.density
        val cardWidth = (resources.displayMetrics.widthPixels - (52 * density).toInt()).coerceAtLeast(240)
        val cardHeight = (130 * density).toInt()

        for (id in ids) {
            val info = appWidgetManager.getAppWidgetInfo(id) ?: continue
            val hostView = appWidgetHost.createView(applicationContext, id, info)
            hostView.setAppWidget(id, info)
            val lp = LinearLayout.LayoutParams(cardWidth, cardHeight).apply {
                marginEnd = (12 * density).toInt()
            }
            binding.widgetStackContainer.addView(hostView, lp)
        }
    }

    private fun setupRecyclerView() {
        layoutManager = LinearLayoutManager(this)
        adapter = AppListAdapter(
            repository = repository,
            scope = lifecycleScope,
            onAppClick = { app -> launchWithUsageBreaker(app) },
            onAppLongClick = { app -> showAppOptionsSheet(app) },
            onFolderClick = { folder -> showPopUpFolderSheet(folder) },
            onNotificationClick = { app -> showInlineReplyOrOpen(app) }
        )
        binding.appRecyclerView.apply {
            layoutManager = this@MainActivity.layoutManager
            adapter = this@MainActivity.adapter
            setHasFixedSize(false)
            itemAnimator = null
        }

        val swipeHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.RIGHT) {
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) = false
            override fun getSwipeDirs(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
                val pos = vh.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos >= currentItems.size) return 0
                val item = currentItems[pos]
                return if (item is LauncherListItem.AppItem && item.app.notificationCount > 0) ItemTouchHelper.RIGHT else 0
            }
            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                val pos = vh.bindingAdapterPosition
                if (pos in currentItems.indices) {
                    val item = currentItems[pos]
                    if (item is LauncherListItem.AppItem) {
                        MinimalNotificationListener.dismissForPackage(item.app.packageName)
                    }
                    adapter.notifyItemChanged(pos)
                }
            }
        })
        swipeHelper.attachToRecyclerView(binding.appRecyclerView)
    }

    private fun launchWithUsageBreaker(app: AppInfo) {
        hideKeyboard()
        if (!prefs.getUsageBreakerApps().contains(app.packageName)) {
            repository.launchApp(app.packageName, app.activityName)
            return
        }
        if (isFinishing || isDestroyed) return
        val dialog = AlertDialog.Builder(this)
            .setTitle("Take a breath before opening ${app.displayLabel}")
            .setMessage("Wait 5 seconds to confirm you really want to open this app.")
            .setPositiveButton("Open Now (5s)") { _, _ ->
                repository.launchApp(app.packageName, app.activityName)
            }
            .setNegativeButton("Stay Focused", null)
            .create()

        dialog.setOnShowListener {
            val btn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            btn.isEnabled = false
            val timer = object : CountDownTimer(5000, 500) {
                override fun onTick(ms: Long) {
                    val secs = ((ms + 999) / 1000).coerceAtLeast(1)
                    btn.text = "Wait (${secs}s)"
                }
                override fun onFinish() {
                    btn.text = "Open ${app.displayLabel}"
                    btn.isEnabled = true
                }
            }.start()
            dialog.setOnDismissListener { timer.cancel() }
        }
        dialog.show()
    }

    private fun showInlineReplyOrOpen(app: AppInfo) {
        if (!MinimalNotificationListener.canReply(app.packageName)) {
            launchWithUsageBreaker(app)
            return
        }
        val input = EditText(this).apply { hint = "Type reply…" }
        AlertDialog.Builder(this)
            .setTitle("Reply to ${app.displayLabel}")
            .setMessage(app.notificationPreview ?: "")
            .setView(input)
            .setPositiveButton("Send") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isNotEmpty()) {
                    val sent = MinimalNotificationListener.sendInlineReply(this, app.packageName, text)
                    Toast.makeText(this, if (sent) "Reply sent" else "Could not send reply", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("Open App") { _, _ -> launchWithUsageBreaker(app) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setupSearch() {
        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim().orEmpty()
                binding.clearSearchBtn.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                filterAndRender(query)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.clearSearchBtn.setOnClickListener {
            binding.searchInput.setText("")
            hideKeyboard()
        }

        binding.searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val firstApp = currentItems.filterIsInstance<LauncherListItem.AppItem>().firstOrNull()
                if (firstApp != null) launchWithUsageBreaker(firstApp.app)
                else {
                    val q = binding.searchInput.text?.toString()?.trim().orEmpty()
                    if (q.isNotEmpty()) openWebSearch(q)
                }
                true
            } else false
        }
    }

    private fun setupAlphabetScroller() {
        binding.alphabetScroller.onLetterSelected = { letter, isTouching ->
            if (isTouching && letter.isNotEmpty()) {
                binding.letterBubble.visibility = View.VISIBLE
                binding.letterBubble.text = letter
                scrollToLetter(letter)
            } else {
                binding.letterBubble.visibility = View.GONE
            }
        }
        binding.alphabetScroller.onDoubleTapLock = { handleDoubleTapGesture() }
    }

    private fun scrollToLetter(letter: String) {
        if (letter == "★") {
            layoutManager.scrollToPositionWithOffset(0, 0)
            return
        }
        val targetIndex = currentItems.indexOfFirst { item ->
            item is LauncherListItem.AppItem && !item.app.isFavorite &&
                item.app.displayLabel.uppercase().startsWith(letter)
        }
        if (targetIndex >= 0) {
            layoutManager.scrollToPositionWithOffset(targetIndex, 0)
        } else {
            val nextIndex = currentItems.indexOfFirst { item ->
                item is LauncherListItem.AppItem && !item.app.isFavorite &&
                    item.app.displayLabel.uppercase() >= letter
            }
            if (nextIndex >= 0) layoutManager.scrollToPositionWithOffset(nextIndex, 0)
        }
    }

    private fun setupMediaControls() {
        binding.btnMediaPlayPause.setOnClickListener { MinimalNotificationListener.togglePlayPause() }
        binding.btnMediaNext.setOnClickListener { MinimalNotificationListener.skipNext() }
        binding.btnMediaPrev.setOnClickListener { MinimalNotificationListener.skipPrevious() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures() {
        gestureDetector = GestureDetectorCompat(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    handleDoubleTapGesture()
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    executeGestureAction(prefs.longPressEmptyAction)
                }

                override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                    if (e1 == null || e2.pointerCount >= 3) return false
                    val dy = e2.y - e1.y
                    val dx = e2.x - e1.x
                    if (abs(dy) > abs(dx) && abs(dy) > 120) {
                        if (dy > 0 && abs(velocityY) > 300) {
                            if (touchStartedInRecyclerView && binding.appRecyclerView.canScrollVertically(-1)) {
                                return false
                            }
                            handleSwipeDownGesture()
                            return true
                        } else if (dy < 0 && abs(velocityY) > 300) {
                            if (touchStartedInRecyclerView && binding.appRecyclerView.canScrollVertically(1)) {
                                return false
                            }
                            if (touchStartedInRecyclerView && showingAllAppsDrawer &&
                                prefs.swipeUpAction == PrefsManager.GESTURE_ALL_APPS
                            ) {
                                return false
                            }
                            handleSwipeUpGesture()
                            return true
                        }
                    }
                    return false
                }
            }
        )

        val touchListener = View.OnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                touchStartedInRecyclerView = view.id == R.id.appRecyclerView
            }
            gestureDetector.onTouchEvent(event)
            false
        }

        binding.headerContainer.setOnTouchListener(touchListener)
        binding.appRecyclerView.setOnTouchListener(touchListener)
        binding.rootContainer.setOnTouchListener(touchListener)
    }

    private fun executeGestureAction(action: Int) {
        when (action) {
            PrefsManager.GESTURE_LOCK -> triggerLockScreen()
            PrefsManager.GESTURE_NOTIFS -> expandNotificationShade()
            PrefsManager.GESTURE_SCREENSHOT -> triggerScreenshot()
            PrefsManager.GESTURE_ALL_APPS -> toggleAllAppsDrawer()
            PrefsManager.GESTURE_SEARCH -> focusSearch()
            PrefsManager.GESTURE_QUICK_SETTINGS -> expandQuickSettings()
            PrefsManager.GESTURE_RECENTS -> openRecentsScreen()
            PrefsManager.GESTURE_SETTINGS -> startActivity(Intent(this, SettingsActivity::class.java))
            PrefsManager.GESTURE_NONE -> Unit
        }
    }

    private fun handleDoubleTapGesture() {
        executeGestureAction(prefs.doubleTapAction)
    }

    private fun handleSwipeDownGesture() {
        executeGestureAction(prefs.swipeDownAction)
    }

    private fun handleSwipeUpGesture() {
        executeGestureAction(prefs.swipeUpAction)
    }

    private fun toggleAllAppsDrawer() {
        showingAllAppsDrawer = !showingAllAppsDrawer
        applyUserPreferences()
        filterAndRender(binding.searchInput.text?.toString()?.trim().orEmpty())
        Toast.makeText(
            this,
            if (showingAllAppsDrawer) "All Apps" else "Home Apps",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun triggerScreenshot() {
        val acc = MinimalAccessibilityService.instance?.get()
        val ok = acc?.takeScreenshotAction() == true
        if (!ok) {
            Toast.makeText(
                this,
                "Enable Accessibility in Settings for Screenshot & Lock gestures",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun triggerLockScreen() {
        val locked = MinimalAccessibilityService.instance?.get()?.lockScreen() == true
        if (!locked) {
            Toast.makeText(this, "Enable Accessibility in Settings for Double-Tap Lock", Toast.LENGTH_SHORT).show()
        }
    }

    private fun expandQuickSettings() {
        val accHandled = MinimalAccessibilityService.instance?.get()?.openQuickSettings() == true
        if (!accHandled) {
            expandNotificationShade()
        }
    }

    private fun openRecentsScreen() {
        val accHandled = MinimalAccessibilityService.instance?.get()?.openRecents() == true
        if (!accHandled) {
            Toast.makeText(this, "Enable Accessibility in Settings for Recents gesture", Toast.LENGTH_SHORT).show()
        }
    }

    private fun expandNotificationShade() {
        val accHandled = MinimalAccessibilityService.instance?.get()?.openNotifications() == true
        if (!accHandled) {
            try {
                @SuppressLint("WrongConstant")
                val statusBarService = getSystemService("statusbar")
                val statusBarManager = Class.forName("android.app.StatusBarManager")
                statusBarManager.getMethod("expandNotificationsPanel").invoke(statusBarService)
            } catch (_: Exception) {}
        }
    }

    private fun focusSearch() {
        binding.searchBarContainer.visibility = View.VISIBLE
        binding.searchInput.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(binding.searchInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(binding.searchInput.windowToken, 0)
        binding.searchInput.clearFocus()
        if (!prefs.showSearchBar && binding.searchInput.text.isNullOrEmpty()) {
            binding.searchBarContainer.visibility = View.GONE
        }
    }

    private fun observeNotificationsAndMedia() {
        lifecycleScope.launch {
            MinimalNotificationListener.notificationsFlow.collectLatest { notifMap ->
                allApps = repository.loadApps(notifMap)
                filterAndRender(binding.searchInput.text?.toString()?.trim().orEmpty())
            }
        }

        lifecycleScope.launch {
            MinimalNotificationListener.mediaFlow.collectLatest { media ->
                if (media != null && prefs.inlineNotifications) {
                    binding.mediaCard.visibility = View.VISIBLE
                    binding.mediaTitle.text = media.title
                    binding.mediaArtist.text = media.artist
                    binding.btnMediaPlayPause.setImageResource(
                        if (media.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                    )
                } else {
                    binding.mediaCard.visibility = View.GONE
                }
            }
        }
    }

    private fun reloadApps() {
        lifecycleScope.launch {
            allApps = repository.loadApps(MinimalNotificationListener.notificationsFlow.value)
            filterAndRender(binding.searchInput.text?.toString()?.trim().orEmpty())
        }
    }

    private fun getHomeAppsCapped(): List<AppInfo> {
        val limit = prefs.homeAppCount.coerceIn(PrefsManager.MIN_HOME_APPS, PrefsManager.MAX_HOME_APPS)
        val pinned = allApps.filter { it.isFavorite }
        if (pinned.isNotEmpty()) {
            return pinned.take(limit)
        }
        // Default initial home apps when user hasn't manually pinned yet (up to configured limit 1..8)
        val preferredOrder = listOf(
            "com.phonepe.app",
            "com.android.dialer",
            "com.samsung.android.dialer",
            "com.google.android.dialer",
            "com.sec.android.gallery3d",
            "com.google.android.apps.photos",
            "com.sec.android.app.camera",
            "com.android.camera2",
            "com.whatsapp",
            "droom.sleepIfUCan",
            "com.google.android.googlequicksearchbox",
            "com.google.android.apps.youtube.music"
        )
        val ordered = ArrayList<AppInfo>(limit)
        for (pkg in preferredOrder) {
            if (ordered.size >= limit) break
            val found = allApps.firstOrNull { it.packageName == pkg }
            if (found != null && ordered.none { it.packageName == found.packageName }) {
                ordered.add(found)
            }
        }
        for (app in allApps) {
            if (ordered.size >= limit) break
            if (ordered.none { it.packageName == app.packageName }) {
                ordered.add(app)
            }
        }
        return ordered.take(limit)
    }

    private fun filterAndRender(query: String) {
        val items = ArrayList<LauncherListItem>()

        if (query.isEmpty()) {
            binding.quickActionBanner.visibility = View.GONE
            if (headphonesConnected) {
                val musicPkgs = prefs.getMusicApps()
                val musicApps = allApps.filter { musicPkgs.contains(it.packageName) }
                if (musicApps.isNotEmpty()) {
                    items.add(LauncherListItem.SectionHeader("HEADPHONES CONNECTED", "hdr_music"))
                    musicApps.forEach { items.add(LauncherListItem.AppItem(it)) }
                }
            }

            val folders = prefs.getFolders()
            if (showingAllAppsDrawer || !prefs.cleanHomeOnlyUntilSwipe) {
                val favs = allApps.filter { it.isFavorite }.take(prefs.homeAppCount)
                if (favs.isNotEmpty() || folders.isNotEmpty()) {
                    items.add(LauncherListItem.SectionHeader(getString(R.string.favorites_header), "hdr_fav"))
                    folders.forEach { items.add(LauncherListItem.FolderItem(it)) }
                    favs.forEach { items.add(LauncherListItem.AppItem(it)) }
                }
                items.add(LauncherListItem.SectionHeader(getString(R.string.all_apps_header), "hdr_all"))
                allApps.forEach { items.add(LauncherListItem.AppItem(it)) }
                binding.alphabetScroller.visibility = if (prefs.showAlphabetScroller) View.VISIBLE else View.GONE
            } else {
                // Clean home screen mode: folders + up to 8 home apps (1..8 limit)
                folders.forEach { items.add(LauncherListItem.FolderItem(it)) }
                getHomeAppsCapped().forEach { items.add(LauncherListItem.AppItem(it)) }
                binding.alphabetScroller.visibility = View.GONE
            }
        } else {
            val lower = query.lowercase()
            val matched = allApps.filter { it.displayLabel.lowercase().contains(lower) }
            matched.forEach { items.add(LauncherListItem.AppItem(it)) }
            binding.alphabetScroller.visibility = View.GONE

            val calc = evaluateMath(query)
            if (calc != null) {
                binding.quickActionBanner.visibility = View.VISIBLE
                binding.quickActionBanner.text = getString(R.string.calc_result, calc)
                binding.quickActionBanner.setOnClickListener(null)
            } else if (matched.isEmpty()) {
                binding.quickActionBanner.visibility = View.VISIBLE
                binding.quickActionBanner.text = getString(R.string.search_web, query)
                binding.quickActionBanner.setOnClickListener { openWebSearch(query) }
            } else {
                binding.quickActionBanner.visibility = View.GONE
            }
        }

        currentItems = items
        adapter.submitList(items)
    }

    private fun showPopUpFolderSheet(folder: PopUpFolder) {
        val folderApps = allApps.filter { folder.packages.contains(it.packageName) }
        if (folderApps.isEmpty()) {
            Toast.makeText(this, "Folder is empty", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = folderApps.map { it.displayLabel }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(folder.name)
            .setItems(labels) { _, which -> launchWithUsageBreaker(folderApps[which]) }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showAppOptionsSheet(app: AppInfo) {
        val dialog = BottomSheetDialog(this)
        val sheetBinding = LayoutAppOptionsSheetBinding.inflate(layoutInflater)
        dialog.setContentView(sheetBinding.root)

        sheetBinding.sheetAppTitle.text = app.displayLabel
        sheetBinding.actionFavorite.text =
            if (app.isFavorite) getString(R.string.unpin_favorite)
            else "${getString(R.string.pin_favorite)} (Max ${prefs.homeAppCount})"

        val shortcuts = repository.getAppShortcuts(app.packageName)
        sheetBinding.shortcutsContainer.removeAllViews()
        for (shortcut in shortcuts) {
            val tv = TextView(this).apply {
                text = "↳ ${shortcut.shortLabel ?: shortcut.longLabel}"
                textSize = 14f
                setTextColor(ContextCompat.getColor(context, R.color.accent_teal))
                setPadding(0, 20, 0, 20)
                setOnClickListener {
                    dialog.dismiss()
                    repository.startShortcut(shortcut)
                }
            }
            sheetBinding.shortcutsContainer.addView(tv)
        }

        sheetBinding.actionFavorite.setOnClickListener {
            if (!app.isFavorite && prefs.getFavorites().size >= prefs.homeAppCount) {
                Toast.makeText(
                    this,
                    "Home limit is ${prefs.homeAppCount}. Unpin one or increase limit in Settings.",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                prefs.toggleFavorite(app.packageName)
                reloadApps()
            }
            dialog.dismiss()
        }
        sheetBinding.actionRename.setOnClickListener {
            dialog.dismiss()
            showRenameDialog(app)
        }
        sheetBinding.actionHide.setOnClickListener {
            prefs.hideApp(app.packageName)
            dialog.dismiss()
            reloadApps()
        }
        sheetBinding.actionAppInfo.setOnClickListener {
            dialog.dismiss()
            repository.openAppInfo(app.packageName)
        }
        sheetBinding.actionUninstall.setOnClickListener {
            dialog.dismiss()
            repository.uninstallApp(app.packageName)
        }
        sheetBinding.actionOpenSettings.setOnClickListener {
            dialog.dismiss()
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        dialog.show()
    }

    private fun showRenameDialog(app: AppInfo) {
        val input = EditText(this).apply {
            setText(app.displayLabel)
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("Rename ${app.originalLabel}")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                prefs.setCustomName(app.packageName, input.text.toString())
                reloadApps()
            }
            .setNegativeButton("Reset") { _, _ ->
                prefs.setCustomName(app.packageName, null)
                reloadApps()
            }
            .show()
    }

    private fun applyUserPreferences() {
        val accent = try { Color.parseColor(prefs.accentColorHex) } catch (_: Exception) { Color.parseColor("#4DD0E1") }
        adapter.accentColor = accent
        adapter.iconMode = prefs.iconMode
        adapter.iconSizeDp = prefs.iconSizeDp
        adapter.textSizeSp = prefs.textSizeSp
        adapter.showInlineNotifications = prefs.inlineNotifications

        val isLight = prefs.themeMode == PrefsManager.THEME_LIGHT
        adapter.isLightTheme = isLight

        val typeface = when (prefs.fontStyle) {
            PrefsManager.FONT_MONO -> Typeface.MONOSPACE
            PrefsManager.FONT_SERIF -> Typeface.SERIF
            else -> Typeface.SANS_SERIF
        }
        adapter.appTypeface = typeface

        when (prefs.clockStyle) {
            PrefsManager.CLOCK_BOLD -> {
                binding.clockView.textSize = 48f
                binding.clockView.setTypeface(typeface, Typeface.BOLD)
            }
            PrefsManager.CLOCK_COMPACT -> {
                binding.clockView.textSize = 32f
                binding.clockView.setTypeface(typeface, Typeface.NORMAL)
            }
            else -> {
                binding.clockView.textSize = 46f
                binding.clockView.typeface = if (prefs.fontStyle == PrefsManager.FONT_SANS) {
                    Typeface.create("sans-serif-light", Typeface.NORMAL)
                } else typeface
            }
        }

        when (prefs.themeMode) {
            PrefsManager.THEME_WALLPAPER ->
                binding.rootContainer.setBackgroundColor(ContextCompat.getColor(this, R.color.wallpaper_scrim))
            PrefsManager.THEME_LIGHT ->
                binding.rootContainer.setBackgroundColor(ContextCompat.getColor(this, R.color.light_bg))
            else ->
                binding.rootContainer.setBackgroundColor(ContextCompat.getColor(this, R.color.amoled_black))
        }

        val primaryText = ContextCompat.getColor(
            this, if (isLight) R.color.text_primary_light else R.color.text_primary_dark
        )
        val secondaryText = ContextCompat.getColor(
            this, if (isLight) R.color.text_secondary_light else R.color.text_secondary_dark
        )
        binding.clockView.setTextColor(primaryText)
        binding.dateBatteryText.setTextColor(secondaryText)
        binding.btnSettings.setColorFilter(secondaryText)
        binding.calendarAgendaText.setTextColor(accent)
        binding.searchInput.setTextColor(primaryText)
        binding.searchInput.setHintTextColor(secondaryText)
        binding.alphabetScroller.setTextColor(secondaryText)
        binding.alphabetScroller.setAccentColor(accent)
        (binding.letterBubble.background as? GradientDrawable)?.setColor(accent)
        binding.searchBarContainer.visibility = if (prefs.showSearchBar) View.VISIBLE else View.GONE

        val controller = WindowInsetsControllerCompat(window, binding.root)
        controller.isAppearanceLightStatusBars = isLight
        controller.isAppearanceLightNavigationBars = isLight
        if (prefs.hideStatusBar) {
            controller.hide(WindowInsetsCompat.Type.statusBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.statusBars())
        }

        val set = ConstraintSet()
        set.clone(binding.rootContainer)
        set.clear(R.id.alphabetScroller, ConstraintSet.START)
        set.clear(R.id.alphabetScroller, ConstraintSet.END)
        set.clear(R.id.letterBubble, ConstraintSet.START)
        set.clear(R.id.letterBubble, ConstraintSet.END)

        val density = resources.displayMetrics.density
        binding.alphabetScroller.isLeftHanded = prefs.leftHanded
        if (!showingAllAppsDrawer && prefs.cleanHomeOnlyUntilSwipe) {
            binding.appRecyclerView.setPadding((20 * density).toInt(), (12 * density).toInt(), (20 * density).toInt(), (24 * density).toInt())
        } else if (!prefs.showAlphabetScroller) {
            binding.appRecyclerView.setPadding((20 * density).toInt(), (8 * density).toInt(), (20 * density).toInt(), (24 * density).toInt())
        } else if (prefs.leftHanded) {
            set.connect(R.id.alphabetScroller, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START, (4 * density).toInt())
            set.connect(R.id.letterBubble, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START, (64 * density).toInt())
            binding.appRecyclerView.setPadding((52 * density).toInt(), (8 * density).toInt(), (20 * density).toInt(), (24 * density).toInt())
        } else {
            set.connect(R.id.alphabetScroller, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END, (4 * density).toInt())
            set.connect(R.id.letterBubble, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END, (64 * density).toInt())
            binding.appRecyclerView.setPadding((20 * density).toInt(), (8 * density).toInt(), (52 * density).toInt(), (24 * density).toInt())
        }
        set.applyTo(binding.rootContainer)
    }

    private fun updateDateAndBattery() {
        val dateStr = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date())
        binding.dateBatteryText.text = if (batteryPct >= 0) "$dateStr, $batteryPct%" else dateStr
    }

    private fun refreshCalendarAgenda() {
        if (!prefs.showCalendarAgenda) {
            binding.calendarAgendaText.visibility = View.GONE
            return
        }
        lifecycleScope.launch {
            val nextEvent = repository.getNextCalendarEvent()
            if (nextEvent != null) {
                binding.calendarAgendaText.text = nextEvent
                binding.calendarAgendaText.visibility = View.VISIBLE
            } else {
                binding.calendarAgendaText.visibility = View.GONE
            }
        }
    }

    private fun openCalendarApp() {
        try {
            val builder = CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
            startActivity(Intent(Intent.ACTION_VIEW).setData(builder.build()))
        } catch (_: Exception) {}
    }

    private fun openWebSearch(query: String) {
        try {
            val url = "https://www.google.com/search?q=" + Uri.encode(query)
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show()
        }
    }

    private fun evaluateMath(expr: String): String? {
        val clean = expr.replace(" ", "")
        if (clean.isEmpty() || !clean.any { it in "+-*/" }) return null
        if (!clean.all { it.isDigit() || it in "+-*/.()" }) return null
        return try {
            val result = object : Any() {
                var pos = -1
                var ch = 0
                fun nextChar() { ch = if (++pos < clean.length) clean[pos].code else -1 }
                fun eat(charToEat: Int): Boolean { if (ch == charToEat) { nextChar(); return true }; return false }
                fun parse(): Double { nextChar(); val x = parseExpression(); if (pos < clean.length) throw RuntimeException(); return x }
                fun parseExpression(): Double {
                    var x = parseTerm()
                    while (true) {
                        when { eat('+'.code) -> x += parseTerm(); eat('-'.code) -> x -= parseTerm(); else -> return x }
                    }
                }
                fun parseTerm(): Double {
                    var x = parseFactor()
                    while (true) {
                        when { eat('*'.code) -> x *= parseFactor(); eat('/'.code) -> x /= parseFactor(); else -> return x }
                    }
                }
                fun parseFactor(): Double {
                    if (eat('+'.code)) return parseFactor()
                    if (eat('-'.code)) return -parseFactor()
                    val startPos = pos
                    val x: Double
                    if (eat('('.code)) {
                        x = parseExpression()
                        if (!eat(')'.code)) throw RuntimeException()
                    } else if (ch in '0'.code..'9'.code || ch == '.'.code) {
                        while (ch in '0'.code..'9'.code || ch == '.'.code) nextChar()
                        x = clean.substring(startPos, pos).toDouble()
                    } else throw RuntimeException()
                    return x
                }
            }.parse()
            if (result.isInfinite() || result.isNaN()) null
            else if (result % 1.0 == 0.0) result.toLong().toString()
            else String.format(Locale.US, "%.4f", result).trimEnd('0').trimEnd('.')
        } catch (_: Exception) { null }
    }

    companion object {
        const val WIDGET_HOST_ID = 1024
    }
}
