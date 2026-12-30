package com.worktimer.pomo

import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class SettingsActivity : AppCompatActivity() {

    /** Для какого события сейчас выбирается звук: "work" или "break". */
    private var pickingFor = "work"

    private lateinit var alarmVolume: CompoundButton

    private var bgSource = Drone.BOWL
    private var bgSourceName: String? = null
    private var renderBg: () -> Unit = {}

    private val bgFilePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Drone.stopPreview()
            bgSource = uri.toString()
            bgSourceName = displayName(uri) ?: "Свой файл"
            renderBg()
        }

    private val ringtonePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            if (r.resultCode != RESULT_OK) return@registerForActivityResult
            val data = r.data ?: return@registerForActivityResult
            val uri = IntentCompat.getParcelableExtra(
                data, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java
            )
            if (uri == null) {
                Config.setSound(this, pickingFor, "none", null)
            } else {
                val title = runCatching { RingtoneManager.getRingtone(this, uri)?.getTitle(this) }
                    .getOrNull() ?: "Звук телефона"
                Config.setSound(this, pickingFor, "uri:$uri", title)
            }
            renderSounds()
        }

    private val filePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Config.setSound(this, pickingFor, "uri:$uri", displayName(uri) ?: "Свой файл")
            renderSounds()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val work = findViewById<EditText>(R.id.workEdit)
        val short = findViewById<EditText>(R.id.shortEdit)
        val long = findViewById<EditText>(R.id.longEdit)
        val cycles = findViewById<EditText>(R.id.cyclesEdit)
        val autoBreak = findViewById<CompoundButton>(R.id.autoBreakSwitch)
        val autoWork = findViewById<CompoundButton>(R.id.autoWorkSwitch)
        val keepScreen = findViewById<CompoundButton>(R.id.keepScreenSwitch)
        alarmVolume = findViewById(R.id.alarmVolumeSwitch)
        val softBefore = findViewById<CompoundButton>(R.id.softBeforeSwitch)
        val softOvertime = findViewById<CompoundButton>(R.id.softOvertimeSwitch)
        val dailyGoal = findViewById<EditText>(R.id.dailyGoalEdit)
        val bigGoal = findViewById<EditText>(R.id.bigGoalEdit)

        fun fill(w: Int, s: Int, l: Int) {
            work.setText(w.toString())
            short.setText(s.toString())
            long.setText(l.toString())
        }

        fill(Config.work(this), Config.shortBreak(this), Config.longBreak(this))
        cycles.setText(Config.cycles(this).toString())
        autoBreak.isChecked = Config.autoBreak(this)
        autoWork.isChecked = Config.autoWork(this)
        keepScreen.isChecked = Config.keepScreen(this)

        // ----- фон во время работы -----
        val bgSwitch = findViewById<CompoundButton>(R.id.bgSwitch)
        val bgNameView = findViewById<TextView>(R.id.bgName)
        val bgVolLabel = findViewById<TextView>(R.id.bgVolumeLabel)
        val bgVol = findViewById<com.google.android.material.slider.Slider>(R.id.bgVolumeSlider)
        bgSource = Config.bgSource(this)
        bgSourceName = if (Drone.isBowl(bgSource)) null else Config.bgName(this)
        bgSwitch.isChecked = Config.bgSound(this)
        bgVol.value = Config.bgVolume(this).toFloat()
        fun showBg() {
            bgNameView.text = if (Drone.isBowl(bgSource)) Drone.bowlName(bgSource) else (bgSourceName ?: "Свой файл")
            bgVolLabel.text = "Громкость фона: ${bgVol.value.toInt()}%"
        }
        showBg()
        renderBg = { showBg() }
        bgVol.addOnChangeListener { _, _, _ -> showBg() }
        findViewById<MaterialButton>(R.id.bgChange).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Фон во время работы")
                .setItems((Drone.BOWLS.map { it.second } + "Выбрать аудиофайл…").toTypedArray()) { _, which ->
                    if (which < Drone.BOWLS.size) {
                        Drone.stopPreview()
                        bgSource = Drone.BOWLS[which].first
                        bgSourceName = null
                        showBg()
                        Drone.preview(this, bgSource, bgVol.value.toInt())
                    } else runCatching { bgFilePicker.launch(arrayOf("audio/*")) }
                }
                .show()
        }
        findViewById<MaterialButton>(R.id.bgPreview).setOnClickListener {
            if (!Drone.preview(this, bgSource, bgVol.value.toInt())) {
                Toast.makeText(this, "Не удалось открыть этот файл", Toast.LENGTH_SHORT).show()
            }
        }

        val screenGroup = findViewById<com.google.android.material.button.MaterialButtonToggleGroup>(R.id.screenTypeGroup)
        screenGroup.check(if (Config.amoled(this)) R.id.screenAmoled else R.id.screenLcd)
        val focusDim = findViewById<CompoundButton>(R.id.focusDimSwitch)
        val brightLabel = findViewById<TextView>(R.id.focusBrightnessLabel)
        val brightSlider = findViewById<com.google.android.material.slider.Slider>(R.id.focusBrightnessSlider)
        focusDim.isChecked = Config.focusDim(this)
        brightSlider.value = Config.focusBrightness(this).toFloat()
        fun showBright() {
            brightLabel.text = "Яркость в «фокусе»: ${brightSlider.value.toInt()}%"
            brightSlider.isEnabled = focusDim.isChecked
            brightLabel.alpha = if (focusDim.isChecked) 0.75f else 0.35f
        }
        showBright()
        brightSlider.addOnChangeListener { _, _, _ -> showBright() }
        focusDim.setOnCheckedChangeListener { _, _ -> showBright() }
        alarmVolume.isChecked = Config.alarmVolume(this)
        softBefore.isChecked = Config.softBeforeWork(this)
        softOvertime.isChecked = Config.softOvertime(this)
        val dg = Config.dailyGoalMin(this)
        dailyGoal.setText(if (dg % 60 == 0) (dg / 60).toString() else String.format(java.util.Locale.ROOT, "%.1f", dg / 60.0))
        bigGoal.setText(Config.bigGoalHours(this).toString())

        fun preset(w: Int, s: Int, l: Int, n: Int) {
            fill(w, s, l)
            cycles.setText(n.toString())
        }
        findViewById<MaterialButton>(R.id.presetHalf).setOnClickListener { preset(12, 3, 12, 4) }
        findViewById<MaterialButton>(R.id.presetGhatika).setOnClickListener { preset(24, 6, 24, 4) }
        findViewById<MaterialButton>(R.id.presetMuhurta).setOnClickListener { preset(48, 12, 24, 2) }

        // ----- звуки -----
        findViewById<MaterialButton>(R.id.workSoundPlay).setOnClickListener { preview("work") }
        findViewById<MaterialButton>(R.id.breakSoundPlay).setOnClickListener { preview("break") }
        findViewById<MaterialButton>(R.id.workSoundChange).setOnClickListener { chooseSound("work") }
        findViewById<MaterialButton>(R.id.breakSoundChange).setOnClickListener { chooseSound("break") }
        renderSounds()

        fun num(e: EditText, def: Int, max: Int): Int =
            e.text.toString().trim().toIntOrNull()?.coerceIn(1, max) ?: def

        findViewById<MaterialButton>(R.id.saveButton).setOnClickListener {
            Config.save(
                this,
                work = num(work, 25, 240),
                short = num(short, 5, 120),
                long = num(long, 15, 180),
                cycles = num(cycles, 4, 12),
                autoBreak = autoBreak.isChecked,
                autoWork = autoWork.isChecked,
                keepScreen = keepScreen.isChecked,
                alarmVolume = alarmVolume.isChecked,
                softBeforeWork = softBefore.isChecked,
                softOvertime = softOvertime.isChecked,
                dailyGoalMin = dailyGoal.text.toString().trim().replace(',', '.').toDoubleOrNull()
                    ?.let { (it * 60).toInt().coerceIn(0, 24 * 60) } ?: Config.dailyGoalMin(this),
                bigGoalHours = bigGoal.text.toString().trim().toIntOrNull()?.coerceIn(0, 100_000)
                    ?: Config.bigGoalHours(this),
            )
            Config.saveScreen(
                this,
                amoled = screenGroup.checkedButtonId == R.id.screenAmoled,
                focusDim = focusDim.isChecked,
                focusBrightness = brightSlider.value.toInt(),
            )
            Config.saveBg(this, bgSwitch.isChecked, bgSource, bgSourceName, bgVol.value.toInt())
            Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
            finish()
        }
        findViewById<MaterialButton>(R.id.backButton).setOnClickListener { finish() }

        findViewById<MaterialButton>(R.id.notifButton).setOnClickListener {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            }
        }
        findViewById<MaterialButton>(R.id.appInfoButton).setOnClickListener {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        Sound.stop()
        Drone.stopPreview()
    }

    private fun renderSounds() {
        findViewById<TextView>(R.id.workSoundName).text = Config.soundName(this, "work")
        findViewById<TextView>(R.id.breakSoundName).text = Config.soundName(this, "break")
    }

    private fun preview(key: String) {
        if (Sound.isPlaying) {
            Sound.stop()
            return
        }
        val spec = Config.sound(this, key)
        if (spec == "none") {
            Toast.makeText(this, "Без звука", Toast.LENGTH_SHORT).show()
            return
        }
        if (!Sound.play(this, spec, useAlarm = alarmVolume.isChecked)) {
            Toast.makeText(this, "Не удалось проиграть этот звук", Toast.LENGTH_SHORT).show()
        }
    }

    private fun chooseSound(key: String) {
        pickingFor = key
        val builtin = Sound.BUILTIN
        val items = builtin.map { it.title } +
            listOf("Звуки телефона…", "Свой аудиофайл…", "Без звука")
        val title = if (key == "work") "Звук: конец работы" else "Звук: конец перерыва"

        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setItems(items.toTypedArray()) { _, which ->
                when {
                    which < builtin.size -> {
                        val b = builtin[which]
                        Config.setSound(this, key, "raw:${b.id}", b.title)
                        renderSounds()
                        Sound.play(this, "raw:${b.id}", useAlarm = alarmVolume.isChecked)
                    }
                    which == builtin.size -> openRingtonePicker(key)
                    which == builtin.size + 1 -> runCatching { filePicker.launch(arrayOf("audio/*")) }
                    else -> {
                        Config.setSound(this, key, "none", null)
                        renderSounds()
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun openRingtonePicker(key: String) {
        val current = Config.sound(this, key)
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Выбери звук")
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
        if (current.startsWith("uri:")) {
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(current.removePrefix("uri:")))
        }
        try {
            ringtonePicker.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "На этом телефоне нет выбора звуков — выбери свой файл", Toast.LENGTH_LONG).show()
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.substringBeforeLast('.') else null
        }
    }.getOrNull()
}
