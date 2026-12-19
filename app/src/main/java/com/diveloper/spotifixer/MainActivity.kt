package com.diveloper.spotifixer

import android.Manifest
import android.R
import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.Label
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.diveloper.spotifixer.ui.theme.SpotiFixerTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.compose
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import androidx.compose.ui.res.painterResource
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.diveloper.spotifixer.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val Context.dataStore by preferencesDataStore(name = "data")
private val USE_JS_ADBLOCK_KEY = booleanPreferencesKey("useJSAdblock")
private val USE_AUTO_DEVICE_SELECT_KEY = booleanPreferencesKey("useAutoDeviceSelect")
private val USE_VOLUME_FIX_KEY = booleanPreferencesKey("useVolumeFix")
private val USE_U_BLOCK_ORIGIN_KEY = booleanPreferencesKey("useUBlockOrigin")
private val VOLUME_SYNC_MODE_KEY = stringPreferencesKey("volumeSyncMode")
private val VOLUME_ANCHOR_KEY = floatPreferencesKey("volumeAnchor")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SpotiFixerTheme {
                MyApp(
                    modifier =
                        Modifier.fillMaxSize()
                            .padding(horizontal = 15.dp, vertical = 34.dp)
                )
            }
        }
    }
}

enum class Screen {
    SpotifyLoginCheck,
    Onboarding,
    SpotifyLogin,
    Main,
    About
}

data class FixerSettings(
    val useJSAdblock: Boolean = true,
    val useUBlockOrigin: Boolean = false,
    val useAutoDeviceSelect: Boolean = true,
    val useVolumeFix: Boolean = false,
    val volumeSyncMode: String = "delta",
    val volumeAnchor: Float = 0.8f
)

data class UpdateInfo(
    val latestTag: String,
    val releaseUrl: String,
    val releaseNotes: String
)

fun Context.getSettings(): Flow<FixerSettings> {
    return dataStore.data.map { prefs ->
        FixerSettings(
            useJSAdblock = prefs[USE_JS_ADBLOCK_KEY] ?: true,
            useUBlockOrigin = prefs[USE_U_BLOCK_ORIGIN_KEY] ?: true,
            useAutoDeviceSelect = prefs[USE_AUTO_DEVICE_SELECT_KEY] ?: true,
            useVolumeFix = prefs[USE_VOLUME_FIX_KEY] ?: false,
            volumeSyncMode = prefs[VOLUME_SYNC_MODE_KEY] ?: "delta",
            volumeAnchor = (prefs[VOLUME_ANCHOR_KEY] ?: 0.8f).coerceIn(0f, 1f)
        )
    }
}

suspend fun Context.saveSettings(settings: FixerSettings) {
    dataStore.edit { prefs ->
        prefs[USE_JS_ADBLOCK_KEY] = settings.useJSAdblock
        prefs[USE_U_BLOCK_ORIGIN_KEY] = settings.useUBlockOrigin
        prefs[USE_AUTO_DEVICE_SELECT_KEY] = settings.useAutoDeviceSelect
        prefs[USE_VOLUME_FIX_KEY] = settings.useVolumeFix
        prefs[VOLUME_SYNC_MODE_KEY] = settings.volumeSyncMode
        prefs[VOLUME_ANCHOR_KEY] = settings.volumeAnchor.coerceIn(0f, 1f)
    }
}

enum class VolumeFixUiMode(val label: String) {
    OFF("Выкл"),
    DELTA("Привязка к якорю (рекомендуется)"),
    SYNC("Синхронизировать")
}

