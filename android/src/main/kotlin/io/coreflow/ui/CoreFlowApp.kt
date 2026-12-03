package io.coreflow.ui

import android.content.Intent
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader as AndroidShader
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.core.content.FileProvider
import io.coreflow.AppCatalog
import io.coreflow.AppPreferences
import io.coreflow.BuildConfig
import io.coreflow.CoreFlowManager
import io.coreflow.CoreFlowUpdateChecker
import io.coreflow.InstalledAppEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.ListView
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Stopwatch
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import java.io.File

private data class NavTabSpec(
    val index: Int,
    val icon: ImageVector,
    val label: String,
    val badgeCount: Int = 0,
)

@Composable
fun CoreFlowApp(
    themeModeIndex: Int,
    onThemeModeChange: (Int) -> Unit,
    pendingTab: Int? = null,
    pendingDialoguePrompt: String? = null,
    onConsumeDeepLink: () -> Unit = {},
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
    var status by remember { mutableStateOf<CoreFlowManager.DaemonStatus?>(null) }
    var lastError by remember { mutableStateOf<String?>(null) }
    var busyAction by remember { mutableStateOf(false) }
    var isManualRefreshing by remember { mutableStateOf(false) }

    var installedApps by remember { mutableStateOf<List<InstalledAppEntry>>(emptyList()) }
    var appsLoading by remember { mutableStateOf(false) }
    var journalText by remember { mutableStateOf<String?>(null) }
    var selfAuditReport by remember { mutableStateOf<CoreFlowManager.SelfAuditReport?>(null) }
    var auditBusy by remember { mutableStateOf(false) }
    var updateReport by remember { mutableStateOf<CoreFlowUpdateChecker.UpdateCheckReport?>(null) }
    var updateBusy by remember { mutableStateOf(false) }
    var neuralModelInfo by remember { mutableStateOf(CoreFlowManager.InstalledNeuralModelInfo()) }
    var graphicsStackState by remember { mutableStateOf<io.coreflow.GraphicsApiController.GraphicsStackState?>(null) }
    var startupLoading by remember { mutableStateOf(true) }
    var startupStatusLabel by remember { mutableStateOf("") }
    var showOnboarding by remember { mutableStateOf(!AppPreferences.isOnboardingCompleted(context)) }
    var dismissedUpdatePopupVersion by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(pendingTab, pendingDialoguePrompt) {
        if (pendingTab != null || pendingDialoguePrompt != null) {
            pendingTab?.let { if (it in 0..4) selectedTab = it }
            if (!pendingDialoguePrompt.isNullOrBlank()) {
                activeDialoguePrompt = pendingDialoguePrompt
            }
            showAboutScreen = false
            onConsumeDeepLink()
        }
    }

    suspend fun runUpdateCheck(forceRefresh: Boolean, notifyUser: Boolean) {
        if (updateBusy) return
        updateBusy = true
        runCatching {
            val modMeta = CoreFlowManager.getInstalledModuleMeta(status?.version)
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

    LaunchedEffect(Unit) {
        val startedMs = System.currentTimeMillis()
        startupStatusLabel = if (strings.isIndonesian) "Memeriksa akses root..." else "Checking root access..."
        withTimeoutOrNull(1800L) {
            hasRoot = CoreFlowManager.checkRootAccess()
            if (hasRoot == true) {
                startupStatusLabel = if (strings.isIndonesian) "Menyelaraskan telemetri coreflowd..." else "Syncing coreflowd telemetry..."
                CoreFlowManager.getStatus()
                    .onSuccess {
                        status = it
                        lastError = null
                    }
                    .onFailure { err ->
                        lastError = err.message ?: "Unable to reach coreflowd"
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
        val rootOk = hasRoot ?: CoreFlowManager.checkRootAccess().also { hasRoot = it }
        if (!rootOk) {
            lastError = "Root access not granted. Allow superuser in Magisk, KernelSU, or APatch."
            return
        }
        CoreFlowManager.getStatus()
            .onSuccess {
                status = it
                lastError = null
            }
            .onFailure { err ->
                lastError = err.message ?: "Unable to reach coreflowd"
            }
    }

    fun triggerPullRefresh() {
        if (isManualRefreshing) return
        scope.launch {
            isManualRefreshing = true
            hasRoot = CoreFlowManager.checkRootAccess()
            refreshStatus()
            if (selectedTab == 4) {
                neuralModelInfo = CoreFlowManager.getInstalledNeuralModelInfo()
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

    LaunchedEffect(pollIntervalIndex) {
        hasRoot = CoreFlowManager.checkRootAccess()
        val intervalMs = AppPreferences.pollIntervalValuesMs[pollIntervalIndex]
        while (isActive) {
            refreshStatus()
            delay(intervalMs)
        }
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab == 3) {
            if (installedApps.isEmpty() && !appsLoading) {
                appsLoading = true
                installedApps = AppCatalog.loadLaunchableApps(context)
                appsLoading = false
            }
            if (graphicsStackState == null) {
                graphicsStackState = io.coreflow.GraphicsApiController.inspectGraphicsStack(status?.graphics)
            }
        }
        if (selectedTab == 4) {
            neuralModelInfo = CoreFlowManager.getInstalledNeuralModelInfo()
            graphicsStackState = io.coreflow.GraphicsApiController.inspectGraphicsStack(status?.graphics)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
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
                transitionSpec = {
                    if (targetState > initialState) {
                        (slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally(tween(240)) { -it / 6 } + fadeOut(tween(180)))
                    } else {
                        (slideInHorizontally(tween(240)) { -it / 6 } + fadeIn(tween(200))) togetherWith
                            (slideOutHorizontally(tween(240)) { it / 3 } + fadeOut(tween(180)))
                    }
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
                    "v${it.version} · ${if (it.isRunning) "PID ${it.pid} · ${hz}Hz" else strings.statusStopped}"
                } ?: "Zero-Profile Autonomous"
            },
            if (!proMode) {
                if (strings.isIndonesian) "Kontrol Harian Otomatis" else "Everyday Autonomous Controls"
            } else {
                strings.subControl
            },
            strings.subLive,
            if (!proMode) {
                if (excludedCount > 0) {
                    if (strings.isIndonesian) "$excludedCount mode pabrik · $dnaLearnedCount dipelajari" else "$excludedCount stock · $dnaLearnedCount learned"
                } else {
                    if (strings.isIndonesian) "Otomatis · $dnaLearnedCount dipelajari" else "Autonomous · $dnaLearnedCount learned"
                }
            } else {
                "$excludedCount ${strings.activeOverridesSuffix} · $dnaLearnedCount DNA"
            },
            strings.subSettings,
        )

        val navTabs = buildList {
            add(NavTabSpec(0, MiuixIcons.Home, strings.tabHome))
            add(
                NavTabSpec(
                    1,
                    MiuixIcons.Tune,
                    strings.tabControl,
                    badgeCount = if (proMode && navBadgesEnabled) (status?.semanticKnobsActive ?: 0) else 0,
                ),
            )
            if (proMode) {
                add(NavTabSpec(2, MiuixIcons.Stopwatch, strings.tabLive))
            }
            add(
                NavTabSpec(
                    3,
                    MiuixIcons.ListView,
                    strings.tabApps,
                    badgeCount = if (navBadgesEnabled) excludedCount else 0,
                ),
            )
            add(
                NavTabSpec(
                    4,
                    MiuixIcons.Settings,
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
                pagerState.animateScrollToPage(targetPage, animationSpec = tween(260))
            }
        }

        val pagerProgress = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
            .coerceIn(0f, (navTabs.size - 1).coerceAtLeast(0).toFloat())
        val backdropLayer = rememberGraphicsLayer()
        var contentPosInRoot by remember { mutableStateOf(Offset.Zero) }
        val surfaceColor = MiuixTheme.colorScheme.surface
        val isFrostedGlass = glassStyleIndex == 1

        Scaffold(
            topBar = {
                TopAppBar(
                    title = tabTitles[selectedTab],
                    subtitle = tabSubtitles[selectedTab],
                    color = Color.Transparent,
                    scrollBehavior = scrollBehavior,
                    actions = {
                        IconButton(
                            onClick = { triggerPullRefresh() },
                            modifier = Modifier.padding(end = 6.dp),
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Refresh,
                                contentDescription = "Refresh",
                                tint = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    },
                )
            },
            bottomBar = {
                if (floatingNavBar) {
                    HyperOsFloatingPillNavBar(
                        tabs = navTabs,
                        selectedIndex = selectedTab,
                        pagerProgress = pagerProgress,
                        backdropLayer = backdropLayer,
                        contentPosInRoot = contentPosInRoot,
                        advancedTextures = advancedTextures,
                        isFrostedGlass = isFrostedGlass,
                        onSelect = { selectedTab = it },
                    )
                } else {
                    NavigationBar {
                        for (tab in navTabs) {
                            NavigationBarItem(
                                selected = selectedTab == tab.index,
                                onClick = { selectedTab = tab.index },
                                icon = tab.icon,
                                label = tab.label,
                            )
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(state = snackbarHostState) },
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                // Layer 0: Swipeable Tab Pager recorded in a single pass for real GPU glass blur
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 0,
                    key = { page -> navTabs.getOrNull(page)?.index ?: page },
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { coords ->
                            val pos = coords.positionInRoot()
                            if ((pos - contentPosInRoot).getDistanceSquared() > 0.25f) {
                                contentPosInRoot = pos
                            }
                        }
                        .drawWithContent {
                            if (advancedTextures && size.width >= 1f && size.height >= 1f) {
                                backdropLayer.record {
                                    drawRect(color = surfaceColor)
                                    this@drawWithContent.drawContent()
                                }
                                drawLayer(backdropLayer)
                            } else {
                                drawContent()
                            }
                        },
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
                            selectedTab = 2
                        },
                        updateReport = updateReport,
                        onOpenUpdateCenter = { selectedTab = 4 },
                        proMode = proMode,
                        onOpenStudio = { showStudioScreen = true },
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
                        proMode = proMode,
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
                    )
                }
                }

                // Layer 1: Assertive HyperOS 4 Top Progressive GPU Blur & Gradient Fade Curtain
                HyperOsBoundaryBlurCurtain(
                    isTop = true,
                    height = innerPadding.calculateTopPadding() + 34.dp,
                    backdropLayer = backdropLayer,
                    contentPosInRoot = contentPosInRoot,
                    surfaceColor = surfaceColor,
                    advancedTextures = advancedTextures,
                    isFrostedGlass = isFrostedGlass,
                    modifier = Modifier.align(Alignment.TopCenter),
                )

                // Layer 2: Assertive HyperOS 4 Bottom Progressive GPU Blur & Gradient Fade Curtain
                HyperOsBoundaryBlurCurtain(
                    isTop = false,
                    height = innerPadding.calculateBottomPadding() + 42.dp,
                    backdropLayer = backdropLayer,
                    contentPosInRoot = contentPosInRoot,
                    surfaceColor = surfaceColor,
                    advancedTextures = advancedTextures,
                    isFrostedGlass = isFrostedGlass,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        }
        }

        AnimatedVisibility(
            visible = startupLoading,
            exit = fadeOut(tween(280)),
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

/**
 * Apple iOS 27 Scroll Edge Effect + 2-tier progressive GPU blur at top & bottom boundaries.
 * Keeps TopAppBar titles and subtitles razor sharp (eliminating scrolled-card text collision)
 * while visibly dissolving scrolled cards into smooth optical glass beneath.
 */
@Composable
private fun HyperOsBoundaryBlurCurtain(
    isTop: Boolean,
    height: Dp,
    backdropLayer: GraphicsLayer,
    contentPosInRoot: Offset,
    surfaceColor: Color,
    advancedTextures: Boolean,
    isFrostedGlass: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var curtainPosInRoot by remember { mutableStateOf(Offset.Zero) }
    var deepPosInRoot by remember { mutableStateOf(Offset.Zero) }

    val midBlurPx = with(density) { (if (isFrostedGlass) 20.dp else 14.dp).toPx() }
    val deepBlurPx = with(density) { (if (isFrostedGlass) 40.dp else 30.dp).toPx() }

    val midMaskBrush = remember(isTop) {
        if (isTop) {
            Brush.verticalGradient(
                0.00f to Color.Black,
                0.56f to Color.Black,
                0.82f to Color.Black.copy(alpha = 0.45f),
                1.00f to Color.Transparent,
            )
        } else {
            Brush.verticalGradient(
                0.00f to Color.Transparent,
                0.20f to Color.Black.copy(alpha = 0.45f),
                0.50f to Color.Black,
                1.00f to Color.Black,
            )
        }
    }

    val deepMaskBrush = remember(isTop) {
        if (isTop) {
            Brush.verticalGradient(
                0.00f to Color.Black,
                0.52f to Color.Black.copy(alpha = 0.82f),
                1.00f to Color.Transparent,
            )
        } else {
            Brush.verticalGradient(
                0.00f to Color.Transparent,
                0.50f to Color.Black.copy(alpha = 0.80f),
                1.00f to Color.Black,
            )
        }
    }

    val scrimBrush = remember(isTop, surfaceColor, advancedTextures, isFrostedGlass) {
        val peakAlpha = when {
            !advancedTextures -> 0.98f
            isTop -> 0.92f
            isFrostedGlass -> 0.82f
            else -> 0.68f
        }
        val midAlpha = when {
            !advancedTextures -> 0.86f
            isTop -> 0.68f
            isFrostedGlass -> 0.46f
            else -> 0.30f
        }
        val tailAlpha = when {
            !advancedTextures -> 0.34f
            isTop -> 0.22f
            isFrostedGlass -> 0.14f
            else -> 0.08f
        }
        if (isTop) {
            Brush.verticalGradient(
                0.00f to surfaceColor.copy(alpha = peakAlpha),
                0.54f to surfaceColor.copy(alpha = midAlpha),
                0.82f to surfaceColor.copy(alpha = tailAlpha),
                1.00f to Color.Transparent,
            )
        } else {
            Brush.verticalGradient(
                0.00f to Color.Transparent,
                0.22f to surfaceColor.copy(alpha = tailAlpha),
                0.54f to surfaceColor.copy(alpha = midAlpha),
                1.00f to surfaceColor.copy(alpha = peakAlpha),
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                if ((pos - curtainPosInRoot).getDistanceSquared() > 0.25f) {
                    curtainPosInRoot = pos
                }
            },
    ) {
        if (advancedTextures) {
            // Tier 1: Wide soft progressive blur transition band
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = midMaskBrush, blendMode = BlendMode.DstIn)
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            clip = true
                            renderEffect = BlurEffect(midBlurPx, midBlurPx, TileMode.Clamp)
                        }
                        .drawWithContent {
                            if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                                translate(
                                    left = contentPosInRoot.x - curtainPosInRoot.x,
                                    top = contentPosInRoot.y - curtainPosInRoot.y,
                                ) {
                                    drawLayer(backdropLayer)
                                }
                            }
                        },
                )
            }

            // Tier 2: Deep outer-edge optical blur band (nearest status bar / gesture bar)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height * 0.66f)
                    .align(if (isTop) Alignment.TopCenter else Alignment.BottomCenter)
                    .onGloballyPositioned { coords ->
                        val pos = coords.positionInRoot()
                        if ((pos - deepPosInRoot).getDistanceSquared() > 0.25f) {
                            deepPosInRoot = pos
                        }
                    }
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = deepMaskBrush, blendMode = BlendMode.DstIn)
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            clip = true
                            renderEffect = BlurEffect(deepBlurPx, deepBlurPx, TileMode.Clamp)
                        }
                        .drawWithContent {
                            if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                                translate(
                                    left = contentPosInRoot.x - deepPosInRoot.x,
                                    top = contentPosInRoot.y - deepPosInRoot.y,
                                ) {
                                    drawLayer(backdropLayer)
                                }
                            }
                        },
                )
            }
        }

        // Scroll Edge legibility veil (keeps header & dock crisp while preserving live optical blur)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimBrush),
        )
    }
}

