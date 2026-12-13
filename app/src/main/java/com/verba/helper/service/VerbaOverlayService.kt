package com.verba.helper.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.verba.helper.R
import com.verba.helper.data.DataRepository
import com.verba.helper.model.HelperRule
import com.verba.helper.model.OverlayTab
import com.verba.helper.model.RuleBlock
import com.verba.helper.ui.MainActivity
import com.verba.helper.ui.ProjectionPermissionActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class VerbaOverlayService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var repo: DataRepository
    private lateinit var sounds: SoundService
    private lateinit var fraps: FrapsRecorder
    private val handler = Handler(Looper.getMainLooper())

    private var pillView: View? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var pillLabel: TextView? = null
    private var pillDot: View? = null

    private var panelRoot: FrameLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var headerTitle: TextView? = null
    private var hintText: TextView? = null
    private var searchInput: EditText? = null
    private var itemsContainer: LinearLayout? = null
    private var scrollView: ScrollView? = null
    private var snowView: SnowOverlayView? = null
    private var tabButtons: Map<OverlayTab, TextView> = emptyMap()

    private var currentTab: OverlayTab = OverlayTab.TEMPLATES
    private var selectedBlock: RuleBlock? = null
    private var isMenuOpen = false

    private val ticker = object : Runnable {
        override fun run() {
            updateRecordingUi()
            if (isMenuOpen && !repo.settings.value.liteMode) {
                snowView?.step()
            }
            val delay = when {
                fraps.isRecording -> 500L
                isMenuOpen && !repo.settings.value.liteMode -> 33L
                else -> 1000L
            }
            handler.postDelayed(this, delay)
        }
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        repo = DataRepository.get(this)
        sounds = SoundService(this)
        fraps = FrapsRecorder(this)

        createNotificationChannel()
        startForegroundCompat(isMediaProjection = false)
        showFloatingPill()
        _isRunning.value = true
        handler.post(ticker)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_FRAPS -> {
                val code = intent.getIntExtra(EXTRA_RESULT_CODE, -1)
                @Suppress("DEPRECATION")
                val data: Intent? = intent.getParcelableExtra(EXTRA_RESULT_DATA)
                if (code != -1 && data != null) {
                    startForegroundCompat(isMediaProjection = true)
                    val s = repo.settings.value
                    val res = fraps.start(code, data, s.recordingFps, s.recordingBitrateMbps, s.recordMicAudio)
                    if (res.isSuccess) {
                        _isRecording.value = true
                        sounds.play(UiSound.TOGGLE_ON, 0.6f)
                        Toast.makeText(this, "Фрапс: запис розпочато", Toast.LENGTH_SHORT).show()
                        updateRecordingUi()
                        if (isMenuOpen && currentTab == OverlayTab.FRAPS) renderCurrentTab()
                    } else {
                        sounds.play(UiSound.ERROR, 0.6f)
                        Toast.makeText(
                            this,
                            "Помилка Фрапсу: ${res.exceptionOrNull()?.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
            ACTION_STOP_FRAPS -> stopFrapsRecording()
            ACTION_REFRESH_UI -> {
                refreshPillStyle()
                if (isMenuOpen) {
                    closeMenu(playSound = false)
                    openMenu()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (fraps.isRecording) {
            fraps.stop()
            _isRecording.value = false
        }
        pillView?.let { runCatching { wm.removeView(it) } }
        panelRoot?.let { runCatching { wm.removeView(it) } }
        sounds.release()
        _isRunning.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat(isMediaProjection: Boolean) {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val type = if (isMediaProjection) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(NOTIF_ID, notification, type)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Verba Helper Overlay",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Швидке меню адміністратора поверх гри"
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VerbaOverlayService::class.java).apply { action = ACTION_STOP_SERVICE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val status = if (fraps.isRecording) "Активний · Йде запис Фрапс" else "Активний поверх ігор"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_verba_launcher)
            .setContentTitle("Verba Helper")
            .setContentText(status)
            .setContentIntent(openIntent)
            .addAction(0, "Зупинити", stopIntent)
            .setOngoing(true)
            .build()
    }

    private fun showFloatingPill() {
        val scale = repo.settings.value.floatingPillScale.coerceIn(0.75f, 1.4f)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12 * scale), dp(8 * scale), dp(14 * scale), dp(8 * scale))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60E1A2B"))
                cornerRadius = dpF(22f * scale)
                setStroke(dp(1.2f), Color.parseColor("#887FD4FF"))
            }
            elevation = dpF(8f)
        }

        val dot = View(this).apply {
            val sz = dp(9 * scale)
            layoutParams = LinearLayout.LayoutParams(sz, sz).apply {
                marginEnd = dp(6 * scale)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E5485D"))
            }
            visibility = View.GONE
        }

        val label = TextView(this).apply {
            text = "❄ Verba"
            setTextColor(Color.parseColor("#EAF6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * scale)
            paint.isFakeBoldText = true
        }

        container.addView(dot)
        container.addView(label)
        pillDot = dot
        pillLabel = label
        pillView = container

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16f)
            y = dp(120f)
        }
        pillParams = params

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var startX = 0
        var startY = 0
        var downRawX = 0f
        var downRawY = 0f
        var dragging = false

        container.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downRawX).toInt()
                    val dy = (ev.rawY - downRawY).toInt()
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        params.x = startX + dx
                        params.y = startY + dy
                        wm.updateViewLayout(container, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        toggleMenu()
                    }
                    true
                }
                else -> false
            }
        }

        wm.addView(container, params)
    }

    private fun refreshPillStyle() {
        val pv = pillView ?: return
        val pp = pillParams ?: return
        runCatching { wm.removeView(pv) }
        pillView = null
        showFloatingPill()
        pillParams?.let {
            it.x = pp.x
            it.y = pp.y
            pillView?.let { v -> wm.updateViewLayout(v, it) }
        }
        updateRecordingUi()
    }

    private fun toggleMenu() {
        if (isMenuOpen) closeMenu(playSound = true) else openMenu()
    }

    private fun openMenu() {
        if (isMenuOpen) return
        isMenuOpen = true
        sounds.play(UiSound.OPEN, 0.5f)

        val settings = repo.settings.value
        val dm = resources.displayMetrics
        val maxW = min((dm.widthPixels * settings.overlayWidthPercent).toInt(), dp(430f))
        val maxH = min((dm.heightPixels * settings.overlayHeightPercent).toInt(), dp(540f))

        val root = FrameLayout(this).apply {
            val alphaInt = (settings.overlayOpacity.coerceIn(0.65f, 1.0f) * 255).toInt()
            background = GradientDrawable().apply {
                setColor(Color.argb(alphaInt, 14, 26, 43))
                cornerRadius = dpF(20f)
                setStroke(dp(1.2f), Color.parseColor("#667FD4FF"))
            }
            elevation = dpF(16f)
            clipToOutline = true
        }

        val snow = SnowOverlayView(this).apply {
            visibility = if (settings.liteMode) View.GONE else View.VISIBLE
        }
        snowView = snow
        root.addView(snow, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val snowCap = SnowCapView(this)
        root.addView(snowCap, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(18f)))

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(20f), dp(14f), dp(12f))
        }

        // Top Header Row
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8f))
        }
        val titleTv = TextView(this).apply {
            text = "Шаблони"
            setTextColor(Color.parseColor("#EAF6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            paint.isFakeBoldText = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerTitle = titleTv

        val closeBtn = TextView(this).apply {
            text = "✕"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#EAF6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CC17283F"))
                cornerRadius = dpF(10f)
                setStroke(dp(1f), Color.parseColor("#447FD4FF"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(38f), dp(36f))
            setOnClickListener { closeMenu(playSound = true) }
        }
        headerRow.addView(titleTv)
        headerRow.addView(closeBtn)
        content.addView(headerRow)

        // 3 Quick Tabs: Шаблони | Правила | Фрапс
        val tabsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(8f))
        }
        val tTemplates = makeTabButton("Шаблони", OverlayTab.TEMPLATES)
        val tRules = makeTabButton("Правила", OverlayTab.RULES)
        val tFraps = makeTabButton("Фрапс", OverlayTab.FRAPS)
        tabButtons = mapOf(
            OverlayTab.TEMPLATES to tTemplates,
            OverlayTab.RULES to tRules,
            OverlayTab.FRAPS to tFraps
        )
        tabsRow.addView(tTemplates)
        tabsRow.addView(tRules)
        tabsRow.addView(tFraps)
        content.addView(tabsRow)

        // Search box (with smart focus toggle for keyboard)
        val search = EditText(this).apply {
            hint = "Пошук за текстом або пунктом..."
            setHintTextColor(Color.parseColor("#7895AE"))
            setTextColor(Color.parseColor("#EAF6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isSingleLine = true
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0C1725"))
                cornerRadius = dpF(10f)
                setStroke(dp(1f), Color.parseColor("#34536C"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6f) }

            setOnClickListener { enableKeyboardFocus(this) }
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) enableKeyboardFocus(this)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    renderCurrentTab()
                }
            })
        }
        searchInput = search
        content.addView(search)

        // Hint line
        val hintTv = TextView(this).apply {
            text = "Натисніть на картку, щоб скопіювати"
            setTextColor(Color.parseColor("#8AA3BF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(2f), 0, 0, dp(6f))
        }
        hintText = hintTv
        content.addView(hintTv)

        // Scrollable items list
        val sv = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            isVerticalScrollBarEnabled = true
        }
        val listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        sv.addView(listLayout)
        scrollView = sv
        itemsContainer = listLayout
        content.addView(sv)

        root.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        panelRoot = root

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            maxW,
            maxH,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }
        panelParams = params
        wm.addView(root, params)

        root.alpha = 0f
        root.scaleX = 0.93f
        root.scaleY = 0.93f
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start()

        renderCurrentTab()
    }

    private fun enableKeyboardFocus(edit: EditText) {
        val root = panelRoot ?: return
        val lp = panelParams ?: return
        if ((lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0) {
            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            wm.updateViewLayout(root, lp)
        }
        edit.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun disableKeyboardFocus() {
        val root = panelRoot ?: return
        val lp = panelParams ?: return
        searchInput?.let {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(it.windowToken, 0)
            it.clearFocus()
        }
        if ((lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0) {
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            wm.updateViewLayout(root, lp)
        }
    }

    private fun closeMenu(playSound: Boolean) {
        if (!isMenuOpen) return
        isMenuOpen = false
        if (playSound) sounds.play(UiSound.CLOSE, 0.45f)
        disableKeyboardFocus()
        val root = panelRoot
        panelRoot = null
        panelParams = null
        root?.animate()?.alpha(0f)?.scaleX(0.93f)?.scaleY(0.93f)?.setDuration(130)?.withEndAction {
            runCatching { wm.removeView(root) }
        }?.start()
    }

    private fun makeTabButton(label: String, tab: OverlayTab): TextView {
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            paint.isFakeBoldText = true
            setPadding(dp(6f), dp(10f), dp(6f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = if (tab != OverlayTab.FRAPS) dp(6f) else 0
            }
            setOnClickListener {
                sounds.play(UiSound.CLICK, 0.4f)
                selectedBlock = null
                currentTab = tab
                if (!searchInput?.text.isNullOrEmpty()) {
                    searchInput?.setText("")
                } else {
                    renderCurrentTab()
                }
                disableKeyboardFocus()
            }
        }
    }

    private fun renderCurrentTab() {
        val container = itemsContainer ?: return
        container.removeAllViews()
        scrollView?.scrollTo(0, 0)

        tabButtons.forEach { (tab, btn) ->
            val active = tab == currentTab
            btn.setTextColor(Color.parseColor(if (active) "#0E1A2B" else "#F2F8FF"))
            btn.background = GradientDrawable().apply {
                setColor(Color.parseColor(if (active) "#7FD4FF" else "#CC17283F"))
                cornerRadius = dpF(11f)
            }
        }

        val query = searchInput?.text?.toString()?.trim().orEmpty()
        val words = query.split(Regex("\\s+")).filter { it.isNotBlank() }

        searchInput?.visibility = if (currentTab == OverlayTab.FRAPS) View.GONE else View.VISIBLE

        if (words.isNotEmpty() && currentTab != OverlayTab.FRAPS) {
            renderSearchResults(words)
            return
        }

        when (currentTab) {
            OverlayTab.TEMPLATES -> {
                headerTitle?.text = "Шаблони"
                hintText?.text = "Натисніть на шаблон, щоб скопіювати у буфер"
                val list = repo.templates.value
                if (list.isEmpty()) {
                    addEmptyHint("Шаблонів ще немає. Додайте їх у головному додатку.")
                } else {
                    list.forEach { tpl ->
                        addCardRow(tpl.t, tpl.x, null) { card ->
                            copyAndFeedback(tpl.x, card)
                        }
                    }
                }
            }
            OverlayTab.RULES -> {
                val block = selectedBlock
                if (block == null) {
                    headerTitle?.text = "Правила"
                    hintText?.text = "Оберіть розділ або скористайтесь пошуком"
                    repo.blocks.value.forEach { b ->
                        addCardRow("${b.icon} ${b.name}", "Пунктів: ${b.rules.size}", null) {
                            sounds.play(UiSound.CLICK, 0.4f)
                            selectedBlock = b
                            renderCurrentTab()
                        }
                    }
                } else {
                    headerTitle?.text = block.name
                    hintText?.text = "Натисніть на правило, щоб скопіювати пункт і стягнення"
                    addCardRow("← Усі розділи", null, null) {
                        sounds.play(UiSound.CLICK, 0.4f)
                        selectedBlock = null
                        renderCurrentTab()
                    }
                    block.rules.forEach { r -> addRuleCard(r) }
                }
            }
            OverlayTab.FRAPS -> {
                headerTitle?.text = "Фрапс · Запис"
                val s = repo.settings.value
                val audioLabel = if (s.recordMicAudio) "Мікрофон увімк." else "Без звуку"
                hintText?.text = "Якість: ${s.recordingFps} FPS · ${s.recordingBitrateMbps} Мбіт/с · $audioLabel"

                val recording = fraps.isRecording
                val btnTitle = if (recording) "■ Зупинити запис (${formatDuration()})" else "● Почати запис екрана"
                val btnSub = if (recording) "Зберегти відео у Movies/VerbaHelper" else "Захоплення екрана гри поверх вікна"
                addCardRow(
                    title = btnTitle,
                    subtitle = btnSub,
                    highlightColor = if (recording) "#B23A48" else "#1B4666"
                ) {
                    if (fraps.isRecording) {
                        stopFrapsRecording()
                    } else {
                        requestFrapsStart()
                    }
                }

                val clipsCount = FrapsRecorder.listClips(this).size
                addCardRow(
                    title = "Збережені відео: $clipsCount",
                    subtitle = "Перегляд, поширення та налаштування FPS у додатку Verba Helper",
                    highlightColor = null
                ) {
                    closeMenu(playSound = false)
                    startActivity(Intent(this, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                }
            }
        }
    }

    private fun renderSearchResults(words: List<String>) {
        fun matches(text: String): Boolean = words.all { text.contains(it, ignoreCase = true) }

        if (currentTab == OverlayTab.TEMPLATES) {
            headerTitle?.text = "Шаблони · пошук"
            val found = repo.templates.value.filter { matches("${it.t} ${it.x}") }
            hintText?.text = if (found.isEmpty()) "Нічого не знайдено" else "Знайдено: ${found.size}"
            found.forEach { tpl ->
                addCardRow(tpl.t, tpl.x, null) { card -> copyAndFeedback(tpl.x, card) }
            }
        } else {
            headerTitle?.text = "Правила · пошук"
            val source = selectedBlock?.let { b -> b.rules.map { b to it } }
                ?: repo.blocks.value.flatMap { b -> b.rules.map { b to it } }
            val found = source.filter { (b, r) ->
                matches("${r.id} ${r.t} ${r.p.orEmpty()} ${r.sec.orEmpty()} ${b.name}")
            }.take(40)
            hintText?.text = if (found.isEmpty()) "Нічого не знайдено" else "Знайдено: ${found.size} (клік копіює)"
            found.forEach { (_, r) -> addRuleCard(r) }
        }
    }

    private fun addRuleCard(rule: HelperRule) {
        val punishment = rule.p?.takeIf { it.isNotBlank() }
        val copyText = "${rule.id}: ${rule.t}" + (if (punishment != null) "\nСтягнення: $punishment" else "")
        addCardRow(
            title = rule.id,
            subtitle = rule.t,
            punishmentText = punishment ?: "Стягнення: не вказано в базі",
            punishmentGold = punishment != null
        ) { card ->
            copyAndFeedback(copyText, card)
        }
    }

    private fun addCardRow(
        title: String,
        subtitle: String?,
        punishmentText: String? = null,
        punishmentGold: Boolean = false,
        highlightColor: String? = null,
        onClick: (LinearLayout) -> Unit
    ) {
        val container = itemsContainer ?: return
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13f), dp(11f), dp(13f), dp(11f))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(highlightColor ?: "#CC17283F"))
                cornerRadius = dpF(13f)
                setStroke(dp(1f), Color.parseColor("#2A7FD4FF"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(7f) }
        }

        val titleTv = TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#EAF6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            paint.isFakeBoldText = true
        }
        card.addView(titleTv)

        if (!subtitle.isNullOrBlank()) {
            val subTv = TextView(this).apply {
                text = subtitle
                setTextColor(Color.parseColor("#C6DDF0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                maxLines = 4
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(3f), 0, 0)
            }
            card.addView(subTv)
        }

        if (!punishmentText.isNullOrBlank()) {
            val punTv = TextView(this).apply {
                text = punishmentText
                setTextColor(Color.parseColor(if (punishmentGold) "#FFD48A" else "#8AA3BF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                paint.isFakeBoldText = punishmentGold
                setPadding(0, dp(4f), 0, 0)
            }
            card.addView(punTv)
        }

        card.setOnClickListener { onClick(card) }
        container.addView(card)
    }

    private fun addEmptyHint(msg: String) {
        val container = itemsContainer ?: return
        container.addView(TextView(this).apply {
            text = msg
            setTextColor(Color.parseColor("#8AA3BF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(8f), dp(16f), dp(8f), dp(16f))
        })
    }

    private fun copyAndFeedback(text: String, card: LinearLayout) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("VerbaHelper", text))
        sounds.play(UiSound.COPY, 0.55f)
        card.background = GradientDrawable().apply {
            setColor(Color.parseColor("#FF1F6B5C"))
            cornerRadius = dpF(13f)
            setStroke(dp(1f), Color.parseColor("#8ED8FF"))
        }
        hintText?.text = "✓ Скопійовано у буфер"
        if (repo.settings.value.autoCollapseOnCopy) {
            handler.postDelayed({ closeMenu(playSound = false) }, 190L)
        }
    }

    private fun requestFrapsStart() {
        closeMenu(playSound = false)
        startActivity(Intent(this, ProjectionPermissionActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    private fun stopFrapsRecording() {
        fraps.stop()
        _isRecording.value = false
        startForegroundCompat(isMediaProjection = false)
        sounds.play(UiSound.TOGGLE_OFF, 0.55f)
        Toast.makeText(this, "Фрапс: відео збережено в Movies/VerbaHelper", Toast.LENGTH_LONG).show()
        updateRecordingUi()
        if (isMenuOpen && currentTab == OverlayTab.FRAPS) renderCurrentTab()
    }

    private fun updateRecordingUi() {
        if (fraps.isRecording) {
            pillDot?.visibility = View.VISIBLE
            pillLabel?.text = formatDuration()
        } else {
            pillDot?.visibility = View.GONE
            pillLabel?.text = "❄ Verba"
        }
    }

    private fun formatDuration(): String {
        val sec = ((System.currentTimeMillis() - fraps.startedAtMs) / 1000L).coerceAtLeast(0L)
        val m = sec / 60
        val s = sec % 60
        return "%02d:%02d".format(m, s)
    }

    private fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
    private fun dpF(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    private class SnowCapView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EAF6FF")
            style = Paint.Style.FILL
        }
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            path.reset()
            path.moveTo(0f, h)
            path.lineTo(0f, 0f)
            path.lineTo(w, 0f)
            path.lineTo(w, h)
            path.cubicTo(w * 0.92f, h * 0.35f, w * 0.80f, h * 0.65f, w * 0.68f, h * 0.45f)
            path.cubicTo(w * 0.55f, h * 0.25f, w * 0.42f, h * 0.90f, w * 0.30f, h * 0.50f)
            path.cubicTo(w * 0.18f, h * 0.20f, w * 0.08f, h * 0.70f, 0f, h)
            path.close()
            canvas.drawPath(path, paint)
        }
    }

    private class SnowOverlayView(context: Context) : View(context) {
        private data class Flake(var x: Float, var y: Float, val r: Float, val speed: Float, val phase: Float, val alpha: Int)
        private val flakes = List(16) {
            Flake(
                x = Random.nextFloat(),
                y = Random.nextFloat(),
                r = 2f + Random.nextFloat() * 3.5f,
                speed = 0.004f + Random.nextFloat() * 0.006f,
                phase = Random.nextFloat() * 6.28f,
                alpha = 40 + Random.nextInt(80)
            )
        }
        private var time = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

        fun step() {
            time += 0.06f
            flakes.forEach {
                it.y += it.speed
                if (it.y > 1.02f) {
                    it.y = -0.02f
                    it.x = Random.nextFloat()
                }
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            flakes.forEach {
                paint.alpha = it.alpha
                val drawX = (it.x * w) + sin(time + it.phase) * 14f
                val drawY = it.y * h
                canvas.drawCircle(drawX, drawY, it.r, paint)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "verba_overlay_channel"
        const val NOTIF_ID = 1001
        const val ACTION_STOP_SERVICE = "com.verba.helper.STOP_SERVICE"
        const val ACTION_START_FRAPS = "com.verba.helper.START_FRAPS"
        const val ACTION_STOP_FRAPS = "com.verba.helper.STOP_FRAPS"
        const val ACTION_REFRESH_UI = "com.verba.helper.REFRESH_UI"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _isRecording = MutableStateFlow(false)
        val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()
    }
}
