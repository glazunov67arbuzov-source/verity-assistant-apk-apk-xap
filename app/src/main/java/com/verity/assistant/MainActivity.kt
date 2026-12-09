package com.verity.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var mascotPreview: ImageView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("verity_prefs", MODE_PRIVATE)

        val root = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#12141A"))
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(44, 56, 44, 56)
        }

        val currentSizeDp = prefs.getInt("mascot_size_dp", 68)
        mascotPreview = ImageView(this).apply {
            setImageResource(R.drawable.verity_mascot)
            val px = (currentSizeDp * resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(px, px).apply { bottomMargin = 16 }
        }

        val title = TextView(this).apply {
            text = "Верити Ассистент"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }

        statusText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#FFD60A"))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 20)
        }

        // Настройка размера
        val sizeLabel = TextView(this).apply {
            text = "Размер Верити на экране: ${currentSizeDp}dp"
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val sizeSeek = SeekBar(this).apply {
            max = 80 // 40..120 dp
            progress = (currentSizeDp - 40).coerceIn(0, 80)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 20
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val dp = progress + 40
                    sizeLabel.text = "Размер Верити на экране: ${dp}dp"
                    prefs.edit().putInt("mascot_size_dp", dp).apply()
                    val px = (dp * resources.displayMetrics.density).toInt()
                    mascotPreview.layoutParams = LinearLayout.LayoutParams(px, px).apply { bottomMargin = 16 }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        // Кнопки управления
        val btnPermissions = makeButton("🔐  Дать разрешения", "#2A3142", "#FFFFFF") { openPermissionsFlow() }
        val btnAddOverlay = makeButton("✨  Добавить Верити на экран", "#FFD60A", "#12141A") { startVerityOverlay() }
        val btnAiSettings = makeButton("🧠  Настроить ИИ и Промт", "#1E222D", "#FFD60A") { openAiSettingsDialog() }
        val btnDeveloper = makeButton("🛠️  Для разработчика", "#1E222D", "#9AA3B2") { openDeveloperPasswordDialog() }

        val currentBubbleSec = prefs.getInt("bubble_duration_sec", 8)
        val bubbleLabel = TextView(this).apply {
            text = "Показывать сообщения: ${currentBubbleSec} сек"
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val bubbleSeek = SeekBar(this).apply {
            max = 17 // 3..20 sec
            progress = (currentBubbleSec - 3).coerceIn(0, 17)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 20
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val sec = progress + 3
                    bubbleLabel.text = "Показывать сообщения: ${sec} сек"
                    prefs.edit().putInt("bubble_duration_sec", sec).apply()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        container.addView(mascotPreview)
        container.addView(title)
        container.addView(statusText)
        container.addView(sizeLabel)
        container.addView(sizeSeek)
        container.addView(bubbleLabel)
        container.addView(bubbleSeek)
        container.addView(btnPermissions)
        container.addView(btnAddOverlay)
        container.addView(btnAiSettings)
        container.addView(btnDeveloper)

        root.addView(container)
        setContentView(root)
        refreshPermissionStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatus()
    }

    private fun refreshPermissionStatus() {
        val overlayOk = Settings.canDrawOverlays(this)
        val cameraOk = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val accOk = VerityAccessibilityService.instance != null
        statusText.text = "Окно: ${if (overlayOk) "✅" else "❌"}  •  Камера: ${if (cameraOk) "✅" else "❌"}  •  Управление экраном: ${if (accOk) "✅" else "❌"}"
    }

    private fun makeButton(label: String, bgHex: String, fgHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(fgHex))
            setBackgroundColor(Color.parseColor(bgHex))
            setPadding(28, 30, 28, 30)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 14
            }
            setOnClickListener { onClick() }
        }
    }

    private fun openPermissionsFlow() {
        val items = arrayOf(
            "1. Поверх других окон (показывать Верити)",
            "2. Камера, Микрофон и Уведомления",
            "3. Спец. возможности (видеть экран, нажимать, рисовать, писать)",
            "4. Все настройки приложения Верити"
        )
        AlertDialog.Builder(this)
            .setTitle("Выдать настоящие разрешения")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    1 -> {
                        val perms = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            perms.add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        ActivityCompat.requestPermissions(this, perms.toTypedArray(), 101)
                    }
                    2 -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    3 -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:$packageName")
                    })
                }
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun openAiSettingsDialog() {
        val prefs = getSharedPreferences("verity_prefs", MODE_PRIVATE)
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 24, 40, 16)
        }

        val providerSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, AiClient.PROVIDERS)
            val savedProv = prefs.getString("ai_provider", "Gemini")
            setSelection(AiClient.PROVIDERS.indexOf(savedProv).coerceAtLeast(0))
        }

        val modelInput = EditText(this).apply {
            hint = "Модель (например gemini-2.5-flash-lite)"
            setText(prefs.getString("ai_model", "gemini-2.5-flash-lite"))
        }

        val presetSpinner = Spinner(this)
        providerSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val prov = AiClient.PROVIDERS[pos]
                val models = AiClient.PRESET_MODELS[prov].orEmpty()
                presetSpinner.adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, models)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        presetSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val chosen = presetSpinner.selectedItem?.toString() ?: return
                modelInput.setText(chosen)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val keyInput = EditText(this).apply {
            hint = "API ключ от ИИ"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("ai_key", ""))
        }

        val promptInput = EditText(this).apply {
            hint = "Системный промт (характер Верити)"
            minLines = 3
            setText(prefs.getString("ai_prompt", "Ты Верити — весёлый и умный экранный помощник."))
        }

        val ttsSwitch = CheckBox(this).apply {
            text = "🔊 Озвучка голосом (Google TTS)"
            isChecked = prefs.getBoolean("tts_enabled", true)
        }

        val pitchSeek = SeekBar(this).apply {
            max = 15 // 0.5 .. 2.0
            progress = ((prefs.getFloat("tts_pitch", 1.1f) - 0.5f) * 10).toInt().coerceIn(0, 15)
        }

        box.addView(TextView(this).apply { text = "Провайдер ИИ:" })
        box.addView(providerSpinner)
        box.addView(TextView(this).apply { text = "Быстрый выбор модели:"; setPadding(0, 12, 0, 0) })
        box.addView(presetSpinner)
        box.addView(TextView(this).apply { text = "Название модели (можно вписать свою):"; setPadding(0, 12, 0, 0) })
        box.addView(modelInput)
        box.addView(TextView(this).apply { text = "API-ключ:"; setPadding(0, 12, 0, 0) })
        box.addView(keyInput)
        box.addView(TextView(this).apply { text = "Промт (личность Верити):"; setPadding(0, 12, 0, 0) })
        box.addView(promptInput)
        box.addView(ttsSwitch)
        box.addView(TextView(this).apply { text = "Тон голоса:"; setPadding(0, 8, 0, 0) })
        box.addView(pitchSeek)
        scroll.addView(box)

        AlertDialog.Builder(this)
            .setTitle("Настройки ИИ, Промта и Голоса")
            .setView(scroll)
            .setPositiveButton("Сохранить") { _, _ ->
                prefs.edit()
                    .putString("ai_provider", providerSpinner.selectedItem.toString())
                    .putString("ai_model", modelInput.text.toString().trim())
                    .putString("ai_key", keyInput.text.toString().trim())
                    .putString("ai_prompt", promptInput.text.toString().trim())
                    .putBoolean("tts_enabled", ttsSwitch.isChecked)
                    .putFloat("tts_pitch", 0.5f + pitchSeek.progress / 10f)
                    .apply()
                Toast.makeText(this, "Настройки сохранены!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun startVerityOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Сначала выдайте разрешение «Поверх других окон»", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val intent = Intent(this, FloatingVerityService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        Toast.makeText(this, "Верити добавлена на экран!", Toast.LENGTH_SHORT).show()
        moveTaskToBack(true)
    }

    private fun openDeveloperPasswordDialog() {
        val input = EditText(this).apply {
            hint = "Введите пароль"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Режим разработчика")
            .setView(input)
            .setPositiveButton("Войти") { _, _ ->
                if (input.text.toString() == "gg1234567890gg") {
                    openDeveloperBuildDialog()
                } else {
                    Toast.makeText(this, "Неверный пароль", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun openDeveloperBuildDialog() {
        val prefs = getSharedPreferences("verity_dev", MODE_PRIVATE)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }
        val repoInput = EditText(this).apply {
            hint = "Репозиторий (owner/repo)"
            setText(prefs.getString("repo", ""))
        }
        val tokenInput = EditText(this).apply {
            hint = "GitHub Token (ghp_...)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("token", ""))
        }
        box.addView(repoInput)
        box.addView(tokenInput)

        AlertDialog.Builder(this)
            .setTitle("Сборка APK через GitHub")
            .setView(box)
            .setPositiveButton("Сделать приложение APK") { _, _ ->
                val repo = repoInput.text.toString().trim()
                val token = tokenInput.text.toString().trim()
                prefs.edit().putString("repo", repo).putString("token", token).apply()
                triggerGitHubApkBuild(repo, token)
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun triggerGitHubApkBuild(repo: String, token: String) {
        if (repo.isEmpty() || token.isEmpty()) {
            Toast.makeText(this, "Укажите репозиторий и токен GitHub", Toast.LENGTH_SHORT).show()
            return
        }
        thread {
            try {
                val url = URL("https://api.github.com/repos/$repo/actions/workflows/build-apk.yml/dispatches")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                val body = JSONObject().put("ref", "main").toString()
                conn.outputStream.use { it.write(body.toByteArray()) }
                val code = conn.responseCode
                runOnUiThread {
                    if (code in 200..299) {
                        Toast.makeText(this, "Сборка APK запущена на GitHub!", Toast.LENGTH_LONG).show()
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/$repo/actions")))
                    } else {
                        Toast.makeText(this, "Ошибка GitHub API: HTTP $code", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