/**
 * Apple iOS 27 Liquid Glass AGSL optical shader (API 33+):
 * Implements Apple's Clear vs Tinted Liquid Glass material chained directly after GPU blur:
 * - Analytical capsule SDF + Snell's Law curved edge lensing (strong optical bending along rim)
 * - Optical RGB prism dispersion along the curved bevel (Clear style)
 * - Luminous vibrancy lift so underlying content glows through crystal instead of turning muddy
 * - Etched micro-frost satin grain & elevated legibility contrast (Tinted style)
 * - Directional Fresnel top-edge reflection + bottom caustic bounce
 */
private const val HYPEROS_LIQUID_GLASS_AGSL = """
    uniform shader uContent;
    uniform float2 iResolution;
    uniform float uRefraction;
    uniform float uChromatic;
    uniform float uVibrancy;
    uniform float uFrosted;
    uniform float uIsDark;

    float sdCapsule(float2 p, float2 halfSize, float radius) {
        float2 q = abs(p) - (halfSize - float2(radius, radius));
        return length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - radius;
    }

    float hash12(float2 p) {
        float3 p3 = fract(float3(p.x, p.y, p.x) * 0.1031);
        p3 += dot(p3, p3.yzx + float3(33.33, 33.33, 33.33));
        return fract((p3.x + p3.y) * p3.z);
    }

    half4 main(float2 fragCoord) {
        float2 size = max(iResolution, float2(4.0, 4.0));
        float2 center = size * 0.5;
        float2 p = fragCoord - center;
        float radius = min(center.x, center.y);

        float d = sdCapsule(p, center, radius);
        float depth = max(-d, 0.0);

        float2 eps = float2(1.0, 0.0);
        float gx = sdCapsule(p + eps.xy, center, radius) - sdCapsule(p - eps.xy, center, radius);
        float gy = sdCapsule(p + eps.yx, center, radius) - sdCapsule(p - eps.yx, center, radius);
        float2 grad = float2(gx, gy);
        float2 normal = grad / max(length(grad), 0.0001);

        // Curved optical meniscus profile (flat crystal interior -> steep lens curvature at rim)
        float bevelWidth = max(radius * 0.74, 15.0);
        float edgeT = clamp(1.0 - (depth / bevelWidth), 0.0, 1.0);
        float curve = edgeT * edgeT * (2.35 - 1.35 * edgeT);

        // Snell's Law inward ray bending + subtle convex crystal magnification
        float2 convexPull = (p / max(radius, 1.0)) * (radius * 0.042 * (1.0 - uFrosted));
        float2 refractOffset = normal * (curve * uRefraction) + convexPull * (1.0 - edgeT * 0.40);

        float2 minB = float2(1.0, 1.0);
        float2 maxB = size - float2(1.0, 1.0);
        float2 baseCoord = clamp(fragCoord - refractOffset, minB, maxB);
        half4 centerSample = uContent.eval(baseCoord);

        half3 rgb = centerSample.rgb;
        if (uChromatic > 0.01) {
            float chromaShift = curve * uChromatic;
            float2 rCoord = clamp(baseCoord - normal * chromaShift, minB, maxB);
            float2 bCoord = clamp(baseCoord + normal * chromaShift, minB, maxB);
            rgb = half3(
                uContent.eval(rCoord).r,
                centerSample.g,
                uContent.eval(bCoord).b
            );
        }

        // Optical vibrancy lift (keeps Clear Liquid Glass vivid and Tinted glass rich)
        half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));
        rgb = mix(half3(luma, luma, luma), rgb, half(uVibrancy));

        // Fine crystalline satin micro-grain on Tinted Liquid Glass
        if (uFrosted > 0.5) {
            float grain = (hash12(floor(fragCoord)) - 0.5) * 0.022;
            half g = half(grain);
            rgb += half3(g, g, g);
        }

        // Clear (transparent crystal) vs Tinted (elevated contrast tint)
        if (uIsDark > 0.5) {
            half darkScale = half(0.95 - 0.22 * uFrosted);
            half darkLift = half(0.025 + 0.045 * uFrosted);
            rgb = clamp(rgb * darkScale + half3(darkLift, darkLift, darkLift), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));
        } else {
            half lightMix = half(0.08 + 0.28 * uFrosted);
            rgb = clamp(mix(rgb, half3(1.0, 1.0, 1.0), lightMix), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));
        }

        // Directional Fresnel rim specular + crisp liquid caustic glow along top & bottom curvature
        float rimBand = smoothstep(0.58, 1.0, edgeT);
        float topLight = clamp(dot(normal, normalize(float2(-0.18, -0.98))), 0.0, 1.0);
        float bottomBounce = clamp(dot(normal, normalize(float2(0.20, 0.98))), 0.0, 1.0);
        float specular = rimBand * (topLight * (0.54 - 0.24 * uFrosted) + bottomBounce * (0.24 - 0.10 * uFrosted));
        float topSheen = smoothstep(0.46, 0.0, fragCoord.y / size.y) * (0.085 - 0.045 * uFrosted);
        half specVal = half((specular + topSheen) * (uIsDark > 0.5 ? 0.58 : 0.94));

        rgb = clamp(rgb + half3(specVal, specVal, specVal), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));
        return half4(rgb, half(1.0));
    }
"""

