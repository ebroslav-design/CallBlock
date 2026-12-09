package com.example.callblocker

import android.Manifest
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.callblocker.databinding.ActivityMainBinding
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var rulesAdapter: RulesAdapter
    private lateinit var recordingsAdapter: RecordingsAdapter

    private var currentFilterType = "region"
    private var mediaPlayer: MediaPlayer? = null
    private var isUpdatingSimSwitches = false
    private var isUpdatingRecordingSwitch = false

    private val requestRoleLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        updateProtectionStatus()
    }

    private val requestPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updateProtectionStatus()
        refreshAllUI()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLogger.init(this)
        AppLogger.d("MainActivity", "onCreate started")

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.tvAppTitle.text = getString(R.string.app_name)

        RuStoreBillingManager.init(this)
        RuStoreBillingManager.handleIntent(intent)

        setupNavigation()
        setupCallsTab()
        setupProtectionTab()
        setupFiltersTab()
        setupRecordingsTab()

        if (!BuildConfig.IS_PREMIUM_FLAVOR && RuStoreBillingManager.isConfigured()) {
            RuStoreBillingManager.checkPremium { hasPremium ->
                if (hasPremium) RulesManager.setPremiumPurchased(this, true)
                runOnUiThread { refreshAllUI() }
            }
        }

        requestNeededPermissions()
        refreshAllUI()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        RuStoreBillingManager.handleIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        AdsManager.resetSession()
        stopAudioPlayback()
    }

    private fun setupNavigation() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            if (item.itemId != R.id.nav_recordings) {
                AdsManager.resetSession()
                stopAudioPlayback()
            }

            binding.tabCalls.visibility = if (item.itemId == R.id.nav_calls) View.VISIBLE else View.GONE
            binding.tabProtection.visibility = if (item.itemId == R.id.nav_protection) View.VISIBLE else View.GONE
            binding.tabFilters.visibility = if (item.itemId == R.id.nav_filters) View.VISIBLE else View.GONE
            binding.tabRecordings.visibility = if (item.itemId == R.id.nav_recordings) View.VISIBLE else View.GONE

            when (item.itemId) {
                R.id.nav_calls -> loadCalls()
                R.id.nav_recordings -> loadRecordings()
            }
            true
        }
        binding.bottomNav.selectedItemId = R.id.nav_calls
    }

    private fun setupCallsTab() {
        binding.recyclerCalls.layoutManager = LinearLayoutManager(this)
        loadCalls()
    }

    private fun loadCalls() {
        val entries = CallLogManager.getCalls(this)
        binding.tvCallsEmpty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE

        binding.recyclerCalls.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val tv = TextView(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(
                        RecyclerView.LayoutParams.MATCH_PARENT,
                        RecyclerView.LayoutParams.WRAP_CONTENT
                    )
                    setPadding(24, 20, 24, 20)
                    textSize = 14f
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                }
                return object : RecyclerView.ViewHolder(tv) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val entry = entries[position]
                val status = if (entry.isBlocked) "ЗАБЛОКИРОВАН" else "Входящий"
                val namePart = if (entry.name.isNotBlank()) " (${entry.name})" else ""
                val simPart = if (entry.simSlot > 0) " • SIM ${entry.simSlot}" else ""
                val tv = holder.itemView as TextView
                tv.text = "$status: ${entry.number}$namePart$simPart\nНажмите для блокировки или переноса в фильтр"
                tv.setOnClickListener {
                    showCallActionsDialog(entry.number, entry.name)
                }
            }

            override fun getItemCount(): Int = entries.size
        }
    }

    private fun showCallActionsDialog(number: String, displayName: String) {
        if (!RulesManager.isPremium(this)) {
            showPremiumRequiredDialog("Быстрое добавление в фильтры доступно в CallBlocker Premium")
            return
        }

        val regionCode = extractRegionCodeFromNumber(number)
        val actions = mutableListOf<String>()
        if (number.isNotBlank()) actions.add("Заблокировать номер ($number)")
        if (regionCode.isNotEmpty()) actions.add("В фильтр по коду ($regionCode)")
        actions.add("В фильтр по слову / имени")

        AlertDialog.Builder(this)
            .setTitle(if (displayName.isNotBlank()) "$number • $displayName" else number)
            .setItems(actions.toTypedArray()) { _, which ->
                val chosen = actions[which]
                when {
                    chosen.startsWith("Заблокировать номер") -> askSimAndAddRule(number, "number")
                    chosen.startsWith("В фильтр по коду") -> askSimAndAddRule(regionCode, "region")
                    else -> {
                        val input = EditText(this).apply {
                            setText(displayName.trim())
                            hint = "Например: Банк"
                            inputType = InputType.TYPE_CLASS_TEXT
                        }
                        AlertDialog.Builder(this)
                            .setTitle("Слово для фильтра")
                            .setView(input)
                            .setPositiveButton("Далее") { _, _ ->
                                val keyword = input.text.toString().trim()
                                if (keyword.isNotEmpty()) askSimAndAddRule(keyword, "keyword")
                            }
                            .setNegativeButton("Отмена", null)
                            .show()
                    }
                }
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun askSimAndAddRule(value: String, type: String) {
        val simOptions = arrayOf("Обе SIM", "Только SIM 1", "Только SIM 2")
        AlertDialog.Builder(this)
            .setTitle("Для какой SIM применять?")
            .setItems(simOptions) { _, simIndex ->
                RulesManager.addRule(this, value, type, simIndex)
                currentFilterType = type
                binding.toggleFilterType.check(
                    when (type) {
                        "keyword" -> R.id.btnFilterKeyword
                        "number" -> R.id.btnFilterNumber
                        else -> R.id.btnFilterRegion
                    }
                )
                refreshRulesList()
                Toast.makeText(this, "Добавлено в фильтр: $value", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun extractRegionCodeFromNumber(rawNumber: String): String {
        val digits = rawNumber.replace(Regex("[^0-9]"), "")
        val normalized = if (digits.length == 11 && digits.startsWith("8")) "7" + digits.substring(1) else digits
        return when {
            normalized.length == 11 && normalized.startsWith("7") -> normalized.substring(1, 4)
            normalized.length == 10 -> normalized.substring(0, 3)
            else -> ""
        }
    }

    private fun setupProtectionTab() {
        binding.btnRequestRole.setOnClickListener { requestCallScreeningRole() }
        binding.btnExportLog.setOnClickListener { showDebugLogDialog() }
        binding.cardStatus.setOnClickListener { showBackgroundGuideDialog() }
        binding.cardStatus.setOnLongClickListener { showDebugLogDialog(); true }

        // FREE UI
        binding.switchBlockUnknown.isChecked = RulesManager.isBlockUnknownEnabled(this)
        binding.switchBlockUnknown.setOnCheckedChangeListener { _, isChecked ->
            RulesManager.setBlockUnknownEnabled(this, isChecked)
        }

        // PREMIUM UI
        binding.tvSim1Mode.setOnClickListener {
            if (!RulesManager.isPremium(this)) showPremiumRequiredDialog("Управление SIM доступно в Premium") else showSimModeDialog(1)
        }
        binding.tvSim2Mode.setOnClickListener {
            if (!RulesManager.isPremium(this)) showPremiumRequiredDialog("Управление SIM доступно в Premium") else showSimModeDialog(2)
        }

        binding.btnBuyPremium.setOnClickListener { startPremiumPurchase() }
        binding.chipPlanStatus.setOnClickListener {
            if (!RulesManager.isPremium(this)) startPremiumPurchase()
        }
    }

    private fun showSimModeDialog(simSlot: Int) {
        val modes = arrayOf(SimBlockMode.ALL_UNKNOWN, SimBlockMode.FILTER_ONLY, SimBlockMode.OFF)
        val labels = modes.map { RulesManager.getSimModeLabel(it) }.toTypedArray()
        
        val currentMode = RulesManager.getSimMode(this, simSlot)
        val checkedItem = modes.indexOf(currentMode)

        AlertDialog.Builder(this)
            .setTitle("Режим для SIM $simSlot")
            .setSingleChoiceItems(labels, checkedItem) { dialog, which ->
                RulesManager.setSimMode(this, simSlot, modes[which])
                refreshAllUI()
                dialog.dismiss()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun refreshAllUI() {
        val isPremium = RulesManager.isPremium(this)
        binding.chipPlanStatus.text = if (isPremium) "PREMIUM" else "FREE"

        if (isPremium) {
            binding.switchBlockUnknown.visibility = View.GONE
            binding.tvFreeDesc.visibility = View.GONE
            binding.layoutSimModes.visibility = View.VISIBLE

            binding.tvSim1Mode.text = "SIM 1: ${RulesManager.getSimModeLabel(RulesManager.getSimMode(this, 1))}"
            binding.tvSim2Mode.text = "SIM 2: ${RulesManager.getSimModeLabel(RulesManager.getSimMode(this, 2))}"

            binding.tvPremiumTitle.text = "Premium активен"
            binding.tvPremiumDesc.text = "Доступны все фильтры, раздельные режимы SIM и прослушивание без рекламы."
            binding.btnBuyPremium.visibility = View.GONE
        } else {
            binding.switchBlockUnknown.visibility = View.VISIBLE
            binding.tvFreeDesc.visibility = View.VISIBLE
            binding.layoutSimModes.visibility = View.GONE

            binding.switchBlockUnknown.isChecked = RulesManager.isBlockUnknownEnabled(this)
            
            binding.tvPremiumTitle.text = "CallBlocker Premium (RuStore)"
            binding.tvPremiumDesc.text = "• Блокировка по кодам региона\n• Блокировка по словам в подписи\n• Разделение правил по SIM 1 / SIM 2\n• Записи без рекламы"
            binding.btnBuyPremium.visibility = View.VISIBLE
        }

        syncRecordingSwitch(RulesManager.isRecordingEnabled(this))
        updateProtectionStatus()
        loadCalls()
        refreshRulesList()
        loadRecordings()
    }

    private fun setupFiltersTab() {
        rulesAdapter = RulesAdapter { rule ->
            RulesManager.removeRule(this, rule)
            refreshRulesList()
        }
        binding.recyclerRules.layoutManager = LinearLayoutManager(this)
        binding.recyclerRules.adapter = rulesAdapter

        binding.toggleFilterType.check(R.id.btnFilterRegion)
        binding.toggleFilterType.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            currentFilterType = when (checkedId) {
                R.id.btnFilterKeyword -> "keyword"
                R.id.btnFilterNumber -> "number"
                else -> "region"
            }
            refreshRulesList()
        }

        binding.btnAddRule.setOnClickListener {
            if (!RulesManager.isPremium(this)) {
                showPremiumRequiredDialog("Фильтры доступны в CallBlocker Premium")
                return@setOnClickListener
            }
            showAddRuleDialog()
        }
    }

    private fun refreshRulesList() {
        val filtered = RulesManager.getRules(this).filter { it.type == currentFilterType }
        rulesAdapter.submitList(filtered)
        binding.tvFiltersEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun setupRecordingsTab() {
        recordingsAdapter = RecordingsAdapter(
            onPlayClick = { item ->
                if (!item.file.exists() || item.file.length() <= 0L) {
                    Toast.makeText(this, "Файл пуст или повреждён", Toast.LENGTH_SHORT).show()
                    return@RecordingsAdapter
                }
                AdsManager.requestPlaybackWithAd(this) { playRecording(item) }
            },
            onDeleteClick = { item ->
                stopAudioPlayback()
                if (item.file.delete()) loadRecordings()
            }
        )
        binding.recyclerRecordings.layoutManager = LinearLayoutManager(this)
        binding.recyclerRecordings.adapter = recordingsAdapter

        syncRecordingSwitch(RulesManager.isRecordingEnabled(this))
        binding.switchRecording.setOnCheckedChangeListener { _, isChecked ->
            if (isUpdatingRecordingSwitch) return@setOnCheckedChangeListener
            if (isChecked) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    syncRecordingSwitch(false)
                    Toast.makeText(this, "Разрешите доступ к микрофону", Toast.LENGTH_SHORT).show()
                    requestNeededPermissions()
                    return@setOnCheckedChangeListener
                }
                syncRecordingSwitch(false)
                AdsManager.requestRecordingToggleWithAd(
                    activity = this,
                    onAllowed = {
                        RulesManager.setRecordingEnabled(this, true)
                        syncRecordingSwitch(true)
                        CallRecordingService.start(this)
                    },
                    onBlocked = { reason ->
                        RulesManager.setRecordingEnabled(this, false)
                        syncRecordingSwitch(false)
                        Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
                    }
                )
            } else {
                RulesManager.setRecordingEnabled(this, false)
                CallRecordingService.stop(this)
            }
        }

        binding.etFilterRecordingNumber.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = loadRecordings()
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        binding.btnDeleteByNumber.setOnClickListener {
            val query = binding.etFilterRecordingNumber.text.toString().trim()
            if (query.isEmpty()) {
                Toast.makeText(this, "Введите номер", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            AlertDialog.Builder(this)
                .setTitle("Удалить записи?")
                .setMessage("Удалить все записи для номера «$query»?")
                .setPositiveButton("Удалить") { _, _ ->
                    stopAudioPlayback()
                    val dir = CallRecordingService.getRecordingsDir(this)
                    val deleted = dir.listFiles()?.count { it.name.contains(query) && it.delete() } ?: 0
                    Toast.makeText(this, "Удалено: $deleted", Toast.LENGTH_SHORT).show()
                    loadRecordings()
                }
                .setNegativeButton("Отмена", null)
                .show()
        }

        binding.btnStopPlayer.setOnClickListener { stopAudioPlayback() }
    }

    private fun syncRecordingSwitch(enabled: Boolean) {
        isUpdatingRecordingSwitch = true
        binding.switchRecording.isChecked = enabled
        isUpdatingRecordingSwitch = false
    }

    private fun loadRecordings() {
        val dir = CallRecordingService.getRecordingsDir(this)
        val query = binding.etFilterRecordingNumber.text?.toString()?.trim().orEmpty()
        val sdf = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())

        val files = dir.listFiles { f -> f.isFile && f.extension.equals("m4a", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                val parts = file.nameWithoutExtension.split("_")
                val number = if (parts.size >= 2) parts[1] else "unknown"
                RecordingItem(
                    file = file,
                    number = number,
                    dateFormatted = sdf.format(Date(file.lastModified())),
                    sizeKb = (file.length() / 1024).coerceAtLeast(1)
                )
            }
            ?.filter { query.isEmpty() || it.number.contains(query, ignoreCase = true) }
            ?: emptyList()

        recordingsAdapter.submitList(files)
        binding.tvRecordingsEmpty.visibility = if (files.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun playRecording(item: RecordingItem) {
        stopAudioPlayback()
        AppLogger.d("Player", "playRecording: ${item.file.name}, size=${item.file.length()}")
        if (!item.file.exists() || item.file.length() <= 0L) {
            AppLogger.w("Player", "File missing or empty")
            Toast.makeText(this, "Файл отсутствует или пуст", Toast.LENGTH_SHORT).show()
            return
        }

        val player = MediaPlayer()
        try {
            player.setDataSource(item.file.absolutePath)
            player.prepare()
            player.start()
            player.setOnCompletionListener { stopAudioPlayback() }
            player.setOnErrorListener { _, what, extra ->
                AppLogger.e("Player", "MediaPlayer error what=$what extra=$extra")
                stopAudioPlayback()
                Toast.makeText(this, "Ошибка (код $what/$extra)", Toast.LENGTH_SHORT).show()
                true
            }
            mediaPlayer = player
            binding.cardMiniPlayer.visibility = View.VISIBLE
            binding.tvNowPlaying.text = "Играет: ${item.number}"
        } catch (e: Exception) {
            AppLogger.e("Player", "Failed to open", e)
            try { player.reset(); player.release() } catch (_: Exception) {}
            mediaPlayer = null
            binding.cardMiniPlayer.visibility = View.GONE
            Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopAudioPlayback() {
        mediaPlayer?.let {
            try { if (it.isPlaying) it.stop() } catch (_: Exception) {}
            try { it.reset(); it.release() } catch (_: Exception) {}
        }
        mediaPlayer = null
        binding.cardMiniPlayer.visibility = View.GONE
    }

    private fun showDebugLogDialog() {
        val content = AppLogger.readLog(this).ifEmpty { "Лог пуст." }
        AlertDialog.Builder(this)
            .setTitle("Общий лог")
            .setMessage(content.takeLast(3500))
            .setPositiveButton("Выгрузить...") { _, _ -> showExportOptionsDialog(content) }
            .setNeutralButton("Копировать") { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Log", content))
                Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Очистить") { _, _ ->
                AppLogger.clearLog(this)
                Toast.makeText(this, "Очищено", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showExportOptionsDialog(content: String) {
        val options = arrayOf("Сохранить в Documents/CallBlocker", "Отправить...")
        AlertDialog.Builder(this)
            .setTitle("Выгрузка")
            .setItems(options) { _, which ->
                if (which == 0) saveLogToDeviceFolder(content) else shareDebugLog(content)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun saveLogToDeviceFolder(content: String) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val fileName = "callblocker_debug_$stamp.log"
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/CallBlocker")
                }
                val uri: Uri? = contentResolver.insert(MediaStore.Files.getContentUri("external"), values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
                    Toast.makeText(this, "Сохранено в Documents/CallBlocker", Toast.LENGTH_LONG).show()
                }
            } else {
                @Suppress("DEPRECATION")
                val baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                val targetDir = File(baseDir, "CallBlocker")
                if (!targetDir.exists()) targetDir.mkdirs()
                FileOutputStream(File(targetDir, fileName)).use { it.write(content.toByteArray()) }
                Toast.makeText(this, "Сохранено: ${targetDir.absolutePath}", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            AppLogger.e("MainActivity", "saveLog failed", e)
            Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun shareDebugLog(content: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "CallBlocker Log")
            putExtra(Intent.EXTRA_TEXT, content)
        }
        startActivity(Intent.createChooser(sendIntent, "Отправить лог"))
    }

    private fun showBackgroundGuideDialog() {
        val message = """
            1. Назначьте CallBlocker для фильтрации звонков.
            2. Разрешите доступ к контактам и телефону.
            3. В настройках телефона -> Приложения -> CallBlocker -> Батарея выберите «Без ограничений».
        """.trimIndent()
        AlertDialog.Builder(this)
            .setTitle("Бесперебойная работа")
            .setMessage(message)
            .setPositiveButton("Понятно", null)
            .show()
    }

    private fun showAddRuleDialog() {
        val (title, hint, inputType) = when (currentFilterType) {
            "region" -> Triple("Код региона / оператора", "Например: 922", InputType.TYPE_CLASS_NUMBER)
            "keyword" -> Triple("Слово в подписи", "Например: Банк", InputType.TYPE_CLASS_TEXT)
            else -> Triple("Номер телефона", "Например: +79991234567", InputType.TYPE_CLASS_PHONE)
        }
        val input = EditText(this).apply {
            this.hint = hint
            this.inputType = inputType
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton("Далее") { _, _ ->
                val value = input.text.toString().trim()
                if (value.isNotEmpty()) {
                    val simOptions = arrayOf("Обе SIM", "Только SIM 1", "Только SIM 2")
                    AlertDialog.Builder(this)
                        .setTitle("Для какой SIM?")
                        .setItems(simOptions) { _, simIndex ->
                            RulesManager.addRule(this, value, currentFilterType, simIndex)
                            refreshRulesList()
                        }
                        .show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showPremiumRequiredDialog(message: String) {
        AlertDialog.Builder(this)
            .setTitle("Premium")
            .setMessage(message)
            .setPositiveButton("Открыть Premium") { _, _ -> startPremiumPurchase() }
            .setNegativeButton("Позже", null)
            .show()
    }

    private fun startPremiumPurchase() {
        AppLogger.i("Billing", "startPremiumPurchase triggered")
        RuStoreBillingManager.purchasePremium(
            onSuccess = {
                RulesManager.setPremiumPurchased(this, true)
                refreshAllUI()
                Toast.makeText(this, "Premium активирован!", Toast.LENGTH_LONG).show()
            },
            onError = { err -> Toast.makeText(this, err, Toast.LENGTH_LONG).show() }
        )
    }

    private fun requestCallScreeningRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) && !roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
                requestRoleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
            }
        }
    }

    private fun updateProtectionStatus() {
        val held = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
        } else false

        if (held) {
            binding.cardStatus.setCardBackgroundColor(ContextCompat.getColor(this, R.color.status_ok_bg))
            binding.tvStatusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_ok_text))
            binding.tvStatusSubtitle.setTextColor(ContextCompat.getColor(this, R.color.status_ok_text))
            binding.tvStatusTitle.text = "Защита активна"
            binding.tvStatusSubtitle.text = "Фильтрация звонков работает"
            binding.btnRequestRole.visibility = View.GONE
        } else {
            binding.cardStatus.setCardBackgroundColor(ContextCompat.getColor(this, R.color.status_warn_bg))
            binding.tvStatusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_warn_text))
            binding.tvStatusSubtitle.setTextColor(ContextCompat.getColor(this, R.color.status_warn_text))
            binding.tvStatusTitle.text = "Защита не активна"
            binding.tvStatusSubtitle.text = "Назначьте CallBlocker определителем"
            binding.btnRequestRole.visibility = View.VISIBLE
        }
    }

    private fun requestNeededPermissions() {
        val perms = mutableListOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_PHONE_NUMBERS,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ANSWER_PHONE_CALLS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissionsLauncher.launch(missing.toTypedArray())
    }
}