@Composable
fun MyApp(modifier: Modifier = Modifier) {
    val isEnabled by GeckoBackgroundService.isRunning.collectAsState()
    val isLoading by GeckoBackgroundService.isLoading.collectAsState()
    //var isLoading by rememberSaveable() { mutableStateOf(false) }
    val context = LocalContext.current
    val settingsFlow = remember { context.getSettings() }
    val settings by settingsFlow.collectAsState(initial = FixerSettings())
    val scope = rememberCoroutineScope()
    var stage by rememberSaveable { mutableStateOf(Screen.SpotifyLoginCheck) }
    var isLoggedIn = false

    fun toggleGeckoBackgroundService(enable: Boolean) {
        if (enable) {
            GeckoBackgroundService.start(context)
        } else {
            GeckoBackgroundService.stop(context)
        }
    }

    DisposableEffect(Unit) {
//        GeckoBackgroundService.onPageStart = {
//            isLoading = true
//        }
//        GeckoBackgroundService.onPageStop = {
//            isLoading = false
//        }
        onDispose {
            GeckoBackgroundService.onPageStop = null
        }
    }

    Surface {
        when (stage) {
            Screen.SpotifyLoginCheck -> {
                SpotifyLoginCheck (
                    onSpotifyLoginSuccess = {
                        isLoggedIn = true

                        if(
                            canPostNotifications(context, false) &&
                            isBatteryOptimizationIgnored(context, false) &&
                            canDrawOverlays(context, false)
                        ) {
                            stage = Screen.Main
                        } else {
                            stage = Screen.Onboarding
                        }
                    },
                    onSpotifyLoginRequired = {
                        isLoggedIn = false
                        stage = Screen.Onboarding
                    }
                )
            }
            Screen.Onboarding -> {
                OnboardingScreen(
                    modifier = modifier,
                    onLoginButtonClicked = { stage = Screen.SpotifyLogin },
                    isAlreadyLoggedIn = isLoggedIn
                )
            }
            Screen.SpotifyLogin -> {
                SpotifyLoginScreen(
                    onSpotifyLoginSuccess = {
                        stage = Screen.Main
                    })
            }
            Screen.Main -> {
                MainScreen(
                    modifier = modifier,
                    isEnabled = isEnabled,
                    isLoading = isLoading,
                    onEnableClicked = { value -> toggleGeckoBackgroundService(value) },
                    currentSettings = settings,
                    onSettingChange = { newSettings ->
                        scope.launch { context.saveSettings(newSettings) }
                    }
                )
            }

            else -> { stage = Screen.Onboarding }
        }
    }
}

@Composable
fun SpotifyLoginCheck(
    modifier: Modifier = Modifier,
    onSpotifyLoginSuccess: () -> Unit,
    onSpotifyLoginRequired: () -> Unit
) {
    var context = LocalContext.current
    val app = context.applicationContext as MyApplication
    var runtime = app.geckoRuntime

    val executor = GeckoWebExecutor(runtime)
    val request = WebRequest.Builder("https://accounts.spotify.com/ru/login" +
            "?continue=https%3A%2F%2Fopen.spotify.com%2F").build()

    executor.fetch(request).accept { response ->
        if (response?.redirected == true)
            onSpotifyLoginSuccess()
        else
            onSpotifyLoginRequired()
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.fillMaxSize()
    ) {
        CircularProgressIndicator()
        Text("Проверяем вход в аккаунт Spotify...")
    }
}

