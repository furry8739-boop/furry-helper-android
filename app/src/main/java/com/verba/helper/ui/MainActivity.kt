package com.verba.helper.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.verba.helper.data.DataRepository
import com.verba.helper.data.GitHubDataUpdater
import com.verba.helper.service.SoundService
import com.verba.helper.service.UiSound
import com.verba.helper.service.VerbaOverlayService
import com.verba.helper.ui.screens.HomeScreen
import com.verba.helper.ui.screens.RulesScreen
import com.verba.helper.ui.screens.SettingsFrapsScreen
import com.verba.helper.ui.screens.TemplatesScreen
import com.verba.helper.ui.theme.VerbaColors
import com.verba.helper.ui.theme.VerbaTheme
import kotlinx.coroutines.launch

object VerbaOverlayServiceActions {
    fun stopFraps(context: Context) {
        context.startService(Intent(context, VerbaOverlayService::class.java).apply {
            action = VerbaOverlayService.ACTION_STOP_FRAPS
        })
    }
}

class MainActivity : ComponentActivity() {

    private lateinit var repo: DataRepository
    private lateinit var updater: GitHubDataUpdater
    private lateinit var sounds: SoundService

    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val micLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = DataRepository.get(this)
        updater = GitHubDataUpdater(repo)
        sounds = SoundService(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            VerbaTheme {
                var navIndex by remember { mutableIntStateOf(0) }
                var isUpdating by remember { mutableStateOf(false) }
                var hasOverlayPerm by remember { mutableStateOf(Settings.canDrawOverlays(this)) }

                val blocks by repo.blocks.collectAsState()
                val templates by repo.templates.collectAsState()
                val settings by repo.settings.collectAsState()
                val isOverlayRunning by VerbaOverlayService.isRunning.collectAsState()
                val isRecording by VerbaOverlayService.isRecording.collectAsState()

                LaunchedEffect(Unit) {
                    hasOverlayPerm = Settings.canDrawOverlays(this@MainActivity)
                    if (settings.autoUpdateRules) {
                        isUpdating = true
                        updater.checkAndUpdate(force = false)
                        isUpdating = false
                    }
                }

                DisposableEffect(Unit) {
                    onDispose { }
                }

                Scaffold(
                    containerColor = VerbaColors.Bg,
                    bottomBar = {
                        NavigationBar(containerColor = VerbaColors.Panel) {
                            NavigationBarItem(
                                selected = navIndex == 0,
                                onClick = { navIndex = 0; sounds.play(UiSound.CLICK, 0.35f) },
                                icon = { Icon(Icons.Default.Home, null) },
                                label = { Text("Старт") }
                            )
                            NavigationBarItem(
                                selected = navIndex == 1,
                                onClick = { navIndex = 1; sounds.play(UiSound.CLICK, 0.35f) },
                                icon = { Icon(Icons.Default.MenuBook, null) },
                                label = { Text("Правила") }
                            )
                            NavigationBarItem(
                                selected = navIndex == 2,
                                onClick = { navIndex = 2; sounds.play(UiSound.CLICK, 0.35f) },
                                icon = { Icon(Icons.Default.ListAlt, null) },
                                label = { Text("Шаблони") }
                            )
                            NavigationBarItem(
                                selected = navIndex == 3,
                                onClick = { navIndex = 3; sounds.play(UiSound.CLICK, 0.35f) },
                                icon = { Icon(Icons.Default.Settings, null) },
                                label = { Text("Фрапс/ШІ") }
                            )
                        }
                    }
                ) { padding ->
                    Box(modifier = Modifier.padding(padding)) {
                        when (navIndex) {
                            0 -> HomeScreen(
                                isOverlayRunning = isOverlayRunning,
                                isRecording = isRecording,
                                hasOverlayPermission = Settings.canDrawOverlays(this@MainActivity),
                                rulesCount = blocks.sumOf { it.rules.size },
                                blocksCount = blocks.size,
                                templatesCount = templates.size,
                                settings = settings,
                                onStartOverlay = { startOverlayHelper() },
                                onStopOverlay = { stopOverlayHelper() },
                                onUpdateSettings = { repo.saveSettings(it) },
                                onApplyOverlayStyle = {
                                    if (VerbaOverlayService.isRunning.value) {
                                        startService(Intent(this@MainActivity, VerbaOverlayService::class.java).apply {
                                            action = VerbaOverlayService.ACTION_REFRESH_UI
                                        })
                                    }
                                }
                            )
                            1 -> RulesScreen(
                                blocks = blocks,
                                isUpdating = isUpdating,
                                onUpdateFromGitHub = {
                                    lifecycleScope.launch {
                                        isUpdating = true
                                        val res = updater.checkAndUpdate(force = true)
                                        isUpdating = false
                                        Toast.makeText(this@MainActivity, res.message, Toast.LENGTH_LONG).show()
                                    }
                                },
                                onUpsertRule = { blockId, oldId, rule ->
                                    repo.upsertRule(blockId, oldId, rule)
                                    sounds.play(UiSound.SUCCESS, 0.45f)
                                },
                                onDeleteRule = { blockId, ruleId ->
                                    repo.deleteRule(blockId, ruleId)
                                }
                            )
                            2 -> TemplatesScreen(
                                templates = templates,
                                onAdd = { repo.addTemplate(it); sounds.play(UiSound.SUCCESS, 0.45f) },
                                onUpdate = { idx, item -> repo.updateTemplate(idx, item); sounds.play(UiSound.SUCCESS, 0.45f) },
                                onDelete = { idx -> repo.deleteTemplate(idx) }
                            )
                            3 -> SettingsFrapsScreen(
                                settings = settings,
                                blocks = blocks,
                                isRecording = isRecording,
                                isUpdatingRules = isUpdating,
                                onUpdateSettings = { repo.saveSettings(it) },
                                onUpdateRulesNow = {
                                    lifecycleScope.launch {
                                        isUpdating = true
                                        val res = updater.checkAndUpdate(force = true)
                                        isUpdating = false
                                        Toast.makeText(this@MainActivity, res.message, Toast.LENGTH_LONG).show()
                                    }
                                },
                                onResetDefaults = {
                                    repo.resetToBundledDefaults()
                                    Toast.makeText(this@MainActivity, "Відновлено стандартну базу", Toast.LENGTH_SHORT).show()
                                },
                                onRequestMicPermission = {
                                    if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                        micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun startOverlayHelper() {
        if (!Settings.canDrawOverlays(this)) {
            sounds.play(UiSound.ERROR, 0.5f)
            Toast.makeText(this, "Надайте дозвіл «Поверх інших додатків»", Toast.LENGTH_LONG).show()
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
            return
        }
        val intent = Intent(this, VerbaOverlayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        sounds.play(UiSound.TOGGLE_ON, 0.55f)
        Toast.makeText(this, "Verba Helper запущено! Можете заходити в гру.", Toast.LENGTH_SHORT).show()
    }

    private fun stopOverlayHelper() {
        stopService(Intent(this, VerbaOverlayService::class.java))
        sounds.play(UiSound.TOGGLE_OFF, 0.55f)
    }

    override fun onDestroy() {
        sounds.release()
        super.onDestroy()
    }
}
