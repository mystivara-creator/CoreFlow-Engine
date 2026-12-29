package io.coreflow.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.coreflow.AppCatalog
import io.coreflow.AppPreferences
import io.coreflow.BuildConfig
import io.coreflow.CoreFlowManager
import io.coreflow.CoreFlowOverlayService
import io.coreflow.NonRootAutonomousEngine
import io.coreflow.CoreFlowUpdateChecker
import io.coreflow.InstalledAppEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Activity
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.MiHome
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

@Composable
fun CoreFlowApp(
    themeModeIndex: Int,
    onThemeModeChange: (Int) -> Unit,
    pendingTab: Int? = null,
    pendingDialoguePrompt: String? = null,
    onConsumeDeepLink: () -> Unit = {},
    shizukuRefreshToken: Int = 0,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var activeDialoguePrompt by remember { mutableStateOf<String?>(null) }
    var showAboutScreen by rememberSaveable { mutableStateOf(false) }
    var showStudioScreen by rememberSaveable { mutableStateOf(false) }
    var proMode by remember { mutableStateOf(AppPreferences.isProMode(context)) }
    var glassStyleIndex by remember { mutableIntStateOf(AppPreferences.getGlassStyleIndex(context)) }
    var advancedTextures by remember { mutableStateOf(AppPreferences.getAdvancedTextures(context)) }
    var pollIntervalIndex by remember { mutableIntStateOf(AppPreferences.getPollIntervalIndex(context)) }
    var languageIndex by remember { mutableIntStateOf(AppPreferences.getLanguageIndex(context)) }
    var floatingNavBar by remember { mutableStateOf(AppPreferences.getFloatingNavBar(context)) }
    var navBadgesEnabled by remember { mutableStateOf(AppPreferences.getNavBadgesEnabled(context)) }
    val strings = rememberAppStrings(languageIndex)

    var hasRoot by remember { mutableStateOf<Boolean?>(null) }
    var privilegeMode by remember { mutableStateOf(CoreFlowManager.PrivilegeMode.LOCAL_READONLY) }
    var shizukuBinderAlive by remember { mutableStateOf(false) }
    var shizukuProviderLabel by remember { mutableStateOf("Shizuku / AxManager") }
    var status by remember { mutableStateOf<CoreFlowManager.DaemonStatus?>(null) }
    var lastError by remember { mutableStateOf<String?>(null) }
    var busyAction by remember { mutableStateOf(false) }
    var isManualRefreshing by remember { mutableStateOf(false) }

    var installedApps by remember { mutableStateOf<List<InstalledAppEntry>>(emptyList()) }
    var appsLoading by remember { mutableStateOf(false) }
    var appSearchQuery by rememberSaveable { mutableStateOf("") }
    var isAppSearchActive by rememberSaveable { mutableStateOf(false) }
    var journalText by remember { mutableStateOf<String?>(null) }
    var selfAuditReport by remember { mutableStateOf<CoreFlowManager.SelfAuditReport?>(null) }
    var auditBusy by remember { mutableStateOf(false) }
    var updateReport by remember { mutableStateOf<CoreFlowUpdateChecker.UpdateCheckReport?>(null) }
    var updateBusy by remember { mutableStateOf(false) }
    var neuralModelInfo by remember { mutableStateOf(CoreFlowManager.InstalledNeuralModelInfo()) }
    var neuralModelLoaded by remember { mutableStateOf(false) }
    var graphicsStackState by remember { mutableStateOf<io.coreflow.GraphicsApiController.GraphicsStackState?>(null) }
    var startupLoading by remember { mutableStateOf(true) }
    var startupStatusLabel by remember { mutableStateOf("") }
    var showOnboarding by remember { mutableStateOf(!AppPreferences.isOnboardingCompleted(context)) }
    var dismissedUpdatePopupVersion by rememberSaveable { mutableStateOf<String?>(null) }
    var notifGamingEnabled by remember { mutableStateOf(AppPreferences.isNotifGamingEnabled(context)) }
    var notifSecurityEnabled by remember { mutableStateOf(AppPreferences.isNotifSecurityEnabled(context)) }
    var notifThermalEnabled by remember { mutableStateOf(AppPreferences.isNotifThermalEnabled(context)) }
    var notifLearningEnabled by remember { mutableStateOf(AppPreferences.isNotifLearningEnabled(context)) }

    LaunchedEffect(pendingTab, pendingDialoguePrompt) {
        if (pendingTab != null || pendingDialoguePrompt != null) {
            val needsLiveTab = pendingTab == 2 || !pendingDialoguePrompt.isNullOrBlank()
            if (needsLiveTab && !proMode) {
                proMode = true
                AppPreferences.setProMode(context, true)
            }
            pendingTab?.let { if (it in 0..4) selectedTab = it }
            if (!pendingDialoguePrompt.isNullOrBlank()) {
                activeDialoguePrompt = pendingDialoguePrompt
            }
            showAboutScreen = false
            showStudioScreen = false
            onConsumeDeepLink()
        }
    }

    suspend fun runUpdateCheck(forceRefresh: Boolean, notifyUser: Boolean) {
        if (updateBusy) return
        updateBusy = true
        runCatching {
            val isRootMode = privilegeMode == CoreFlowManager.PrivilegeMode.ROOT_DAEMON
            val modMeta = if (isRootMode) {
                CoreFlowManager.getInstalledModuleMeta(status?.version)
            } else {
                CoreFlowManager.InstalledModuleMeta(
                    version = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE,
                    installed = true,
                )
            }
            val installed = CoreFlowUpdateChecker.InstalledSnapshot(
                appVersion = BuildConfig.VERSION_NAME,
                appVersionCode = BuildConfig.VERSION_CODE,
                moduleVersion = modMeta.version,
                moduleVersionCode = modMeta.versionCode,
                moduleInstalled = modMeta.installed,
            )
            CoreFlowUpdateChecker.checkForUpdates(context, installed, forceRefresh = forceRefresh)
        }.onSuccess { report ->
            updateReport = report
            if (notifyUser) {
                val msg = when (report.state) {
                    CoreFlowUpdateChecker.UpdateState.UP_TO_DATE -> strings.updateUpToDate
                    CoreFlowUpdateChecker.UpdateState.UPDATE_AVAILABLE ->
                        "${strings.updateAvailable}: v${report.latestVersion}"
                    CoreFlowUpdateChecker.UpdateState.PENDING_PUBLIC_RELEASE ->
                        "${strings.updatePendingRelease} (v${report.latestVersion})"
                    CoreFlowUpdateChecker.UpdateState.ERROR ->
                        report.errorMessage ?: strings.updateError
                }
                snackbarHostState.showSnackbar(msg)
            }
        }.onFailure { err ->
            if (notifyUser) {
                snackbarHostState.showSnackbar(err.message ?: strings.updateError)
            }
        }
        updateBusy = false
    }

    fun openTrustedUrl(rawUrl: String) {
        if (!CoreFlowUpdateChecker.isTrustedUrl(rawUrl)) {
            scope.launch { snackbarHostState.showSnackbar("Blocked untrusted URL") }
            return
        }
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure { err ->
            scope.launch { snackbarHostState.showSnackbar(err.message ?: "Unable to open browser") }
        }
    }

    suspend fun syncPrivilegeState(): CoreFlowManager.PrivilegeMode {
        val detected = CoreFlowManager.detectPrivilegeMode(context)
        if (detected == CoreFlowManager.PrivilegeMode.SHIZUKU_AXMANAGER &&
            (!NonRootAutonomousEngine.isPaused(context.applicationContext) ||
                NonRootAutonomousEngine.hasPendingGameModeRecovery(context.applicationContext))) {
            CoreFlowOverlayService.startAutonomous(context.applicationContext, intervalMs = 2500L)
        }
        privilegeMode = detected
        hasRoot = detected == CoreFlowManager.PrivilegeMode.ROOT_DAEMON
        shizukuBinderAlive = io.coreflow.ShizukuBridge.isBinderAlive()
        shizukuProviderLabel = io.coreflow.ShizukuBridge.detectProviderKind(context).let {
            if (it == io.coreflow.ShizukuBridge.ProviderKind.NONE) "Shizuku / AxManager" else it.displayName
        }
        return detected
    }

    LaunchedEffect(Unit) {
        val startedMs = System.currentTimeMillis()
        startupStatusLabel = if (strings.isIndonesian) "Memeriksa Root / Shizuku / AxManager..." else "Checking Root / Shizuku / AxManager..."
        withTimeoutOrNull(2200L) {
            val mode = syncPrivilegeState()
            if (mode != CoreFlowManager.PrivilegeMode.LOCAL_READONLY) {
                startupStatusLabel = if (mode == CoreFlowManager.PrivilegeMode.SHIZUKU_AXMANAGER) {
                    if (strings.isIndonesian) "Menyelaraskan telemetri $shizukuProviderLabel..." else "Syncing $shizukuProviderLabel telemetry..."
                } else {
                    if (strings.isIndonesian) "Menyelaraskan telemetri coreflowd..." else "Syncing coreflowd telemetry..."
                }
                CoreFlowManager.getStatus()
                    .onSuccess {
                        status = it
                        lastError = null
                        io.coreflow.CoreFlowNotificationManager.onStatusUpdate(context, it)
                    }
                    .onFailure { err ->
                        lastError = err.message ?: "Unable to reach CoreFlow backend"
                    }
            }
        }
        val elapsed = System.currentTimeMillis() - startedMs
        if (elapsed < 550L) {
            delay(550L - elapsed)
        }
        startupLoading = false
        delay(350L)
        runUpdateCheck(forceRefresh = false, notifyUser = false)
    }

    suspend fun refreshStatus() {
        val mode = if (privilegeMode == CoreFlowManager.PrivilegeMode.LOCAL_READONLY) {
            syncPrivilegeState()
        } else {
            privilegeMode
        }
        if (mode == CoreFlowManager.PrivilegeMode.LOCAL_READONLY) {
            lastError = null
            return
        }
        CoreFlowManager.getStatus()
            .onSuccess {
                status = it
                lastError = null
                io.coreflow.CoreFlowNotificationManager.onStatusUpdate(context, it)
            }
            .onFailure { err ->
                lastError = err.message ?: "Unable to reach CoreFlow backend"
            }
    }

    LaunchedEffect(shizukuRefreshToken) {
        if (shizukuRefreshToken > 0) {
            val mode = syncPrivilegeState()
            if (mode == CoreFlowManager.PrivilegeMode.SHIZUKU_AXMANAGER) {
                refreshStatus()
                snackbarHostState.showSnackbar(
                    if (strings.isIndonesian) {
                        "Terhubung ke $shizukuProviderLabel (UID 2000)"
                    } else {
                        "Connected to $shizukuProviderLabel (UID 2000)"
                    },
                )
            }
        }
    }

    fun triggerPullRefresh() {
        if (isManualRefreshing) return
        scope.launch {
            isManualRefreshing = true
            syncPrivilegeState()
            refreshStatus()
            if (selectedTab == 4 && privilegeMode == CoreFlowManager.PrivilegeMode.ROOT_DAEMON) {
                neuralModelInfo = CoreFlowManager.getInstalledNeuralModelInfo()
                neuralModelLoaded = true
            }
            if ((selectedTab == 3 || selectedTab == 4) && privilegeMode == CoreFlowManager.PrivilegeMode.ROOT_DAEMON) {
                graphicsStackState = io.coreflow.GraphicsApiController.inspectGraphicsStack(status?.graphics)
            }
            delay(360L)
            isManualRefreshing = false
        }
    }

    // SAF Profile Export Launcher
    val exportProfileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val currentStatus = status ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val payload = CoreFlowManager.buildShareableProfileJson(currentStatus)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                } ?: error("Cannot open output stream")
            }.onSuccess {
                snackbarHostState.showSnackbar("Profile exported (${currentStatus.hardware.socModel})")
            }.onFailure { err ->
                snackbarHostState.showSnackbar(err.message ?: "Export failed")
            }
        }
    }

    // SAF Profile Import Launcher
    val importProfileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busyAction = true
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Cannot read profile file")
                CoreFlowManager.importShareableProfileJson(raw, status?.hardware?.socModel.orEmpty()).getOrThrow()
            }.onSuccess { res ->
                refreshStatus()
                val note = if (res.socMismatchWarning) {
                    "Imported ${res.appliedCount} settings (note: source SoC ${res.sourceSoc} differs)"
                } else {
                    "Imported ${res.appliedCount} settings cleanly"
                }
                snackbarHostState.showSnackbar(note)
            }.onFailure { err ->
                snackbarHostState.showSnackbar(err.message ?: "Import failed")
            }
            busyAction = false
        }
    }

    // SAF CFW2 Micro-Model Import Launcher (bounded <= 16 KB read + CRC32 validation before root install)
    val importCfw2Launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busyAction = true
            runCatching {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val out = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(4096)
                        var total = 0
                        while (total <= 16384) {
                            val n = stream.read(chunk)
                            if (n <= 0) break
                            out.write(chunk, 0, n)
                            total += n
                        }
                        if (total > 16384) error("File exceeds 16 KB CFW2 safety cap")
                        out.toByteArray()
                    } ?: error("Cannot read CFW2 file")
                }
                CoreFlowManager.installCfw2Model(raw).getOrThrow()
            }.onSuccess { info ->
                delay(600L)
                neuralModelInfo = CoreFlowManager.getInstalledNeuralModelInfo()
                refreshStatus()
                snackbarHostState.showSnackbar(
                    "CFW2 installed (${info.sizeBytes} B, ${info.activation}, ${info.crc32Hex})",
                )
            }.onFailure { err ->
                snackbarHostState.showSnackbar(err.message ?: "CFW2 import failed")
            }
            busyAction = false
        }
    }

    BackHandler(enabled = isAppSearchActive) {
        isAppSearchActive = false
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, pollIntervalIndex, startupLoading) {
        if (startupLoading) return@LaunchedEffect
        val intervalMs = AppPreferences.pollIntervalValuesMs[pollIntervalIndex]
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            CoreFlowOverlayService.setCompanionUiVisible(true)
            try {
                syncPrivilegeState()
                refreshStatus()
                while (isActive) {
                    delay(intervalMs)
                    refreshStatus()
                }
            } finally {
                CoreFlowOverlayService.setCompanionUiVisible(false)
            }
        }
    }

    LaunchedEffect(startupLoading) {
        if (!startupLoading && installedApps.isEmpty() && !appsLoading) {
            delay(650L)
            if (installedApps.isEmpty() && !appsLoading) {
                appsLoading = true
                installedApps = AppCatalog.loadLaunchableApps(context)
                appsLoading = false
            }
        }
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab != 3 && isAppSearchActive) {
            isAppSearchActive = false
        }
        if (selectedTab == 3) {
            if (installedApps.isEmpty() && !appsLoading) {
                appsLoading = true
                installedApps = AppCatalog.loadLaunchableApps(context)
                appsLoading = false
            }
            if (graphicsStackState == null && privilegeMode == CoreFlowManager.PrivilegeMode.ROOT_DAEMON) {
                graphicsStackState = io.coreflow.GraphicsApiController.inspectGraphicsStack(status?.graphics)
            }
        }
        if (selectedTab == 4) {
            if (!neuralModelLoaded && privilegeMode == CoreFlowManager.PrivilegeMode.ROOT_DAEMON) {
                neuralModelInfo = CoreFlowManager.getInstalledNeuralModelInfo()
                neuralModelLoaded = true
            }
            if (graphicsStackState == null && privilegeMode == CoreFlowManager.PrivilegeMode.ROOT_DAEMON) {
                graphicsStackState = io.coreflow.GraphicsApiController.inspectGraphicsStack(status?.graphics)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.surface),
    ) {
        if (showOnboarding) {
            CoreFlowOnboardingScreen(
                isIndonesian = strings.isIndonesian,
                onFinish = {
                    AppPreferences.setOnboardingCompleted(context, true)
                    showOnboarding = false
                },
            )
        } else {
            val activeRoute = when {
                showAboutScreen -> 1
                showStudioScreen -> 2
                else -> 0
            }
            AnimatedContent(
                targetState = activeRoute,
                modifier = Modifier
                    .fillMaxSize()
                    .background(MiuixTheme.colorScheme.surface),
                transitionSpec = {
                    iosParallaxRouteTransition(isForward = targetState > initialState)
                },
                label = "CoreFlowRouteTransition",
            ) { route ->
        if (route == 1) {
            AboutScreen(
                strings = strings,
                daemonVersion = status?.version,
                onBack = { showAboutScreen = false },
            )
            return@AnimatedContent
        }
        if (route == 2) {
            CoreFlowStudioScreen(
                isIndonesian = strings.isIndonesian,
                proMode = proMode,
                status = status,
                graphicsStackState = graphicsStackState,
                onToggleProMode = { enabled ->
                    proMode = enabled
                    AppPreferences.setProMode(context, enabled)
                },
                onBack = { showStudioScreen = false },
            )
            return@AnimatedContent
        }

        val scrollBehavior = MiuixScrollBehavior()
        val dnaLearnedCount = status?.appDnaEntries?.size ?: 0
        val excludedCount = status?.apps?.excluded?.size ?: 0
        val tabTitles = listOf(
            strings.titleHome,
            strings.titleControl,
            strings.titleLive,
            if (!proMode) {
                if (strings.isIndonesian) "Aplikasi" else "Apps"
            } else {
                strings.titleApps
            },
            strings.titleSettings,
        )
        val tabSubtitles = listOf(
            if (!proMode) {
                val st = status
                when {
                    st == null -> if (strings.isIndonesian) "Menghubungkan..." else "Connecting..."
                    !st.isRunning -> if (strings.isIndonesian) "Engine Berhenti" else "Engine Stopped"
                    st.inspectionMode -> if (strings.isIndonesian) "Dijeda · Mode Pabrik" else "Paused · Stock Mode"
                    st.thermalGuardActive -> if (strings.isIndonesian) "Menjaga Suhu Tetap Aman" else "Thermal Guard Active"
                    st.mode.equals("GAMING", ignoreCase = true) -> if (strings.isIndonesian) "Mode Gaming · Responsif" else "Gaming Mode · Responsive"
                    else -> if (strings.isIndonesian) "Otomatis · Adem & Mulus" else "Autonomous · Cool & Smooth"
                }
            } else {
                status?.let {
                    val hz = it.hardware.refreshHz
                    "v${it.version} · ${if (it.isRunning) "${hz} Hz" else strings.statusStopped}"
                } ?: "Autonomous Engine"
            },
            if (!proMode) {
                if (strings.isIndonesian) "Kontrol Otomatis" else "Autonomous Controls"
            } else {
                strings.subControl
            },
            strings.subLive,
            if (!proMode) {
                if (excludedCount > 0) {
                    if (strings.isIndonesian) "$excludedCount pabrik · $dnaLearnedCount dipelajari" else "$excludedCount stock · $dnaLearnedCount learned"
                } else {
                    if (strings.isIndonesian) "$dnaLearnedCount dipelajari" else "$dnaLearnedCount learned"
                }
            } else {
                "$excludedCount ${strings.activeOverridesSuffix} · $dnaLearnedCount DNA"
            },
            strings.subSettings,
        )

        val homeIcon = MiuixIcons.Symbol.MiHome.toImageVector()
        val controlIcon = MiuixIcons.Symbol.Tune.toImageVector()
        val liveIcon = MiuixIcons.Symbol.Activity.toImageVector()
        val appsIcon = MiuixIcons.Symbol.GridView.toImageVector()
        val settingsIcon = MiuixIcons.Symbol.Settings.toImageVector()

        val navTabs = buildList {
            add(NavTabSpec(0, homeIcon, strings.tabHome))
            add(
                NavTabSpec(
                    1,
                    controlIcon,
                    strings.tabControl,
                    badgeCount = if (proMode && navBadgesEnabled) (status?.semanticKnobsActive ?: 0) else 0,
                ),
            )
            if (proMode) {
                add(NavTabSpec(2, liveIcon, strings.tabLive))
            }
            add(
                NavTabSpec(
                    3,
                    appsIcon,
                    strings.tabApps,
                    badgeCount = if (navBadgesEnabled) excludedCount else 0,
                ),
            )
            add(
                NavTabSpec(
                    4,
                    settingsIcon,
                    strings.tabSettings,
                    badgeCount = if (navBadgesEnabled && (updateReport?.state == CoreFlowUpdateChecker.UpdateState.UPDATE_AVAILABLE ||
                            updateReport?.state == CoreFlowUpdateChecker.UpdateState.PENDING_PUBLIC_RELEASE)
                    ) {
                        1
                    } else {
                        0
                    },
                ),
            )
        }

        val initialPageIdx = navTabs.indexOfFirst { it.index == selectedTab }.coerceAtLeast(0)
        val pagerState = rememberPagerState(
            initialPage = initialPageIdx,
            pageCount = { navTabs.size },
        )

        fun selectTab(tabIndex: Int) {
            if (selectedTab != tabIndex) {
                selectedTab = tabIndex
            }
            val targetPage = navTabs.indexOfFirst { it.index == tabIndex }.coerceIn(0, navTabs.lastIndex)
            if (pagerState.currentPage != targetPage || pagerState.currentPageOffsetFraction != 0f) {
                scope.launch {
                    pagerState.animateScrollToPage(targetPage)
                }
            }
        }

        LaunchedEffect(proMode) {
            if (!proMode && selectedTab == 2) {
                selectedTab = 0
            }
            val targetPage = navTabs.indexOfFirst { it.index == selectedTab }.coerceIn(0, navTabs.lastIndex)
            if (pagerState.currentPage != targetPage) {
                pagerState.scrollToPage(targetPage)
            }
        }

        LaunchedEffect(pagerState.settledPage) {
            val settled = navTabs.getOrNull(pagerState.settledPage)
            if (settled != null && settled.index != selectedTab) {
                selectedTab = settled.index
            }
        }

        LaunchedEffect(selectedTab) {
            val targetPage = navTabs.indexOfFirst { it.index == selectedTab }.coerceIn(0, navTabs.lastIndex)
            if (pagerState.currentPage != targetPage) {
                pagerState.scrollToPage(targetPage)
            }
        }

        val surfaceColor = MiuixTheme.colorScheme.surface
        val blurSupported = isRuntimeShaderSupported()
        val blurActive = advancedTextures && blurSupported
        val backdrop = if (blurActive) {
            rememberLayerBackdrop(backgroundColor = surfaceColor)
        } else {
            null
        }
        val isFrostedGlass = glassStyleIndex == 1

        Scaffold(
            containerColor = surfaceColor,
            topBar = {
                GlassTopAppBar(
                    title = tabTitles[selectedTab],
                    progressiveBlur = blurActive,
                    backdrop = backdrop,
                    scrollBehavior = scrollBehavior,
                    actions = {
                        GlassIconButton(
                            onClick = { triggerPullRefresh() },
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Refresh),
                                contentDescription = "Refresh",
                                tint = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    },
                )
            },
            bottomBar = {
                if (selectedTab == 3 && isAppSearchActive) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        val searchFallbackLayer = rememberGraphicsLayer()
                        IosLiquidGlassKeyboardSearchBar(
                            query = appSearchQuery,
                            onQueryChange = { appSearchQuery = it },
                            onClose = { isAppSearchActive = false },
                            backdropLayer = searchFallbackLayer,
                            contentPosInRoot = Offset.Zero,
                            advancedTextures = false,
                            isFrostedGlass = isFrostedGlass,
                        )
                    }
                } else if (floatingNavBar) {
                    val glassItems = remember(navTabs) {
                        navTabs.map { tab ->
                            GlassNavigationItem(
                                icon = tab.icon,
                                label = tab.label,
                                badge = if (tab.badgeCount > 0) {
                                    {
                                        Badge {
                                            Text(if (tab.badgeCount > 99) "99+" else "${tab.badgeCount}")
                                        }
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                    GlassNavigationBar(
                        items = glassItems,
                        selectedIndex = pagerState.currentPage.coerceIn(0, navTabs.lastIndex),
                        onSelect = { pageIdx ->
                            navTabs.getOrNull(pageIdx)?.let { selectTab(it.index) }
                        },
                        backdrop = backdrop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        trailingAction = if (selectedTab == 3) {
                            {
                                GlassIconButton(
                                    onClick = { isAppSearchActive = true },
                                    backdrop = backdrop,
                                    inheritTopBarMaterial = false,
                                    size = GlassNavigationBarDefaults.Height,
                                ) {
                                    Icon(
                                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Search),
                                        contentDescription = "Search apps",
                                        tint = if (appSearchQuery.isNotBlank()) {
                                            MiuixTheme.colorScheme.primary
                                        } else {
                                            MiuixTheme.colorScheme.onBackground
                                        },
                                    )
                                }
                            }
                        } else {
                            null
                        },
                    )
                } else {
                    val barColor = if (blurActive && backdrop != null) Color.Transparent else surfaceColor
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (selectedTab == 3) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = 16.dp, bottom = 10.dp),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                GlassIconButton(
                                    onClick = { isAppSearchActive = true },
                                    backdrop = backdrop,
                                    inheritTopBarMaterial = false,
                                    size = 52.dp,
                                ) {
                                    Icon(
                                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Search),
                                        contentDescription = "Search apps",
                                        tint = if (appSearchQuery.isNotBlank()) {
                                            MiuixTheme.colorScheme.primary
                                        } else {
                                            MiuixTheme.colorScheme.onBackground
                                        },
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (blurActive && backdrop != null) {
                                        Modifier.textureBlur(
                                            backdrop = backdrop,
                                            shape = RectangleShape,
                                            blurRadius = 25f,
                                            colors = BlurDefaults.blurColors(
                                                blendColors = listOf(
                                                    BlendColorEntry(color = surfaceColor.copy(alpha = 0.8f)),
                                                ),
                                            ),
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .background(barColor),
                        ) {
                            NavigationBar(color = barColor) {
                                for (tab in navTabs) {
                                    NavigationBarItem(
                                        selected = selectedTab == tab.index,
                                        onClick = { selectTab(tab.index) },
                                        icon = tab.icon,
                                        label = tab.label,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(state = snackbarHostState) },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
            ) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    key = { page -> navTabs.getOrNull(page)?.index ?: page },
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    val tabId = navTabs.getOrNull(page)?.index ?: 0
                    when (tabId) {
                    0 -> HomeTab(
                        strings = strings,
                        hasRoot = hasRoot,
                        status = status,
                        lastError = lastError,
                        busy = busyAction,
                        isRefreshing = isManualRefreshing,
                        contentPadding = innerPadding,
                        scrollBehavior = scrollBehavior,
                        onRefresh = { triggerPullRefresh() },
                        onTogglePause = { paused ->
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.setPaused(paused)
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar(
                                            if (paused) "CoreFlow paused (OEM A/B mode)" else "CoreFlow autonomous resumed",
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to toggle pause")
                                    }
                                busyAction = false
                            }
                        },
                        onToggleBypass = { enabled ->
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.setPowerControl("bypass_charging", if (enabled) "true" else "false")
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar(
                                            if (enabled) "Bypass Charging enabled (CFJ4)" else "Bypass Charging disabled",
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to toggle bypass")
                                    }
                                busyAction = false
                            }
                        },
                        onStartDaemon = {
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.startDaemon()
                                    .onSuccess {
                                        delay(900L)
                                        refreshStatus()
                                        snackbarHostState.showSnackbar("Starting CoreFlow daemon...")
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to start daemon")
                                    }
                                busyAction = false
                            }
                        },
                        onOpenDialogue = { prompt ->
                            if (!prompt.isNullOrBlank()) {
                                activeDialoguePrompt = prompt
                            }
                            if (proMode) {
                                selectTab(2)
                            } else {
                                proMode = true
                                AppPreferences.setProMode(context, true)
                                selectedTab = 2
                            }
                        },
                        updateReport = updateReport,
                        onOpenUpdateCenter = { selectTab(4) },
                        proMode = proMode,
                        onOpenStudio = { showStudioScreen = true },
                        onSkipLearning = {
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.skipSystemLearning()
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar(
                                            if (strings.isIndonesian) {
                                                "Kalibrasi awal diselesaikan · evaluasi mandiri berkala 6 jam aktif"
                                            } else {
                                                "Initial calibration finalized · 6-hour self-evaluation active"
                                            },
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to finalize calibration")
                                    }
                                busyAction = false
                            }
                        },
                        onRestartLearning = {
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.restartSystemLearning()
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar(
                                            if (strings.isIndonesian) {
                                                "Kalibrasi & koreksi mandiri 1–2 hari dimulai ulang (optimasi tetap aktif)"
                                            } else {
                                                "Restarted 1–2 day active calibration & self-correction overlay"
                                            },
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to restart observation")
                                    }
                                busyAction = false
                            }
                        },
                        onToggleProMode = { enabled ->
                            proMode = enabled
                            AppPreferences.setProMode(context, enabled)
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    if (enabled) {
                                        if (strings.isIndonesian) "Mode Pro aktif" else "Pro Mode enabled"
                                    } else {
                                        if (strings.isIndonesian) "Mode Sederhana aktif" else "Simple Mode enabled"
                                    },
                                )
                            }
                        },
                        privilegeMode = privilegeMode,
                        shizukuProviderLabel = shizukuProviderLabel,
                        shizukuBinderAlive = shizukuBinderAlive,
                        onConnectShizuku = {
                            scope.launch {
                                val alive = io.coreflow.ShizukuBridge.isBinderAlive()
                                shizukuBinderAlive = alive
                                if (!alive) {
                                    snackbarHostState.showSnackbar(
                                        if (strings.isIndonesian) {
                                            "Jalankan Shizuku atau AxManager terlebih dahulu (via Wireless Debugging), lalu ketuk lagi."
                                        } else {
                                            "Start Shizuku or AxManager first (via Wireless Debugging), then tap again."
                                        },
                                    )
                                } else if (io.coreflow.ShizukuBridge.hasPermission()) {
                                    syncPrivilegeState()
                                    refreshStatus()
                                    snackbarHostState.showSnackbar(
                                        if (strings.isIndonesian) {
                                            "Terhubung ke $shizukuProviderLabel (UID 2000)"
                                        } else {
                                            "Connected to $shizukuProviderLabel (UID 2000)"
                                        },
                                    )
                                } else {
                                    val requested = io.coreflow.ShizukuBridge.requestPermission()
                                    if (!requested) {
                                        snackbarHostState.showSnackbar(
                                            if (strings.isIndonesian) {
                                                "Gagal meminta izin Shizuku/AxManager"
                                            } else {
                                                "Unable to request Shizuku/AxManager permission"
                                            },
                                        )
                                    }
                                }
                            }
                        },
                        onDisableConflict = { modId ->
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.disableConflictingModule(modId)
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar(
                                            if (strings.isIndonesian) {
                                                "Modul $modId dinonaktifkan · reboot untuk menerapkan sepenuhnya"
                                            } else {
                                                "Disabled $modId · reboot to take full effect"
                                            },
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to disable $modId")
                                    }
                                busyAction = false
                            }
                        },
                    )

                    1 -> ControlHubTab(
                        strings = strings,
                        status = status,
                        busy = busyAction,
                        isRefreshing = isManualRefreshing,
                        contentPadding = innerPadding,
                        scrollBehavior = scrollBehavior,
                        onRefresh = { triggerPullRefresh() },
                        onToggleFeature = { key, label, enabled ->
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.setFeatureToggle(key, enabled)
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar("$label ${if (enabled) "enabled" else "disabled"}")
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to update $label")
                                    }
                                busyAction = false
                            }
                        },
                        onSetPowerControl = { key, value, msg ->
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.setPowerControl(key, value)
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar(msg)
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to update power control")
                                    }
                                busyAction = false
                            }
                        },
                        onMessage = { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        },
                        proMode = proMode,
                        onOpenStudio = { showStudioScreen = true },
                        onToggleProMode = { enabled ->
                            proMode = enabled
                            AppPreferences.setProMode(context, enabled)
                        },
                    )

                    2 -> LiveFeedTab(
                        strings = strings,
                        status = status,
                        isRefreshing = isManualRefreshing,
                        contentPadding = innerPadding,
                        scrollBehavior = scrollBehavior,
                        onRefresh = { triggerPullRefresh() },
                        pendingPrompt = activeDialoguePrompt,
                        onConsumePrompt = { activeDialoguePrompt = null },
                        onTogglePause = { paused ->
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.setPaused(paused)
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar(
                                            if (paused) "CoreFlow paused (OEM A/B mode)" else "CoreFlow autonomous resumed",
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to toggle pause")
                                    }
                                busyAction = false
                            }
                        },
                        onResolveTamper = { nodePath ->
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.resolveTamper(nodePath, "RESYNC")
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar("CFAE Sovereign RESYNC verified")
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to resync node")
                                    }
                                busyAction = false
                            }
                        },
                        isActivePage = selectedTab == 2,
                    )

                    3 -> AppsTab(
                        strings = strings,
                        apps = installedApps,
                        loading = appsLoading,
                        bypassOnGaming = status?.powerConfig?.bypassOnGaming == true,
                        excludedApps = status?.apps?.excluded.orEmpty(),
                        appDnaEntries = status?.appDnaEntries.orEmpty(),
                        isRefreshing = isManualRefreshing,
                        contentPadding = innerPadding,
                        scrollBehavior = scrollBehavior,
                        onReloadApps = {
                            scope.launch {
                                appsLoading = true
                                installedApps = AppCatalog.loadLaunchableApps(context)
                                refreshStatus()
                                appsLoading = false
                            }
                        },
                        onToggleExcluded = { pkg, excluded ->
                            val currentExcluded = status?.apps?.excluded.orEmpty()
                            scope.launch {
                                CoreFlowManager.setAppExcluded(pkg, excluded, currentExcluded)
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar(
                                            if (excluded) "$pkg -> Stock OEM (Excluded)" else "$pkg -> Autonomous",
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to update exclusion")
                                    }
                            }
                        },
                        graphicsStackState = graphicsStackState,
                        onSetAppGraphicsDriver = { pkg, mode ->
                            val current = graphicsStackState ?: return@AppsTab
                            scope.launch {
                                busyAction = true
                                val (_, msg) = io.coreflow.GraphicsApiController.setAppGraphicsDriver(pkg, mode, current)
                                graphicsStackState = io.coreflow.GraphicsApiController.inspectGraphicsStack(status?.graphics)
                                snackbarHostState.showSnackbar(msg)
                                busyAction = false
                            }
                        },
                        privilegeMode = privilegeMode,
                        onOptimizeAppArt = { pkg ->
                            scope.launch {
                                busyAction = true
                                snackbarHostState.showSnackbar(
                                    if (strings.isIndonesian) "Mengompilasi ART speed-profile untuk $pkg..." else "Compiling ART speed-profile for $pkg...",
                                )
                                CoreFlowManager.compileAppSpeedProfile(pkg)
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar(
                                            if (strings.isIndonesian) "ART speed-profile selesai untuk $pkg" else "ART speed-profile compiled for $pkg",
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "ART optimization failed")
                                    }
                                busyAction = false
                            }
                        },
                        proMode = proMode,
                        searchQuery = appSearchQuery,
                        isSearchActive = isAppSearchActive,
                        onOpenSearch = { isAppSearchActive = true },
                        onClearSearch = { appSearchQuery = "" },
                    )

                    4 -> SystemTab(
                        strings = strings,
                        status = status,
                        updateReport = updateReport,
                        updateBusy = updateBusy,
                        journalText = journalText,
                        selfAuditReport = selfAuditReport,
                        auditBusy = auditBusy,
                        busy = busyAction,
                        isRefreshing = isManualRefreshing,
                        themeModeIndex = themeModeIndex,
                        pollIntervalIndex = pollIntervalIndex,
                        languageIndex = languageIndex,
                        floatingNavBar = floatingNavBar,
                        navBadgesEnabled = navBadgesEnabled,
                        contentPadding = innerPadding,
                        scrollBehavior = scrollBehavior,
                        onRefresh = { triggerPullRefresh() },
                        onCheckUpdates = {
                            scope.launch { runUpdateCheck(forceRefresh = true, notifyUser = true) }
                        },
                        onOpenTrustedUrl = { url -> openTrustedUrl(url) },
                        onThemeModeChange = { newIdx ->
                            onThemeModeChange(newIdx)
                            scope.launch {
                                snackbarHostState.showSnackbar("Theme: ${AppPreferences.themeModeLabels[newIdx]}")
                            }
                        },
                        onPollIntervalChange = { newIdx ->
                            pollIntervalIndex = newIdx
                            AppPreferences.setPollIntervalIndex(context, newIdx)
                            scope.launch {
                                snackbarHostState.showSnackbar("Refresh rate: ${AppPreferences.pollIntervalLabels[newIdx]}")
                            }
                        },
                        onLanguageChange = { newIdx ->
                            languageIndex = newIdx
                            AppPreferences.setLanguageIndex(context, newIdx)
                            scope.launch {
                                snackbarHostState.showSnackbar("Language: ${AppPreferences.languageLabels[newIdx]}")
                            }
                        },
                        onFloatingNavBarChange = { enabled ->
                            floatingNavBar = enabled
                            AppPreferences.setFloatingNavBar(context, enabled)
                        },
                        onNavBadgesChange = { enabled ->
                            navBadgesEnabled = enabled
                            AppPreferences.setNavBadgesEnabled(context, enabled)
                        },
                        onExportProfile = {
                            exportProfileLauncher.launch("coreflow-profile-v${BuildConfig.VERSION_NAME}.json")
                        },
                        onImportProfile = {
                            importProfileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                        neuralModelInfo = neuralModelInfo,
                        onImportCfw2 = {
                            importCfw2Launcher.launch(arrayOf("application/octet-stream", "*/*"))
                        },
                        onRemoveCfw2 = {
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.removeCustomCfw2Model()
                                    .onSuccess {
                                        delay(600L)
                                        neuralModelInfo = CoreFlowManager.getInstalledNeuralModelInfo()
                                        refreshStatus()
                                        snackbarHostState.showSnackbar("Reverted to built-in Embedded RLS-MLP")
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to remove CFW2")
                                    }
                                busyAction = false
                            }
                        },
                        graphicsStackState = graphicsStackState,
                        onRefreshGraphicsStack = {
                            scope.launch {
                                busyAction = true
                                graphicsStackState = io.coreflow.GraphicsApiController.inspectGraphicsStack(status?.graphics)
                                snackbarHostState.showSnackbar(
                                    if (strings.isIndonesian) "Stack API Grafis diperbarui" else "Graphics API stack refreshed",
                                )
                                busyAction = false
                            }
                        },
                        onSetHwuiRenderer = { mode ->
                            scope.launch {
                                busyAction = true
                                val vkAvail = graphicsStackState?.vulkanAvailable
                                    ?: (status?.graphics?.vulkanAvailable == true)
                                val (_, msg) = io.coreflow.GraphicsApiController.setRuntimeHwuiRenderer(mode, vkAvail)
                                graphicsStackState = io.coreflow.GraphicsApiController.inspectGraphicsStack(status?.graphics)
                                snackbarHostState.showSnackbar(msg)
                                busyAction = false
                            }
                        },
                        onToggleGlobalAngle = { enabled ->
                            scope.launch {
                                busyAction = true
                                val angleAvail = graphicsStackState?.angleAvailable
                                    ?: (status?.graphics?.angleAvailable == true)
                                val (_, msg) = io.coreflow.GraphicsApiController.setGlobalAngleMode(enabled, angleAvail)
                                graphicsStackState = io.coreflow.GraphicsApiController.inspectGraphicsStack(status?.graphics)
                                snackbarHostState.showSnackbar(msg)
                                busyAction = false
                            }
                        },
                        onFlushShaderCache = {
                            scope.launch {
                                busyAction = true
                                val (_, msg) = io.coreflow.GraphicsApiController.flushGpuShaderCaches()
                                graphicsStackState = io.coreflow.GraphicsApiController.inspectGraphicsStack(status?.graphics)
                                snackbarHostState.showSnackbar(msg)
                                busyAction = false
                            }
                        },
                        onResetGraphicsStack = {
                            scope.launch {
                                busyAction = true
                                val (_, msg) = io.coreflow.GraphicsApiController.resetGraphicsStackToStock()
                                graphicsStackState = io.coreflow.GraphicsApiController.inspectGraphicsStack(status?.graphics)
                                snackbarHostState.showSnackbar(msg)
                                busyAction = false
                            }
                        },
                        proMode = proMode,
                        onToggleProMode = { enabled ->
                            proMode = enabled
                            AppPreferences.setProMode(context, enabled)
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    if (enabled) {
                                        if (strings.isIndonesian) "Mode Pro aktif" else "Pro Mode enabled"
                                    } else {
                                        if (strings.isIndonesian) "Mode Sederhana aktif" else "Simple Mode enabled"
                                    },
                                )
                            }
                        },
                        onOpenStudio = { showStudioScreen = true },
                        glassStyleIndex = glassStyleIndex,
                        advancedTextures = advancedTextures,
                        onGlassStyleChange = { idx ->
                            glassStyleIndex = idx
                            AppPreferences.setGlassStyleIndex(context, idx)
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    "${if (strings.isIndonesian) "Gaya kaca" else "Visual style"}: ${AppPreferences.glassStyleLabels[idx]}",
                                )
                            }
                        },
                        onAdvancedTexturesChange = { enabled ->
                            advancedTextures = enabled
                            AppPreferences.setAdvancedTextures(context, enabled)
                        },
                        onRunSelfAudit = {
                            scope.launch {
                                auditBusy = true
                                CoreFlowManager.runSelfAudit(status, strings.isIndonesian)
                                    .onSuccess { report ->
                                        selfAuditReport = report
                                        snackbarHostState.showSnackbar(
                                            if (report.passedAll) strings.auditPassAll else strings.auditAttention,
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Self-audit failed")
                                    }
                                auditBusy = false
                            }
                        },
                        onShareSelfAudit = { summary ->
                            runCatching {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "CoreFlow Engine v${BuildConfig.VERSION_NAME} Health Audit")
                                    putExtra(Intent.EXTRA_TEXT, summary)
                                }
                                context.startActivity(Intent.createChooser(intent, strings.shareAudit))
                            }.onFailure { err ->
                                scope.launch {
                                    snackbarHostState.showSnackbar(err.message ?: "Failed to share audit")
                                }
                            }
                        },
                        onLoadJournal = {
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.getJournalJson()
                                    .onSuccess { journalText = it }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to read CFJ4 journal")
                                    }
                                busyAction = false
                            }
                        },
                        onShareDiag = {
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.getDiagJson()
                                    .onSuccess { diagJson ->
                                        runCatching {
                                            val dir = File(context.cacheDir, "diag").apply { mkdirs() }
                                            val outFile = File(dir, "coreflow-diag-v${BuildConfig.VERSION_NAME}.json")
                                            outFile.writeText(diagJson)
                                            val uri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                outFile,
                                            )
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/json"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                putExtra(Intent.EXTRA_SUBJECT, "CoreFlow Engine v${BuildConfig.VERSION_NAME} Diagnostics")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(
                                                Intent.createChooser(shareIntent, "Share CoreFlow Diagnostics"),
                                            )
                                        }.onFailure { err ->
                                            snackbarHostState.showSnackbar(err.message ?: "Failed to share diag bundle")
                                        }
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to export --diag")
                                    }
                                busyAction = false
                            }
                        },
                        onResetOemMap = {
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.resetOemCollaborationMap()
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar(
                                            if (strings.isIndonesian) {
                                                "Peta Kolaborasi OEM direset — aktif penuh setelah restart daemon"
                                            } else {
                                                "OEM Collaboration Map cleared — takes full effect on next daemon cycle"
                                            },
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to reset OEM map")
                                    }
                                busyAction = false
                            }
                        },
                        onRollback = {
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.rollbackBaseline()
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar("OEM baseline restored via CFJ4")
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Rollback failed")
                                    }
                                busyAction = false
                            }
                        },
                        onOpenAbout = { showAboutScreen = true },
                        notifGamingEnabled = notifGamingEnabled,
                        notifSecurityEnabled = notifSecurityEnabled,
                        notifThermalEnabled = notifThermalEnabled,
                        notifLearningEnabled = notifLearningEnabled,
                        onToggleNotifGaming = { enabled ->
                            notifGamingEnabled = enabled
                            AppPreferences.setNotifGamingEnabled(context, enabled)
                        },
                        onToggleNotifSecurity = { enabled ->
                            notifSecurityEnabled = enabled
                            AppPreferences.setNotifSecurityEnabled(context, enabled)
                        },
                        onToggleNotifThermal = { enabled ->
                            notifThermalEnabled = enabled
                            AppPreferences.setNotifThermalEnabled(context, enabled)
                        },
                        onToggleNotifLearning = { enabled ->
                            notifLearningEnabled = enabled
                            AppPreferences.setNotifLearningEnabled(context, enabled)
                        },
                        onToggleAutoGamingThermalBypass = { enabled ->
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.setPowerControl("auto_gaming_thermal_bypass", if (enabled) "true" else "false")
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar(
                                            if (strings.isIndonesian) {
                                                if (enabled) "Auto Gaming Thermal Bypass (≥39.5°C) aktif"
                                                else "Auto Gaming Thermal Bypass dimatikan"
                                            } else {
                                                if (enabled) "Auto Gaming Thermal Bypass (≥39.5°C) enabled"
                                                else "Auto Gaming Thermal Bypass disabled"
                                            },
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to update thermal bypass")
                                    }
                                busyAction = false
                            }
                        },
                        onToggleAutoDisableConflicts = { enabled ->
                            scope.launch {
                                busyAction = true
                                CoreFlowManager.setAutoDisableConflicts(enabled)
                                    .onSuccess {
                                        refreshStatus()
                                        snackbarHostState.showSnackbar(
                                            if (strings.isIndonesian) {
                                                if (enabled) "Auto-Disable konflik modul aktif" else "Auto-Disable konflik modul dimatikan"
                                            } else {
                                                if (enabled) "Auto-disable conflicting modules enabled" else "Auto-disable conflicting modules disabled"
                                            },
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Failed to update conflict setting")
                                    }
                                busyAction = false
                            }
                        },
                    )
                }
                }
            }
        }
        }
        }

        AnimatedVisibility(
            visible = startupLoading,
            exit = fadeOut(tween(340, easing = IosPushPopEasing)) +
                scaleOut(targetScale = 1.07f, animationSpec = tween(340, easing = IosPushPopEasing)),
        ) {
            CoreFlowStartupSplash(
                isIndonesian = strings.isIndonesian,
                statusLabel = startupStatusLabel,
            )
        }

        val activeUpdate = updateReport
        if (!startupLoading &&
            !showOnboarding &&
            activeUpdate != null &&
            activeUpdate.state == CoreFlowUpdateChecker.UpdateState.UPDATE_AVAILABLE &&
            dismissedUpdatePopupVersion != activeUpdate.latestVersion
        ) {
            CoreFlowUpdatePopupDialog(
                isIndonesian = strings.isIndonesian,
                report = activeUpdate,
                onOpenUpdateCenter = {
                    showAboutScreen = false
                    selectedTab = 4
                },
                onDirectDownload = { url -> openTrustedUrl(url) },
                onDismiss = {
                    dismissedUpdatePopupVersion = activeUpdate.latestVersion
                },
            )
        }
    }
}