fun canPostNotifications(context: Context, isInPreview: Boolean): Boolean {
    if (isInPreview) return true

    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

fun isBatteryOptimizationIgnored(context: Context, isInPreview: Boolean): Boolean {
    if (isInPreview) return false

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    val pm = context.getSystemService(PowerManager::class.java) ?: return false
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

fun canDrawOverlays(context: Context, isInPreview: Boolean): Boolean {
    if (isInPreview) return false

    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        Settings.canDrawOverlays(context)
    } else {
        true
    }
}

fun openBatteryOptimizationSettings(context: Context) {
    val packageName = context.packageName
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val isIgnoring = powerManager?.isIgnoringBatteryOptimizations(packageName) ?: false

    val candidates = buildList {
        if (!isIgnoring) {
            add(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        }
        add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        add(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
        )
        add(Intent(Settings.ACTION_SETTINGS))
    }

    for (intent in candidates) {
        if (context !is Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            // Пробуем следующий экран настроек
        } catch (_: SecurityException) {
            // На части прошивок прямой запрос может быть запрещён — уходим на fallback
        }
    }
}

@Composable
fun OnboardingScreen(
    modifier: Modifier = Modifier,
    onLoginButtonClicked: () -> Unit,
    isAlreadyLoggedIn: Boolean
) {
    val context = LocalContext.current
    val isInPreview = LocalInspectionMode.current

    var notificationsGranted by rememberSaveable { mutableStateOf(canPostNotifications(context, isInPreview)) };
    var backgroundGranted by rememberSaveable { mutableStateOf(isBatteryOptimizationIgnored(context, isInPreview)) };
    var overlaysGranted by rememberSaveable { mutableStateOf(canDrawOverlays(context, isInPreview)) };

    val allPermissionsGranted = notificationsGranted && backgroundGranted && overlaysGranted

    fun refreshPermissions() {
        notificationsGranted = canPostNotifications(context, isInPreview)
        backgroundGranted = isBatteryOptimizationIgnored(context, isInPreview)
        overlaysGranted = canDrawOverlays(context, isInPreview)
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsGranted = granted
    }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                backgroundGranted = isBatteryOptimizationIgnored(context, isInPreview)
                overlaysGranted = canDrawOverlays(context, isInPreview)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = modifier.fillMaxSize().padding(top = 20.dp, bottom = 92.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            Text(
                "Добро пожаловать в SpotiFixer!",
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.padding(bottom = 5.dp)
            )
            Text(
                "Для использования приложения необходимо " +
                        "предоставить некоторые разрешения, " +
                        "а также войти в ваш аккаунт Spotify.",
                modifier = Modifier.padding(vertical = 2.dp)
            )
            Text(
                "Данные об аккаунте храняться " +
                        "локально на вашем устройстве.",
                modifier = Modifier.padding(vertical = 2.dp)
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top,
            modifier = Modifier.padding(horizontal = 10.dp)
        ) {
            Text("Для работы приложения требуются следующие разрешения:")
            PermissionCard(
                "Отправка уведомлений",
                notificationsGranted,
                { launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
            )
            PermissionCard(
                "Работа в фоновом режиме",
                backgroundGranted,
                {
                    openBatteryOptimizationSettings(context)
                }
            )
            PermissionCard(
                "Наложение поверх других окон",
                overlaysGranted,
                {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                }
            )
            Text("Без них приложение будет работать нестабильно.")
        }

        Button(
            onClick = onLoginButtonClicked,
            enabled = allPermissionsGranted
        ) {
            Text(
                if(!isAlreadyLoggedIn)
                    "Войти в аккаунт Spotify"
                else
                    "Продолжить"
            )
        }
    }
}

@Composable
fun PermissionCard(
    permissionText: String,
    permissionGiven: Boolean,
    onPermissionGiveClick: () -> Unit,
) {
    Card(
        Modifier.padding(vertical = 4.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)
        ) {
            Text(
                permissionText,
                Modifier.weight(1f)
            )
            Row {
                Checkbox(
                    permissionGiven,
                    { },
                    enabled = false,
                    modifier = Modifier
                )
                Button(
                    onClick = onPermissionGiveClick,
                    enabled = !permissionGiven
                ) {
                    Text("Выдать")
                }
            }
        }
    }
}

@Composable
fun SpotifyLoginScreen(
    modifier: Modifier = Modifier,
    onSpotifyLoginSuccess: () -> Unit,
) {
    var context = LocalContext.current
    val app = context.applicationContext as MyApplication
    var runtime = app.geckoRuntime

    var session = remember {
        GeckoSession().apply {
            settings.allowJavascript = true

            navigationDelegate = object : GeckoSession.NavigationDelegate {
                override fun onLoadRequest(
                    session: GeckoSession,
                    request: GeckoSession.NavigationDelegate.LoadRequest
                ): GeckoResult<AllowOrDeny?>? {
                    val url = request.uri

                    if(url.startsWith("https://open.spotify.com")) {
                        onSpotifyLoginSuccess()
                    }

                    return super.onLoadRequest(session, request)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        session.open(runtime)
    }

    DisposableEffect(Unit) {
        onDispose {
            session.close()
        }
    }

    val geckoView = remember {
        GeckoView(context).apply {
            setSession(session)
        }
    }

    AndroidView(
        factory = { context ->
            geckoView
        },
        onRelease = { view ->
            view.releaseSession()
        },
        modifier = modifier.fillMaxSize()
    )

    LaunchedEffect(Unit) {
        session.loadUri(
            "https://accounts.spotify.com/ru/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
        )
    }
}

fun mapSettingsToUiMode(settings: FixerSettings): VolumeFixUiMode {
    if (!settings.useVolumeFix) return VolumeFixUiMode.OFF
    return if (settings.volumeSyncMode.equals("delta", ignoreCase = true)) {
        VolumeFixUiMode.DELTA
    } else {
        VolumeFixUiMode.SYNC
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    isEnabled: Boolean,
    isLoading: Boolean,
    onEnableClicked: (Boolean) -> Unit,
    currentSettings: FixerSettings,
    onSettingChange: (FixerSettings) -> Unit
) {
    var uiVolumeMode by remember {
        mutableStateOf(mapSettingsToUiMode(currentSettings))
    }

    LaunchedEffect(currentSettings.useVolumeFix, currentSettings.volumeSyncMode) {
        uiVolumeMode = mapSettingsToUiMode(currentSettings)
    }

    LaunchedEffect(currentSettings.useVolumeFix) {
        if (!currentSettings.useVolumeFix) {
            uiVolumeMode = VolumeFixUiMode.OFF
        } else if (uiVolumeMode == VolumeFixUiMode.OFF) {
            uiVolumeMode = VolumeFixUiMode.SYNC
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        Text(
            "SpotiFixer",
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.padding(top = 40.dp)
        )
        Text(
            "Включить SpotiFixer",
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 40.dp)
        )
        Switch(
            isEnabled,
            onEnableClicked,
            modifier = Modifier.scale(2f).padding(top = 30.dp, bottom = 50.dp)
        )

        if(isEnabled) {
            Text(
                "Расширенные параметры",
                style = MaterialTheme.typography.titleMedium,
            )

            Column(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .verticalScroll(rememberScrollState())
                    .fillMaxSize()
            ) {
//                Text(
//                    "Пропускать рекламу Spotify (В РАЗРАБОТКЕ)",
//                    fontWeight = FontWeight.Bold
//                )
//                Text(
//                    "Добавляет простой JS-скрипт для пропуска рекламы " +
//                            "Spotify на страницу. Помогает убрать " +
//                            "рекламные объявления, но иногда может ломаться. " +
//                            "Используйте uBlock Origin если перестанет работать.",
//                    style = MaterialTheme.typography.bodySmall
//                )
//                Switch(currentSettings.useJSAdblock, {
//                    onSettingChange(currentSettings.copy(useJSAdblock = it))
//                })
//
//                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text(
                    "Блокировать рекламу (uBlock Origin)",
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Активирует полноценный блокировщик рекламы " +
                            "для браузера, может работать стабильнее " +
                            "классического пропуска через JS.",
                    style = MaterialTheme.typography.bodySmall
                )
                Switch(currentSettings.useUBlockOrigin, {
                    onSettingChange(currentSettings.copy(useUBlockOrigin = it))
                })

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text(
                    "Автовыбор SpotiFixer в списке воспроизведения",
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Автоматически переключает воспроизведение на браузер " +
                            "запущенный SpotiFixer. Вы также можете сделать " +
                            "это вручную, изменив устройство в Spotify Connect.",
                    style = MaterialTheme.typography.bodySmall
                )
                Switch(currentSettings.useAutoDeviceSelect, {
                    onSettingChange(currentSettings.copy(useAutoDeviceSelect = it))
                })

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text(
                    "Исправить регулировку громкости (экспериментально)",
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Применяет некоторую магию костылей, чтобы при нажатии " +
                            "кнопок громкости в Spotify регулировалась громкость " +
                            "самого Android устройства, а не браузера.",
                    style = MaterialTheme.typography.bodySmall
                )
//                Switch(currentSettings.useVolumeFix, {
//                    onSettingChange(currentSettings.copy(useVolumeFix = it))
//                })

                VolumeFixModeDropdown(
                    useVolumeFix = currentSettings.useVolumeFix,
                    selectedMode = uiVolumeMode,
                    onModeSelected = { mode ->
                        uiVolumeMode = mode
                        when (mode) {
                            VolumeFixUiMode.OFF -> {
                                onSettingChange(currentSettings.copy(useVolumeFix = false))
                            }
                            VolumeFixUiMode.DELTA -> {
                                onSettingChange(
                                    currentSettings.copy(
                                        useVolumeFix = true,
                                        volumeSyncMode = "delta"
                                    )
                                )
                            }
                            VolumeFixUiMode.SYNC -> {
                                onSettingChange(
                                    currentSettings.copy(
                                        useVolumeFix = true,
                                        volumeSyncMode = "sync"
                                    )
                                )
                            }
                        }
                    }
                )

                if (uiVolumeMode == VolumeFixUiMode.DELTA) {
                    val anchorPercent = (currentSettings.volumeAnchor * 100f).roundToInt()
                    Text(
                        "Точка отсчёта: $anchorPercent%",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Slider(
                        value = currentSettings.volumeAnchor,
                        onValueChange = { newAnchor ->
                            onSettingChange(currentSettings.copy(volumeAnchor = newAnchor))
                        },
                        valueRange = 0f..1f
                    )
                }

            }
        }
    }

    if(isLoading) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f)) // Затемнение фона
                // Перехватываем все клики по экрану без эффекта ряби (ripple)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.medium,
            ) {
                ContainedLoadingIndicator(modifier = Modifier.padding(10.dp))
            }
        }
    }

    UpdateModal()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VolumeFixModeDropdown(
    useVolumeFix: Boolean,
    selectedMode: VolumeFixUiMode,
    onModeSelected: (VolumeFixUiMode) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val effectiveMode = if (!useVolumeFix) VolumeFixUiMode.OFF else selectedMode

    Column(modifier = modifier.fillMaxWidth()) {
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = effectiveMode.label,
                onValueChange = {},
                readOnly = true,
                //label = { Text("Режим громкости") },
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                },
                //colors = ExposedDropdownMenuDefaults.textFieldColors(),
                modifier = Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable)
            )

            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                VolumeFixUiMode.entries.forEach { mode ->
                    DropdownMenuItem(
                        text = { Text(mode.label) },
                        onClick = {
                            expanded = false
                            onModeSelected(mode)
                        },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                    )
                }
            }
        }
    }
}

