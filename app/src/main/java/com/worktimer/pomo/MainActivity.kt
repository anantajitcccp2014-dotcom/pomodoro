package com.worktimer.pomo

import android.Manifest
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

class MainActivity : AppCompatActivity(), SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var projectButton: MaterialButton
    private lateinit var phaseText: TextView
    private lateinit var timerText: TextView
    private lateinit var cycleText: TextView
    private lateinit var messageText: TextView
    private lateinit var mainButton: MaterialButton
    private lateinit var skipButton: MaterialButton
    private lateinit var stopButton: MaterialButton
    private lateinit var todayText: TextView
    private lateinit var todayDetails: TextView
    private lateinit var weekText: TextView
    private lateinit var dailyProgress: LinearProgressIndicator
    private lateinit var bigGoalText: TextView
    private lateinit var bigProgress: LinearProgressIndicator
    private lateinit var bigGoalDetails: TextView
    private lateinit var root: View
    private lateinit var bowl: BowlView
    private lateinit var focusOverlay: View
    private lateinit var focusPhase: TextView
    private lateinit var focusBowl: BowlView
    private lateinit var focusTimer: TextView
    private lateinit var focusCycle: TextView

    private var focusMode = false
    private var bgColor = 0        // нижний цвет фона
    private var bgTop = 0          // верхний цвет фона (свечение фазы)
    private var bgTarget = 0
    private var amoled = false
    private var lastShift = 0L
    private lateinit var focusContent: View
    private val bgDrawable = android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, 0)
    )
    private var bgAnim: ValueAnimator? = null
    private lateinit var backCallback: OnBackPressedCallback

    private var workData: Map<LocalDate, Map<String, Long>> = emptyMap()
    private var pomoData: Map<LocalDate, Map<String, Int>> = emptyMap()
    private var keepingScreen = false
    private var idlePhrase = Phrases.start()
    private val ru: Locale = Locale.forLanguageTag("ru")

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        projectButton = findViewById(R.id.projectButton)
        phaseText = findViewById(R.id.phaseText)
        timerText = findViewById(R.id.timerText)
        cycleText = findViewById(R.id.cycleText)
        messageText = findViewById(R.id.messageText)
        mainButton = findViewById(R.id.mainButton)
        skipButton = findViewById(R.id.skipButton)
        stopButton = findViewById(R.id.stopButton)
        todayText = findViewById(R.id.todayText)
        todayDetails = findViewById(R.id.todayDetails)
        weekText = findViewById(R.id.weekText)
        dailyProgress = findViewById(R.id.dailyProgress)
        bigGoalText = findViewById(R.id.bigGoalText)
        bigProgress = findViewById(R.id.bigProgress)
        bigGoalDetails = findViewById(R.id.bigGoalDetails)
        root = findViewById(R.id.root)
        bowl = findViewById(R.id.bowl)
        focusOverlay = findViewById(R.id.focusOverlay)
        focusPhase = findViewById(R.id.focusPhase)
        focusBowl = findViewById(R.id.focusBowl)
        focusTimer = findViewById(R.id.focusTimer)
        focusCycle = findViewById(R.id.focusCycle)
        focusContent = findViewById(R.id.focusContent)

        bgColor = ContextCompat.getColor(this, R.color.bg_idle)
        bgTop = bgColor
        bgTarget = R.color.bg_idle
        root.background = bgDrawable
        amoled = Config.amoled(this)
        applyBg(bgTop, bgColor)
        timerText.setOnClickListener { setFocus(true) }
        bowl.setOnClickListener { setFocus(true) }
        focusOverlay.setOnClickListener { setFocus(false) }
        backCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = setFocus(false)
        }
        onBackPressedDispatcher.addCallback(this, backCallback)

        mainButton.setOnClickListener {
            val s = Engine.load(this)
            when {
                s.phase == Phase.IDLE || s.overtime -> Engine.startNext(this)
                s.running -> Engine.pause(this)
                else -> Engine.resume(this)
            }
            refreshData()
            render()
        }
        skipButton.setOnClickListener { Engine.skip(this); refreshData(); render() }
        stopButton.setOnClickListener { Engine.stop(this); refreshData(); render() }
        projectButton.setOnClickListener { chooseProject() }
        findViewById<MaterialButton>(R.id.settingsButton).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<MaterialButton>(R.id.addTimeButton).setOnClickListener { addTimeDialog() }
        findViewById<MaterialButton>(R.id.statsButton).setOnClickListener {
            startActivity(Intent(this, StatsActivity::class.java))
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        Engine.restore(this)
        idlePhrase = Phrases.start()
        if (Config.amoled(this) != amoled) bgTarget = 0 // тип экрана сменили — перекрасить
        if (focusMode) applyFocusBrightness(true)
        refreshData()
        Engine.prefs(this).registerOnSharedPreferenceChangeListener(this)
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        Engine.prefs(this).unregisterOnSharedPreferenceChangeListener(this)
        handler.removeCallbacks(ticker)
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        refreshData()
        render()
    }

    private fun refreshData() {
        workData = Stats.loadWork(this)
        pomoData = Stats.loadPomodoros(this)
    }

    // ---------------- отрисовка ----------------

    private fun render() {
        val now = System.currentTimeMillis()
        val s = Engine.load(this)
        val colorPhase = if (s.phase == Phase.IDLE) s.nextPhase else s.phase
        val color = ContextCompat.getColor(this, if (colorPhase.isBreak) R.color.rest else R.color.work)
        val onColor = ContextCompat.getColor(this, R.color.on_phase)
        val waiting = s.phase == Phase.IDLE || s.overtime

        renderProject()

        phaseText.text = when {
            s.phase == Phase.IDLE && s.cycle == 0 && s.nextPhase == Phase.WORK -> "Готов к работе"
            s.phase == Phase.IDLE -> "Дальше: " + Fmt.phaseName(s.nextPhase).lowercase(ru)
            s.overtime && s.phase == Phase.WORK -> "Время вышло · доработка"
            s.overtime -> "Перерыв затянулся"
            s.running -> Fmt.phaseName(s.phase)
            else -> Fmt.phaseName(s.phase) + " · пауза"
        }
        phaseText.setTextColor(color)

        timerText.text = when {
            s.overtime -> "+" + Fmt.timer(s.overtimeMs(now))
            s.phase == Phase.IDLE -> Fmt.timer(Engine.durationMs(this, s.nextPhase))
            else -> Fmt.timer(s.remaining(now))
        }
        timerText.setTextColor(color)
        timerText.alpha = if (s.running) 1f else 0.55f

        val cycles = Config.cycles(this)
        val longNow = s.phase == Phase.LONG_BREAK || (waiting && s.nextPhase == Phase.LONG_BREAK)
        val filled = if (s.cycle > 0 && s.cycle % cycles == 0 && longNow) cycles else s.cycle % cycles
        cycleText.text = "●".repeat(filled) + "○".repeat(cycles - filled)
        cycleText.setTextColor(color)

        messageText.text = when {
            s.phase == Phase.IDLE && s.nextPhase.isBreak ->
                "Пора на перерыв.\n" + s.tip.ifEmpty { Phrases.breakTip(s.nextPhase) }
            s.phase == Phase.IDLE && s.cycle > 0 -> s.tip.ifEmpty { "Пора за работу." }
            s.phase == Phase.IDLE -> idlePhrase
            s.overtime && s.phase == Phase.WORK ->
                "Можно доделать — это время засчитывается.\nНа перерыве: " + s.tip
            s.overtime -> s.tip
            !s.running -> "На паузе"
            s.phase == Phase.WORK -> s.tip + "\nзакончится в " + Fmt.clock(s.endAt)
            else -> s.tip + "\nперерыв до " + Fmt.clock(s.endAt)
        }

        mainButton.text = when {
            waiting -> if (s.nextPhase.isBreak) "Начать перерыв" else "Начать работу"
            s.running -> "Пауза"
            else -> "Продолжить"
        }
        // кнопка окрашена в цвет того, что она запустит
        val btnPhase = if (waiting) s.nextPhase else s.phase
        mainButton.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, if (btnPhase.isBreak) R.color.rest else R.color.work)
        )
        mainButton.setTextColor(onColor)
        skipButton.isEnabled = s.phase != Phase.IDLE && !s.overtime
        stopButton.isEnabled = s.phase != Phase.IDLE || s.cycle > 0

        // Цвет фона по фазе, чаша и режим «фокус»
        renderVisual(s, now, color)

        // Не гасить экран, пока таймер идёт (или открыт режим «фокус»).
        val keep = (s.running && Config.keepScreen(this)) || focusMode
        if (keep != keepingScreen) {
            if (keep) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            keepingScreen = keep
        }

        renderStats(s, now)
    }

    // ---------------- визуал: фон, чаша, фокус ----------------

    private fun renderVisual(s: TimerState, now: Long, color: Int) {
        val bgRes = when {
            s.phase == Phase.IDLE -> R.color.bg_idle
            !s.running -> R.color.bg_paused
            s.phase.isBreak -> R.color.bg_rest
            else -> R.color.bg_work
        }
        animateBg(bgRes)

        val progress = when {
            s.phase == Phase.IDLE -> 0f
            s.overtime -> 1f
            else -> {
                val d = Engine.durationMs(this, s.phase).coerceAtLeast(1L)
                1f - s.remaining(now).toFloat() / d
            }
        }
        val bowlColor = if (s.phase != Phase.IDLE && !s.running)
            ContextCompat.getColor(this, R.color.chart_text) else color
        val flowing = s.running && !s.overtime
        // на перерыве (и в ожидании перерыва) — песочные часы, в работе — чаша
        val hourglass = s.phase.isBreak || (s.phase == Phase.IDLE && s.nextPhase.isBreak)
        bowl.setState(progress, bowlColor, flowing, s.overtime, hourglass)

        if (focusMode) {
            focusPhase.text = phaseText.text
            focusPhase.setTextColor(color)
            focusTimer.text = timerText.text
            focusTimer.setTextColor(color)
            focusTimer.alpha = timerText.alpha
            focusCycle.text = cycleText.text
            focusCycle.setTextColor(color)
            focusBowl.setState(progress, bowlColor, flowing, s.overtime, hourglass)
            shiftAgainstBurnIn(now)
        }
    }

    /** Фон: сверху свечение цвета фазы, книзу уходит в тёмный (на OLED тёмное почти не тратит заряд). */
    private fun animateBg(res: Int) {
        if (res == bgTarget) return
        bgTarget = res
        amoled = Config.amoled(this)
        val (topRes, bottomRes) = if (amoled) {
            // AMOLED: свечение сверху, низ почти чёрный
            when (res) {
                R.color.bg_work -> R.color.bg_work_top to R.color.bg_work
                R.color.bg_rest -> R.color.bg_rest_top to R.color.bg_rest
                R.color.bg_paused -> R.color.bg_paused_top to R.color.bg_paused
                else -> R.color.bg_idle to R.color.bg_idle
            }
        } else {
            // обычный экран: цвет фазы на весь экран
            val c = when (res) {
                R.color.bg_work -> R.color.lcd_work
                R.color.bg_rest -> R.color.lcd_rest
                R.color.bg_paused -> R.color.lcd_paused
                else -> R.color.bg_idle
            }
            c to c
        }
        val fromTop = bgTop
        val fromBottom = bgColor
        val toTop = ContextCompat.getColor(this, topRes)
        val toBottom = ContextCompat.getColor(this, bottomRes)
        val ev = ArgbEvaluator()
        bgAnim?.cancel()
        bgAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700
            addUpdateListener {
                val f = it.animatedFraction
                applyBg(ev.evaluate(f, fromTop, toTop) as Int, ev.evaluate(f, fromBottom, toBottom) as Int)
            }
            start()
        }
    }

    private fun applyBg(top: Int, bottom: Int) {
        bgTop = top
        bgColor = bottom
        // свечение сверху, к середине экрана почти уходит в тёмный низ
        val mid = ArgbEvaluator().evaluate(0.75f, top, bottom) as Int
        bgDrawable.colors = intArrayOf(top, mid, bottom)
        // в «фокусе»: на AMOLED — чёрный фон, на обычном экране — цвет фазы
        focusOverlay.setBackgroundColor(
            if (amoled) ContextCompat.getColor(this, R.color.focus_bg) else bottom
        )
        @Suppress("DEPRECATION")
        window.statusBarColor = top
        @Suppress("DEPRECATION")
        window.navigationBarColor = bottom
    }

    private fun setFocus(on: Boolean) {
        if (focusMode == on) return
        focusMode = on
        backCallback.isEnabled = on
        val ctrl = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            focusOverlay.alpha = 0f
            focusOverlay.visibility = View.VISIBLE
            focusOverlay.animate().alpha(1f).setDuration(250).start()
            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctrl.hide(WindowInsetsCompat.Type.systemBars())
            lastShift = System.currentTimeMillis()
        } else {
            focusOverlay.animate().alpha(0f).setDuration(200)
                .withEndAction { focusOverlay.visibility = View.GONE }.start()
            ctrl.show(WindowInsetsCompat.Type.systemBars())
            focusContent.animate().translationX(0f).translationY(0f).setDuration(200).start()
        }
        applyFocusBrightness(on)
        render()
    }

    /** Яркость окна: в «фокусе» — заданная в настройках, иначе — как в системе. */
    private fun applyFocusBrightness(on: Boolean) {
        val lp = window.attributes
        lp.screenBrightness = if (on && Config.focusDim(this)) Config.focusBrightness(this) / 100f
        else android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
    }

    /** AMOLED: раз в минуту чуть сдвигаем картинку «фокуса», чтобы экран не выгорал. */
    private fun shiftAgainstBurnIn(now: Long) {
        if (!focusMode || !amoled || now - lastShift < 60_000L) return
        lastShift = now
        val r = 8f * resources.displayMetrics.density
        focusContent.animate()
            .translationX((Math.random().toFloat() * 2 - 1) * r)
            .translationY((Math.random().toFloat() * 2 - 1) * r)
            .setDuration(1500).start()
    }

    private fun renderProject() {
        val pr = Projects.current(this)
        val text = SpannableString("●  ${pr.name}  ▾")
        text.setSpan(ForegroundColorSpan(Projects.colorOf(pr)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        projectButton.text = text
    }

    private fun renderStats(s: TimerState, now: Long) {
        val workColor = ContextCompat.getColor(this, R.color.work)
        val restColor = ContextCompat.getColor(this, R.color.rest)
        val seg = Engine.liveSegment(s, now)
        val live = if (seg != null) Stats.split(seg.first, seg.second) else emptyMap()
        val currentId = Projects.currentId(this)

        fun day(d: LocalDate): Long = (workData[d]?.values?.sum() ?: 0L) + (live[d] ?: 0L)

        val today = LocalDate.now()
        val todayMs = day(today)
        val goal = Config.dailyGoalMin(this) * 60_000L
        if (goal > 0) {
            val done = todayMs >= goal
            todayText.text = "Сегодня: ${Fmt.duration(todayMs)} из ${Fmt.duration(goal)}" + if (done) "  ✓" else ""
            dailyProgress.visibility = View.VISIBLE
            dailyProgress.setIndicatorColor(if (done) restColor else workColor)
            dailyProgress.setProgressCompat((todayMs * 1000 / goal).coerceAtMost(1000L).toInt(), false)
        } else {
            todayText.text = "Сегодня: ${Fmt.duration(todayMs)}"
            dailyProgress.visibility = View.GONE
        }

        val pomos = pomoData[today]?.values?.sum() ?: 0
        val projects = Projects.all(this)
        val todayProject = (workData[today]?.get(currentId) ?: 0L) + (live[today] ?: 0L)
        todayDetails.text = buildString {
            append("гхатик: $pomos")
            if (projects.size > 1) append(" · «${Projects.current(this@MainActivity).name}»: ${Fmt.duration(todayProject)}")
        }

        var week = 0L
        var d = today.with(DayOfWeek.MONDAY)
        while (!d.isAfter(today)) {
            week += day(d)
            d = d.plusDays(1)
        }
        weekText.text = "Эта неделя: ${Fmt.duration(week)}"

        val bigHours = Config.bigGoalHours(this)
        if (bigHours > 0) {
            val all = workData.values.sumOf { it.values.sum() } + live.values.sum()
            val bigMs = bigHours * 3_600_000L
            bigGoalText.text = "Цель $bigHours часов"
            bigGoalText.visibility = View.VISIBLE
            bigProgress.visibility = View.VISIBLE
            bigGoalDetails.visibility = View.VISIBLE
            bigProgress.setIndicatorColor(restColor)
            bigProgress.setProgressCompat((all * 1000 / bigMs).coerceAtMost(1000L).toInt(), false)
            val left = (bigMs - all).coerceAtLeast(0L)
            bigGoalDetails.text = if (left == 0L) "Пройдено: ${Fmt.hours(all)} ч. Цель достигнута!"
            else "Пройдено ${Fmt.hours(all)} ч · осталось ${Fmt.hours(left)} ч"
        } else {
            bigGoalText.visibility = View.GONE
            bigProgress.visibility = View.GONE
            bigGoalDetails.visibility = View.GONE
        }
    }

    // ---------------- проекты ----------------

    private fun chooseProject() {
        val projects = Projects.all(this)
        val cur = Projects.currentId(this)
        val items = projects.map { (if (it.id == cur) "✓  " else "     ") + it.name } +
            listOf("＋  Новый проект", "✎  Переименовать или удалить")
        MaterialAlertDialogBuilder(this)
            .setTitle("Проект")
            .setItems(items.toTypedArray()) { _, which ->
                when {
                    which < projects.size -> Engine.switchProject(this, projects[which].id)
                    which == projects.size -> askName("Новый проект", "") { name ->
                        val p = Projects.add(this, name)
                        Engine.switchProject(this, p.id)
                    }
                    else -> manageProjects()
                }
            }
            .show()
    }

    private fun manageProjects() {
        val projects = Projects.all(this)
        MaterialAlertDialogBuilder(this)
            .setTitle("Какой проект изменить?")
            .setItems(projects.map { it.name }.toTypedArray()) { _, which ->
                val pr = projects[which]
                val actions = if (pr.id == Projects.MAIN) arrayOf("Переименовать")
                else arrayOf("Переименовать", "Удалить")
                MaterialAlertDialogBuilder(this)
                    .setTitle(pr.name)
                    .setItems(actions) { _, a ->
                        if (a == 0) {
                            askName("Новое название", pr.name) { name ->
                                Projects.rename(this, pr.id, name)
                                render()
                            }
                        } else {
                            confirmDelete(pr)
                        }
                    }
                    .show()
            }
            .show()
    }

    private fun confirmDelete(pr: Project) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Удалить «${pr.name}»?")
            .setMessage("Проект исчезнет из списка. Его время останется в общей статистике.")
            .setPositiveButton("Удалить") { _, _ ->
                if (Projects.currentId(this) == pr.id) Engine.switchProject(this, Projects.MAIN)
                Projects.delete(this, pr.id)
                render()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---------------- ручное добавление времени ----------------

    private fun addTimeDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_add_time, null)
        val edit = view.findViewById<EditText>(R.id.minutesEdit)
        val projectBtn = view.findViewById<MaterialButton>(R.id.addProjectButton)
        var project = Projects.currentId(this)

        fun bump(n: Int) {
            val cur = edit.text.toString().trim().toIntOrNull() ?: 0
            edit.setText((cur + n).coerceAtMost(24 * 60).toString())
            edit.setSelection(edit.text.length)
        }
        view.findViewById<MaterialButton>(R.id.plus5).setOnClickListener { bump(5) }
        view.findViewById<MaterialButton>(R.id.plus10).setOnClickListener { bump(10) }

        fun showProject() {
            val pr = Projects.all(this).firstOrNull { it.id == project } ?: Projects.current(this)
            val text = SpannableString("●  Проект: ${pr.name}  ▾")
            text.setSpan(ForegroundColorSpan(Projects.colorOf(pr)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            projectBtn.text = text
        }
        showProject()
        projectBtn.setOnClickListener {
            val list = Projects.all(this)
            MaterialAlertDialogBuilder(this)
                .setTitle("Проект")
                .setItems(list.map { it.name }.toTypedArray()) { _, i ->
                    project = list[i].id
                    showProject()
                }
                .show()
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("Добавить время за сегодня")
            .setView(view)
            .setPositiveButton("Добавить") { _, _ ->
                val min = edit.text.toString().trim().toIntOrNull() ?: 0
                if (min > 0) addManual(project, min)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun addManual(project: String, minutes: Int) {
        val day = LocalDate.now()
        val ms = minutes * 60_000L
        Stats.addManual(this, day, project, ms)
        refreshData()
        render()
        Snackbar.make(findViewById(android.R.id.content), "Добавлено ${Fmt.duration(ms)}", Snackbar.LENGTH_LONG)
            .setAction("Отменить") {
                Stats.addManual(this, day, project, -ms)
                refreshData()
                render()
            }
            .show()
    }

    private fun askName(title: String, initial: String, onOk: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(initial)
            setSingleLine()
            setSelection(text.length)
            hint = "Название"
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    onOk(name)
                    render()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