internal fun buildHyperOsGlassRenderEffect(
    sizePx: IntSize,
    blurRadiusPx: Float,
    refractionPx: Float,
    chromaticPx: Float,
    isFrostedGlass: Boolean,
    dark: Boolean,
): RenderEffect {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && sizePx.width > 4 && sizePx.height > 4) {
        val chained = runCatching {
            val shader = RuntimeShader(HYPEROS_LIQUID_GLASS_AGSL).apply {
                setFloatUniform("iResolution", sizePx.width.toFloat(), sizePx.height.toFloat())
                setFloatUniform("uRefraction", refractionPx)
                setFloatUniform("uChromatic", chromaticPx)
                setFloatUniform("uVibrancy", if (isFrostedGlass) 1.20f else if (dark) 1.48f else 1.44f)
                setFloatUniform("uFrosted", if (isFrostedGlass) 1f else 0f)
                setFloatUniform("uIsDark", if (dark) 1f else 0f)
            }
            val blurEffect = AndroidRenderEffect.createBlurEffect(
                blurRadiusPx,
                blurRadiusPx,
                AndroidShader.TileMode.CLAMP,
            )
            val opticalEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "uContent")
            AndroidRenderEffect.createChainEffect(opticalEffect, blurEffect).asComposeRenderEffect()
        }.getOrNull()
        if (chained != null) return chained
    }
    return BlurEffect(blurRadiusPx, blurRadiusPx, TileMode.Clamp)
}