suspend fun checkGitHubUpdate(
    owner: String,
    repo: String,
    currentVersionName: String
): UpdateInfo? = withContext(Dispatchers.IO) {
    val cleanCurrent = currentVersionName.removePrefix("v").trim()
    val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"

    val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("User-Agent", repo)
        connectTimeout = 8_000
        readTimeout = 8_000
    }

    try {
        if (conn.responseCode !in 200..299) return@withContext null

        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val tagName = json.optString("tag_name", "").trim()
        val cleanLatest = tagName.removePrefix("v")

        if (cleanLatest.isBlank() || cleanLatest == cleanCurrent) {
            return@withContext null
        }

        UpdateInfo(
            latestTag = if (tagName.startsWith("v")) tagName else "v$tagName",
            releaseUrl = json.optString(
                "html_url",
                "https://github.com/$owner/$repo/releases"
            ),
            releaseNotes = json.optString("body", "").trim()
        )
    } catch (_: Exception) {
        null
    } finally {
        conn.disconnect()
    }
}

fun openUrlInBrowser(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateModal(
    owner: String = "diveloper53",
    repo: String = "SpotiFixer"
) {
    val context = LocalContext.current
    var showSheet by remember { mutableStateOf(false) }
    var latestVersion by remember { mutableStateOf("") }
    var releaseNotes by remember { mutableStateOf("") }
    var releaseUrl by remember { mutableStateOf("https://github.com/$owner/$repo/releases") }

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true
    )
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) {
            try {
                val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
                val json = JSONObject(URL(apiUrl).readText())
                val tag = json.optString("tag_name").removePrefix("v")
                val current = BuildConfig.VERSION_NAME.removePrefix("v")
                if (tag.isNotBlank() && tag != current) {
                    Triple(
                        "v$tag",
                        json.optString("body").trim(),
                        json.optString("html_url", releaseUrl)
                    )
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }

        if (result != null) {
            latestVersion = result.first
            releaseNotes = result.second
            releaseUrl = result.third
            showSheet = true
        }
    }

    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            sheetState = sheetState,
            dragHandle = { BottomSheetDefaults.DragHandle() }
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    "Доступно обновление!",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    "v" + BuildConfig.VERSION_NAME.removePrefix("v") + " → " + latestVersion,
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    "Spotify постоянно обновляет защиту - мы добавляем новые обходы. " +
                            "Пожалуйста, обновите SpotiFixer, чтобы продолжать слушать музыку " +
                            "без рекламы и получать новые функции.",
                    modifier = Modifier.padding(vertical = 6.dp)
                )
                Text(
                    "Вы можете пропустить обновление, если оно застало вас в самый " +
                            "неподходящий момент. Однако правильная работа приложения не " +
                            "гарантируется.",
                    modifier = Modifier.padding(vertical = 6.dp)
                )

                if (releaseNotes.isNotBlank()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Text(
                                "Что нового:",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(releaseNotes)
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                sheetState.hide()
                                showSheet = false
                            }
                        }
                    ) {
                        Text("Напомнить позже")
                    }

                    Button(
                        onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(releaseUrl)))
                            scope.launch {
                                sheetState.hide()
                                showSheet = false
                            }
                        }
                    ) {
                        Text("Обновить сейчас")
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun SpotifyLoginCheckScreenPreview() {
    SpotiFixerTheme {
        SpotifyLoginCheck(onSpotifyLoginSuccess = {}, onSpotifyLoginRequired = {})
    }
}

@Preview(showBackground = true)
@Composable
fun OnboardingScreenPreview() {
    SpotiFixerTheme {
        OnboardingScreen(onLoginButtonClicked = {}, isAlreadyLoggedIn = true)
    }
}

@Preview(showBackground = true)
@Composable
fun MainScreenPreview() {
    SpotiFixerTheme {
        MainScreen(
            isEnabled = true,
            isLoading = false,
            onEnableClicked = {},
            currentSettings = FixerSettings(),
            onSettingChange = {}
        )
    }
}