/**
 * iOS Floating Glass Dock bottom navigation bar:
 * - Floating pill capsule with real-time frosted glass blur (Clear / Tinted), thin glossy
 *   rim highlight, and soft floating drop shadow beneath.
 * - Active tab indicator enlarges and protrudes like a 3D convex Liquid Glass droplet with
 *   real-time magnifying optical refraction, curved dome specular highlights, and caustic rim,
 *   making the active tab stand out unmistakably (zero blue accent).
 */
@Composable
private fun HyperOsFloatingPillNavBar(
    tabs: List<NavTabSpec>,
    selectedIndex: Int,
    pagerProgress: Float,
    backdropLayer: GraphicsLayer,
    contentPosInRoot: Offset,
    advancedTextures: Boolean,
    isFrostedGlass: Boolean,
    onSelect: (Int) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val pillShape = RoundedCornerShape(999.dp)

    var pillPosInRoot by remember { mutableStateOf(Offset.Zero) }
    var pillSizePx by remember { mutableStateOf(IntSize.Zero) }
    var dropletPosInRoot by remember { mutableStateOf(Offset.Zero) }
    var dropletSizePx by remember { mutableStateOf(IntSize.Zero) }
    var dragSlotFloat by remember { mutableStateOf<Float?>(null) }
    var isScrubbing by remember { mutableStateOf(false) }
    var lastScrubSlot by remember { mutableIntStateOf(-1) }

    val maxSlot = (tabs.size - 1).coerceAtLeast(0).toFloat()
    val targetSlot = (dragSlotFloat ?: pagerProgress).coerceIn(0f, maxSlot)
    val animatedSlot by animateFloatAsState(
        targetValue = targetSlot,
        animationSpec = if (isScrubbing) {
            spring(dampingRatio = 0.86f, stiffness = 920f)
        } else {
            spring(dampingRatio = 0.68f, stiffness = 420f)
        },
        label = "floatingGlassSlot",
    )
    val scrubLift by animateFloatAsState(
        targetValue = if (isScrubbing) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 480f),
        label = "floatingGlassScrubLift",
    )

    // Floating Frosted Glass Dock optical profile:
    // Clear = smooth 14.dp frosted blur + 14.dp Snell's Law edge refraction; Tinted = deep 30.dp satin frosted blur
    val dockBlurPx = with(density) { (if (isFrostedGlass) 30.dp else 14.dp).toPx() }
    val dockRefractPx = with(density) { (if (isFrostedGlass) 5.dp else 14.dp).toPx() }
    val dockChromaPx = with(density) { (if (isFrostedGlass) 0.dp else 2.2.dp).toPx() }

    val dockRenderEffect = remember(pillSizePx, dockBlurPx, dockRefractPx, dockChromaPx, isFrostedGlass, dark) {
        buildHyperOsGlassRenderEffect(
            sizePx = pillSizePx,
            blurRadiusPx = dockBlurPx,
            refractionPx = dockRefractPx,
            chromaticPx = dockChromaPx,
            isFrostedGlass = isFrostedGlass,
            dark = dark,
        )
    }

    // 3D Liquid Glass Droplet optical lens profile: crystal-clear convex magnification + strong edge bending
    val dropletBlurPx = with(density) { 3.5.dp.toPx() }
    val dropletRefractPx = with(density) { 18.dp.toPx() }
    val dropletChromaPx = with(density) { 2.6.dp.toPx() }
    val dropletRenderEffect = remember(dropletSizePx, dropletBlurPx, dropletRefractPx, dropletChromaPx, dark) {
        buildHyperOsGlassRenderEffect(
            sizePx = dropletSizePx,
            blurRadiusPx = dropletBlurPx,
            refractionPx = dropletRefractPx,
            chromaticPx = dropletChromaPx,
            isFrostedGlass = false,
            dark = dark,
        )
    }

    // Frosted dock veil + thin glossy specular rim
    val glassVeilBrush = when {
        !advancedTextures -> Brush.verticalGradient(
            if (dark) {
                listOf(Color(0xFF1C1C1E).copy(alpha = 0.94f), Color(0xFF161618).copy(alpha = 0.94f))
            } else {
                listOf(Color.White.copy(alpha = 0.95f), Color(0xFFF5F7FA).copy(alpha = 0.95f))
            },
        )
        isFrostedGlass -> Brush.verticalGradient(
            if (dark) {
                listOf(Color(0xFF1E2028).copy(alpha = 0.64f), Color(0xFF14161D).copy(alpha = 0.72f))
            } else {
                listOf(Color(0xFFFCFDFF).copy(alpha = 0.64f), Color(0xFFF1F5FA).copy(alpha = 0.56f))
            },
        )
        else -> Brush.verticalGradient(
            if (dark) {
                listOf(Color(0xFF20242E).copy(alpha = 0.34f), Color(0xFF12151C).copy(alpha = 0.42f))
            } else {
                listOf(Color.White.copy(alpha = 0.44f), Color(0xFFF3F6FB).copy(alpha = 0.32f))
            },
        )
    }

    val capsuleRimBrush = when {
        dark -> Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isFrostedGlass) 0.28f else 0.42f),
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.16f),
            ),
        )
        else -> Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.98f),
                Color.White.copy(alpha = 0.52f),
                Color.Black.copy(alpha = 0.09f),
            ),
        )
    }

    val activeInk = if (dark) Color(0xFFFFFFFF) else Color(0xFF0A0C12)
    val inactiveInk = if (dark) Color(0xFF9AA3B2) else Color(0xFF4B525E)
    val dockHeight = 62.dp

    // Outer container gives vertical headroom (74.dp) so the 3D Liquid Glass droplet (68.dp -> 72.dp)
    // genuinely bulges above & below the centered 62.dp Frosted Glass Dock without constraint clamping.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(dockHeight + 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            // LAYER 1: Floating Frosted Glass Pill Dock Background (62.dp tall, centered, soft floating shadow)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(dockHeight)
                    .align(Alignment.Center)
                    .shadow(
                        elevation = if (dark) 26.dp else 18.dp,
                        shape = pillShape,
                        ambientColor = Color.Black.copy(alpha = if (dark) 0.62f else 0.20f),
                        spotColor = Color.Black.copy(alpha = if (dark) 0.66f else 0.24f),
                    )
                    .clip(pillShape)
                    .onGloballyPositioned { coords ->
                        val pos = coords.positionInRoot()
                        if ((pos - pillPosInRoot).getDistanceSquared() > 0.25f) {
                            pillPosInRoot = pos
                        }
                    },
            ) {
                if (advancedTextures) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .onSizeChanged { newSize ->
                                if (newSize != pillSizePx) {
                                    pillSizePx = newSize
                                }
                            }
                            .graphicsLayer {
                                clip = true
                                renderEffect = dockRenderEffect
                            }
                            .drawWithContent {
                                if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                                    translate(
                                        left = contentPosInRoot.x - pillPosInRoot.x,
                                        top = contentPosInRoot.y - pillPosInRoot.y,
                                    ) {
                                        drawLayer(backdropLayer)
                                    }
                                }
                            },
                    )
                }

                // Frosted Glass Veil + Thin Glossy Specular Rim
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(glassVeilBrush)
                        .border(
                            BorderStroke(1.1.dp, capsuleRimBrush),
                            pillShape,
                        ),
                )
            }

            // LAYER 2: Interactive Surface hosting the protruding 3D Liquid Glass Droplet + Monochrome Tabs
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 5.dp),
            ) {
                val slotCount = tabs.size.coerceAtLeast(1)
                val slotWidthDp = maxWidth / slotCount
                val slotWidthPx = (constraints.maxWidth.toFloat() / slotCount).coerceAtLeast(1f)
                val extraW = (4.dp + 4.dp * scrubLift)
                val dropletWidthDp = slotWidthDp + extraW
                val dropletHeightDp = 68.dp + 4.dp * scrubLift
                val extraWpx = with(density) { extraW.toPx() }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(tabs, slotWidthPx) {
                            detectHorizontalDragGestures(
                                onDragStart = { startOffset ->
                                    isScrubbing = true
                                    val pos = ((startOffset.x / slotWidthPx) - 0.5f).coerceIn(0f, maxSlot)
                                    dragSlotFloat = pos
                                    val idx = pos.roundToInt().coerceIn(0, tabs.lastIndex)
                                    lastScrubSlot = idx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(tabs[idx].index)
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    val cur = dragSlotFloat ?: pagerProgress
                                    val next = (cur + dragAmount / slotWidthPx).coerceIn(0f, maxSlot)
                                    dragSlotFloat = next
                                    val idx = next.roundToInt().coerceIn(0, tabs.lastIndex)
                                    if (idx != lastScrubSlot) {
                                        lastScrubSlot = idx
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelect(tabs[idx].index)
                                    }
                                },
                                onDragEnd = {
                                    val finalIdx = (dragSlotFloat ?: pagerProgress).roundToInt().coerceIn(0, tabs.lastIndex)
                                    onSelect(tabs[finalIdx].index)
                                    isScrubbing = false
                                    dragSlotFloat = null
                                    lastScrubSlot = -1
                                },
                                onDragCancel = {
                                    isScrubbing = false
                                    dragSlotFloat = null
                                    lastScrubSlot = -1
                                },
                            )
                        },
                ) {
                    // 3D Protruding Liquid Glass Droplet Active Tab Indicator (68.dp -> 72.dp over 62.dp dock)
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset {
                                IntOffset(
                                    x = (animatedSlot * slotWidthPx - extraWpx * 0.5f).roundToInt(),
                                    y = 0,
                                )
                            }
                            .size(width = dropletWidthDp, height = dropletHeightDp)
                            .shadow(
                                elevation = if (isScrubbing) 16.dp else 12.dp,
                                shape = pillShape,
                                ambientColor = Color.Black.copy(alpha = if (dark) 0.72f else 0.24f),
                                spotColor = Color.Black.copy(alpha = if (dark) 0.76f else 0.28f),
                            )
                            .clip(pillShape)
                            .onGloballyPositioned { coords ->
                                val pos = coords.positionInRoot()
                                if ((pos - dropletPosInRoot).getDistanceSquared() > 0.25f) {
                                    dropletPosInRoot = pos
                                }
                            },
                    ) {
                        // Real-time Magnifying Optical Liquid Glass Lens inside the 3D Droplet
                        if (advancedTextures) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .onSizeChanged { if (it != dropletSizePx) dropletSizePx = it }
                                    .graphicsLayer {
                                        clip = true
                                        renderEffect = dropletRenderEffect
                                    }
                                    .drawWithContent {
                                        if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                                            translate(
                                                left = contentPosInRoot.x - dropletPosInRoot.x,
                                                top = contentPosInRoot.y - dropletPosInRoot.y,
                                            ) {
                                                drawLayer(backdropLayer)
                                            }
                                        }
                                    },
                            )
                        }

                        // 3D Convex Specular Dome, Caustic Bounce & Glossy Dual-Ring Rim Highlight
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val r = CornerRadius(h / 2f, h / 2f)

                            // Translucent neutral 3D glass body (crystal-bright top, clear center, luminous bottom)
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    0.00f to if (dark) Color.White.copy(alpha = 0.24f + 0.08f * scrubLift) else Color.White.copy(alpha = 0.74f),
                                    0.32f to if (dark) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.34f),
                                    0.68f to if (dark) Color.Black.copy(alpha = 0.08f) else Color(0xFFE6ECF5).copy(alpha = 0.22f),
                                    1.00f to if (dark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.62f),
                                ),
                                cornerRadius = r,
                            )

                            // 3D Convex Upper Dome Specular Reflection Arc
                            val domePadX = w * 0.09f
                            val domePadY = h * 0.06f
                            val domeH = h * 0.42f
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    0.00f to Color.White.copy(alpha = if (dark) 0.34f else 0.88f),
                                    0.65f to Color.White.copy(alpha = if (dark) 0.07f else 0.18f),
                                    1.00f to Color.Transparent,
                                    startY = domePadY,
                                    endY = domePadY + domeH,
                                ),
                                topLeft = Offset(domePadX, domePadY),
                                size = Size((w - domePadX * 2f).coerceAtLeast(1f), domeH),
                                cornerRadius = CornerRadius(domeH / 2f, domeH / 2f),
                            )

                            // Inner refractive bevel contour (gives physical 3D glass lens thickness)
                            val inset = 1.6.dp.toPx()
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    0.00f to Color.White.copy(alpha = if (dark) 0.44f else 0.92f),
                                    0.48f to Color.Transparent,
                                    0.72f to Color.Black.copy(alpha = if (dark) 0.14f else 0.05f),
                                    1.00f to Color.White.copy(alpha = if (dark) 0.28f else 0.76f),
                                ),
                                topLeft = Offset(inset, inset),
                                size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
                                cornerRadius = CornerRadius((h / 2f - inset).coerceAtLeast(1f)),
                                style = Stroke(width = 0.85.dp.toPx()),
                            )

                            // Outer Razor-Crisp Glossy Specular Rim Highlight
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    0.00f to Color.White.copy(alpha = if (dark) 0.62f else 0.98f),
                                    0.46f to Color.White.copy(alpha = if (dark) 0.18f else 0.48f),
                                    0.80f to if (dark) Color.Black.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.09f),
                                    1.00f to Color.White.copy(alpha = if (dark) 0.36f else 0.82f),
                                ),
                                topLeft = Offset(0.5f, 0.5f),
                                size = Size((w - 1f).coerceAtLeast(1f), (h - 1f).coerceAtLeast(1f)),
                                cornerRadius = r,
                                style = Stroke(width = (1.25.dp + 0.3.dp * scrubLift).toPx()),
                            )
                        }
                    }

                    // Foreground Tab Items (Crisp Monochrome — Zero Blue Accent; Active Tab Lifts Inside Droplet)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(dockHeight)
                            .align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        tabs.forEachIndexed { slotIdx, tab ->
                            val activeByScrub = dragSlotFloat?.roundToInt()
                            val selected = if (activeByScrub != null) {
                                activeByScrub == slotIdx
                            } else {
                                tab.index == selectedIndex
                            }
                            val contentTint by animateColorAsState(
                                targetValue = if (selected) activeInk else inactiveInk,
                                animationSpec = tween(150),
                                label = "pillTint",
                            )
                            val itemScale by animateFloatAsState(
                                targetValue = if (selected) 1.05f else 1.0f,
                                animationSpec = spring(dampingRatio = 0.66f, stiffness = 460f),
                                label = "pillItemScale",
                            )

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(pillShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {
                                            if (tab.index != selectedIndex) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSelect(tab.index)
                                            }
                                        },
                                    )
                                    .graphicsLayer {
                                        scaleX = itemScale
                                        scaleY = itemScale
                                    }
                                    .padding(horizontal = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Box(contentAlignment = Alignment.TopEnd) {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.label,
                                        tint = contentTint,
                                        modifier = Modifier.size(21.dp),
                                    )
                                    if (tab.badgeCount > 0) {
                                        Box(
                                            modifier = Modifier
                                                .offset(x = 7.dp, y = (-4).dp)
                                                .defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFFF3B30))
                                                .padding(horizontal = 4.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = if (tab.badgeCount > 99) "99" else "${tab.badgeCount}",
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = tab.label,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = contentTint,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ============================================================================
 * MIUIX Compose × iOS 27 Liquid Glass Shared UI Kit
 * Concentric 26.dp grouped cards, Title-Case headers, inset hairline dividers,
 * and Apple's optical convex Liquid Glass toggle switch (AGSL API 33+).
 * ============================================================================ */

/**
 * Analytical AGSL Ray-Optics Shader for the Liquid Glass Toggle Switch (API 33+):
 * - Solid green/neutral capsule track behind.
 * - Taller protruding transparent convex glass capsule thumb hovering above the track.
 * - True Snell's Law curved edge refraction + convex lens magnification + RGB rim dispersion
 *   + Total Internal Reflection green caustic wrapping around the glass border + glossy rim
 *   highlights + soft diffused drop shadow underneath.
 * - Outputs premultiplied alpha for seamless blending over any card surface.
 */
private const val LIQUID_GLASS_SWITCH_AGSL = """
    uniform float2 iResolution;
    uniform float2 uTrackCenter;
    uniform float2 uTrackHalf;
    uniform float2 uThumbCenter;
    uniform float2 uThumbHalf;
    uniform float4 uTrackColor;
    uniform float4 uSurfaceColor;
    uniform float uIsOn;
    uniform float uIsDark;
    uniform float uPress;

    float sdCapsule(float2 p, float2 halfSize, float radius) {
        float2 q = abs(p) - (halfSize - float2(radius, radius));
        return length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - radius;
    }

    half3 evalUnderScene(float2 pos, float trackR) {
        float dTr = sdCapsule(pos - uTrackCenter, uTrackHalf, trackR);
        float trMask = smoothstep(0.85, -0.85, dTr);
        return mix(half3(uSurfaceColor.rgb), half3(uTrackColor.rgb), half(trMask));
    }

    half4 main(float2 fragCoord) {
        float trackR = min(uTrackHalf.x, uTrackHalf.y);
        float thumbR = min(uThumbHalf.x, uThumbHalf.y);

        // 1. Solid Track Capsule + Soft Floating Drop Shadow beneath the taller glass thumb
        float dTrack = sdCapsule(fragCoord - uTrackCenter, uTrackHalf, trackR);
        float trackAlpha = smoothstep(0.85, -0.85, dTrack);

        float2 shadowCenter = uThumbCenter + float2(0.0, thumbR * (0.17 + 0.04 * uPress));
        float2 shadowHalf = uThumbHalf * float2(0.99, 0.96);
        float dShadow = sdCapsule(fragCoord - shadowCenter, shadowHalf, thumbR * 0.96);
        float shadowSpread = max(thumbR * 0.30, 2.5);
        float shadowStrength = (uIsDark > 0.5 ? 0.44 : 0.21) + 0.06 * uPress;
        float shadowAlpha = exp(-max(dShadow, 0.0) / shadowSpread) * shadowStrength;
        half3 shadowTint = mix(half3(0.0, 0.0, 0.0), half3(0.02, 0.28, 0.10), half(uIsOn * (uIsDark > 0.5 ? 0.25 : 0.48)));

        float baseAlpha = trackAlpha;
        float outShadowA = shadowAlpha * (1.0 - baseAlpha * 0.35);
        half3 bgRgb = mix(shadowTint, half3(uTrackColor.rgb), half(trackAlpha * (1.0 - shadowAlpha * 0.38)));
        float bgAlpha = clamp(baseAlpha + outShadowA * (1.0 - baseAlpha), 0.0, 1.0);
        if (baseAlpha < 0.01) {
            bgRgb = shadowTint;
        }

        // 2. Taller Transparent Convex Glass Thumb Capsule
        float2 pThumb = fragCoord - uThumbCenter;
        float dThumb = sdCapsule(pThumb, uThumbHalf, thumbR);
        float thumbMask = smoothstep(0.85, -0.85, dThumb);

        if (thumbMask <= 0.001) {
            return half4(bgRgb * half(bgAlpha), half(bgAlpha));
        }

        // Surface normal & curved meniscus profile of the convex glass dome
        float2 eps = float2(0.9, 0.0);
        float gx = sdCapsule(pThumb + eps.xy, uThumbHalf, thumbR) - sdCapsule(pThumb - eps.xy, uThumbHalf, thumbR);
        float gy = sdCapsule(pThumb + eps.yx, uThumbHalf, thumbR) - sdCapsule(pThumb - eps.yx, uThumbHalf, thumbR);
        float2 grad = float2(gx, gy);
        float2 normal = grad / max(length(grad), 0.0001);

        float depth = max(-dThumb, 0.0);
        float bevelW = max(thumbR * 0.62, 5.0);
        float edgeT = clamp(1.0 - depth / bevelW, 0.0, 1.0);
        float curve = edgeT * edgeT * (2.45 - 1.45 * edgeT);

        // Snell's Law curved edge refraction + convex lens magnification
        float2 convexPull = (pThumb / max(thumbR, 1.0)) * (thumbR * (0.085 + 0.03 * uPress));
        float refractStrength = thumbR * (0.56 + 0.10 * uPress);
        float2 refractCoord = fragCoord - normal * (curve * refractStrength) - convexPull * (1.0 - edgeT * 0.45);

        // Subtle optical RGB dispersion along steep glass bevel
        float chromaShift = curve * thumbR * 0.055;
        half3 refracted = half3(
            evalUnderScene(refractCoord - normal * chromaShift, trackR).r,
            evalUnderScene(refractCoord, trackR).g,
            evalUnderScene(refractCoord + normal * chromaShift, trackR).b
        );

        // Optical vibrancy boost inside the crystal lens
        half luma = dot(refracted, half3(0.2126, 0.7152, 0.0722));
        refracted = mix(half3(luma, luma, luma), refracted, half(1.16));

        // Total Internal Reflection: vivid emerald caustic wraps along the outer curved glass rim when ON
        float outerRim = smoothstep(0.62, 0.98, edgeT);
        float extremeEdge = smoothstep(0.84, 1.0, edgeT);
        half3 neutralRim = uIsDark > 0.5 ? half3(0.76, 0.80, 0.86) : half3(0.56, 0.58, 0.62);
        half3 greenCaustic = half3(0.06, 0.78, 0.28);
        half3 causticColor = mix(neutralRim, greenCaustic, half(uIsOn));

        // Subtle dark refractive inner wall contour (gives unmistakable thick crystal glass depth)
        float innerMeniscus = smoothstep(0.46, 0.74, edgeT) * (1.0 - smoothstep(0.76, 0.96, edgeT));
        float leftRightBias = 0.55 + 0.45 * abs(normal.x);
        half3 glassRgb = mix(refracted, refracted * half(0.72), half(innerMeniscus * leftRightBias * (uIsDark > 0.5 ? 0.34 : 0.24)));

        // Wrap vibrant edge refraction & caustic glow around the outer curved wall
        glassRgb = mix(glassRgb, causticColor, half(outerRim * (uIsOn > 0.5 ? 0.62 : 0.34)));
        glassRgb = mix(glassRgb, causticColor * half(0.85), half(extremeEdge * (uIsOn > 0.5 ? 0.45 : 0.25)));

        // Convex 3D Dome Specular Highlights (upper curved glossy reflection + Fresnel rim + bottom bounce)
        float topLight = clamp(dot(normal, normalize(float2(-0.14, -0.99))), 0.0, 1.0);
        float bottomBounce = clamp(dot(normal, normalize(float2(0.16, 0.99))), 0.0, 1.0);
        float domeY = clamp((pThumb.y + thumbR) / max(thumbR * 2.0, 1.0), 0.0, 1.0);
        float upperArc = smoothstep(0.44, 0.04, domeY) * (1.0 - smoothstep(0.72, 1.0, edgeT)) * (uIsDark > 0.5 ? 0.18 : 0.30);
        float rimGloss = outerRim * (topLight * (uIsDark > 0.5 ? 0.52 : 0.76) + bottomBounce * (uIsDark > 0.5 ? 0.26 : 0.48));
        float innerWhiteRing = smoothstep(0.68, 0.85, edgeT) * (1.0 - smoothstep(0.88, 0.99, edgeT)) * (0.28 + 0.42 * topLight + 0.22 * bottomBounce);
        half spec = half(upperArc + rimGloss + innerWhiteRing * (uIsDark > 0.5 ? 0.62 : 0.85));
        glassRgb = clamp(glassRgb + half3(spec, spec, spec), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));

        // Composite crisp anti-aliased convex glass thumb over track + soft drop shadow
        half3 finalRgb = mix(bgRgb, glassRgb, half(thumbMask));
        float finalAlpha = clamp(thumbMask + bgAlpha * (1.0 - thumbMask), 0.0, 1.0);
        return half4(finalRgb * half(finalAlpha), half(finalAlpha));
    }
"""

/**
 * Apple Liquid Glass Toggle Switch:
 * - Solid vibrant green capsule track behind (#14CE48 / #2CD158 when ON, neutral iOS gray when OFF).
 * - Taller protruding transparent convex glass capsule thumb hovering above the track with
 *   real AGSL Snell's Law edge refraction, glossy rim highlights, and soft drop shadow.
 */
@Composable
internal fun IosLiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptic = LocalHapticFeedback.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f

    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var flashPress by remember { mutableStateOf(false) }

    LaunchedEffect(flashPress) {
        if (flashPress) {
            delay(220L)
            flashPress = false
        }
    }

    val isInteracting = isPressed || isDragging || flashPress
    val targetFraction = (dragFraction ?: if (checked) 1f else 0f).coerceIn(0f, 1f)

    val thumbFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (isDragging) {
            spring(dampingRatio = 0.88f, stiffness = 980f)
        } else {
            spring(dampingRatio = 0.66f, stiffness = 500f)
        },
        label = "iosSwitchThumbPos",
    )
    val pressBoost by animateFloatAsState(
        targetValue = if (isInteracting) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 540f),
        label = "iosSwitchPressBoost",
    )

    val activeGreen = if (dark) Color(0xFF2CD158) else Color(0xFF14CE48)
    val offTrack = if (dark) Color(0xFF3A3A3C) else Color(0xFFD1D1D6)
    val surfaceBg = if (dark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val isOnAmount by animateFloatAsState(
        targetValue = if (thumbFraction >= 0.5f) 1f else 0f,
        animationSpec = tween(180),
        label = "iosSwitchOnBlend",
    )
    val trackColor by animateColorAsState(
        targetValue = if (thumbFraction >= 0.5f) activeGreen else offTrack,
        animationSpec = tween(180),
        label = "iosSwitchTrackColor",
    )

    // Generous unclipped bounds so the taller protruding glass capsule + soft drop shadow never clip
    val switchWidth = 68.dp
    val switchHeight = 40.dp

    val gestureModifier = modifier
        .size(width = switchWidth, height = switchHeight)
        .alpha(if (enabled) 1f else 0.45f)
        .semantics {
            role = Role.Switch
            toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
        }
        .pointerInput(enabled, checked) {
            if (!enabled) return@pointerInput
            detectTapGestures(
                onPress = {
                    isPressed = true
                    val released = tryAwaitRelease()
                    isPressed = false
                    if (released) {
                        flashPress = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCheckedChange(!checked)
                    }
                },
            )
        }
        .pointerInput(enabled, checked) {
            if (!enabled) return@pointerInput
            detectHorizontalDragGestures(
                onDragStart = {
                    isDragging = true
                    dragFraction = if (checked) 1f else 0f
                },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    val travelPx = (size.width - size.height * 0.7f).coerceAtLeast(1f)
                    val cur = dragFraction ?: if (checked) 1f else 0f
                    dragFraction = (cur + dragAmount / travelPx).coerceIn(0f, 1f)
                },
                onDragEnd = {
                    val finalOn = (dragFraction ?: if (checked) 1f else 0f) >= 0.5f
                    isDragging = false
                    dragFraction = null
                    flashPress = true
                    if (finalOn != checked) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCheckedChange(finalOn)
                    }
                },
                onDragCancel = {
                    isDragging = false
                    dragFraction = null
                },
            )
        }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { RuntimeShader(LIQUID_GLASS_SWITCH_AGSL) }
        val brush = remember(shader) { ShaderBrush(shader) }
        Box(
            modifier = gestureModifier.drawWithCache {
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)
                val trackHalfW = 26.dp.toPx()
                val trackHalfH = 12.5.dp.toPx()
                val trackCenterX = w * 0.5f
                val trackCenterY = h * 0.47f
                val travelHalf = 10.5.dp.toPx()
                onDrawBehind {
                    val thumbHalfW = (19.5.dp + 2.0.dp * pressBoost).toPx()
                    val thumbHalfH = (15.2.dp + 1.4.dp * pressBoost).toPx()
                    val thumbCenterX = trackCenterX - travelHalf + (travelHalf * 2f) * thumbFraction

                    shader.setFloatUniform("iResolution", w, h)
                    shader.setFloatUniform("uTrackCenter", trackCenterX, trackCenterY)
                    shader.setFloatUniform("uTrackHalf", trackHalfW, trackHalfH)
                    shader.setFloatUniform("uThumbCenter", thumbCenterX, trackCenterY)
                    shader.setFloatUniform("uThumbHalf", thumbHalfW, thumbHalfH)
                    shader.setFloatUniform("uTrackColor", trackColor.red, trackColor.green, trackColor.blue, 1f)
                    shader.setFloatUniform("uSurfaceColor", surfaceBg.red, surfaceBg.green, surfaceBg.blue, 1f)
                    shader.setFloatUniform("uIsOn", isOnAmount)
                    shader.setFloatUniform("uIsDark", if (dark) 1f else 0f)
                    shader.setFloatUniform("uPress", pressBoost)
                    drawRect(brush = brush)
                }
            },
        )
    } else {
        // API < 33 graceful convex glass Canvas fallback (same taller protruding geometry)
        Box(modifier = gestureModifier, contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val trackW = 52.dp.toPx()
                val trackH = 25.dp.toPx()
                val trackLeft = (w - trackW) / 2f
                val trackTop = h * 0.47f - trackH / 2f
                val trackR = CornerRadius(trackH / 2f, trackH / 2f)

                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(trackLeft, trackTop),
                    size = Size(trackW, trackH),
                    cornerRadius = trackR,
                )

                val knobW = (39.dp + 4.dp * pressBoost).toPx()
                val knobH = (30.5.dp + 2.8.dp * pressBoost).toPx()
                val travelHalf = 10.5.dp.toPx()
                val cx = w * 0.5f - travelHalf + (travelHalf * 2f) * thumbFraction
                val cy = h * 0.47f
                val left = cx - knobW / 2f
                val top = cy - knobH / 2f
                val knobCorner = CornerRadius(knobH / 2f, knobH / 2f)

                // Soft floating drop shadow beneath taller glass thumb
                drawRoundRect(
                    color = Color.Black.copy(alpha = if (dark) 0.34f else 0.18f),
                    topLeft = Offset(left, top + 2.2.dp.toPx()),
                    size = Size(knobW, knobH),
                    cornerRadius = knobCorner,
                )

                // Transparent convex glass body with upper glossy highlight
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0.00f to Color.White.copy(alpha = 0.62f),
                        0.32f to Color.White.copy(alpha = 0.14f),
                        0.72f to Color.Transparent,
                        1.00f to Color.White.copy(alpha = 0.46f),
                        startY = top,
                        endY = top + knobH,
                    ),
                    topLeft = Offset(left, top),
                    size = Size(knobW, knobH),
                    cornerRadius = knobCorner,
                )

                // Caustic outer rim + glossy inner specular ring
                val rimAccent = if (thumbFraction >= 0.5f) Color(0xFF14C847) else Color(0xFF8E8E93)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0.0f to rimAccent.copy(alpha = 0.92f),
                        0.5f to Color.White.copy(alpha = 0.78f),
                        1.0f to rimAccent.copy(alpha = 0.94f),
                        startY = top,
                        endY = top + knobH,
                    ),
                    topLeft = Offset(left, top),
                    size = Size(knobW, knobH),
                    cornerRadius = knobCorner,
                    style = Stroke(width = 1.7.dp.toPx()),
                )
                val inset = 1.5.dp.toPx()
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.White.copy(alpha = 0.92f),
                        0.45f to Color.Transparent,
                        1.0f to Color.White.copy(alpha = 0.74f),
                        startY = top + inset,
                        endY = top + knobH - inset,
                    ),
                    topLeft = Offset(left + inset, top + inset),
                    size = Size((knobW - inset * 2f).coerceAtLeast(1f), (knobH - inset * 2f).coerceAtLeast(1f)),
                    cornerRadius = CornerRadius((knobH / 2f - inset).coerceAtLeast(1f)),
                    style = Stroke(width = 1.0.dp.toPx()),
                )
            }
        }
    }
}

/**
 * Apple iOS 27 Title-Case Section Header (never ALL-CAPS, refined spacing & hierarchy).
 */
@Composable
internal fun IosSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
    )
}

/**
 * Apple iOS 27 Grouped Section Footnote (explains options cleanly beneath a grouped card).
 */
@Composable
internal fun IosSectionFooter(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        fontSize = 12.sp,
        lineHeight = 16.5.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.85f),
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 4.dp),
    )
}

/**
 * MIUIX Compose × iOS 27 Concentric Grouped Inset Card (26.dp rounded corners + delicate optical rim).
 */
@Composable
internal fun IosGroupedCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 26.dp,
    insideMargin: PaddingValues = PaddingValues(0.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val shape = RoundedCornerShape(cornerRadius)
    val cardBg = if (dark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val rimColor = if (dark) Color.White.copy(alpha = 0.085f) else Color.Black.copy(alpha = 0.055f)

    if (onClick != null) {
        Card(
            modifier = modifier
                .fillMaxWidth()
                .clip(shape)
                .border(0.65.dp, rimColor, shape),
            colors = CardDefaults.defaultColors(color = cardBg),
            cornerRadius = cornerRadius,
            insideMargin = insideMargin,
            pressFeedbackType = PressFeedbackType.Sink,
            onClick = onClick,
            content = content,
        )
    } else {
        Card(
            modifier = modifier
                .fillMaxWidth()
                .clip(shape)
                .border(0.65.dp, rimColor, shape),
            colors = CardDefaults.defaultColors(color = cardBg),
            cornerRadius = cornerRadius,
            insideMargin = insideMargin,
            pressFeedbackType = PressFeedbackType.None,
            content = content,
        )
    }
}

/**
 * Apple iOS 27 Inset Hairline Divider (never touches outer card edges; aligns cleanly with text start).
 */
@Composable
internal fun IosInsetDivider(
    startIndent: Dp = 16.dp,
    endIndent: Dp = 16.dp,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startIndent, end = endIndent)
            .height(0.55.dp)
            .background(if (dark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.07f)),
    )
}

/**
 * iOS 27 Rounded-Square Tinted Leading Icon Badge (30.dp squircle).
 */
@Composable
internal fun IosIconBadge(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(tint.copy(alpha = if (dark) 0.18f else 0.13f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(17.dp),
        )
    }
}

/**
 * MIUIX Compose × iOS 27 Grouped Switch Row featuring IosLiquidGlassSwitch.
 */
@Composable
internal fun IosSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (leadingIcon != null) {
            leadingIcon()
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.45f),
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    lineHeight = 16.5.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (enabled) 0.92f else 0.45f),
                )
            }
        }
        IosLiquidGlassSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

/**
 * Apple iOS 27 Checkmark Selection Row (matches Clear ✓ / Tinted Liquid Glass settings).
 */
@Composable
internal fun IosCheckmarkRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                fontSize = 15.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.45f),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = MiuixIcons.Ok,
                contentDescription = "Selected",
                tint = Color(0xFF0A84FF),
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

/**
 * Apple iOS 27 Grouped Navigation / Disclosure Row with optional trailing value and chevron.
 */
@Composable
internal fun IosDisclosureRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    valueText: String? = null,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (leadingIcon != null) {
            leadingIcon()
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.45f),
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    lineHeight = 16.5.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (enabled) 0.92f else 0.45f),
                )
            }
        }
        if (!valueText.isNullOrBlank()) {
            Text(
                text = valueText,
                fontSize = 13.5.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "›",
            fontSize = 20.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.55f),
        )
    }
}

