package io.coreflow.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.coreflow.CoreFlowDialogueEngine
import io.coreflow.CoreFlowManager
import io.coreflow.CoreFlowOnnxNlu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class DialogueMessage(
    val id: Long,
    val fromUser: Boolean,
    val text: String,
    val tags: List<String> = emptyList(),
)

@Composable
fun LiveFeedTab(
    strings: AppStrings,
    status: CoreFlowManager.DaemonStatus?,
    isRefreshing: Boolean,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    onRefresh: () -> Unit,
    pendingPrompt: String? = null,
    onConsumePrompt: () -> Unit = {},
    onTogglePause: (Boolean) -> Unit = {},
    onResolveTamper: (String) -> Unit = {},
    isActivePage: Boolean = true,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val blueInk = IosPalette.blue(dark)
    val greenInk = IosPalette.green(dark)
    val indigoInk = IosPalette.indigo(dark)
    val orangeInk = IosPalette.orange(dark)
    val redInk = IosPalette.red(dark)
    val tealInk = IosPalette.teal(dark)
    val purpleInk = IosPalette.purple(dark)
    val secondaryInk = IosPalette.gray(dark)
    val episodes = status?.episodes.orEmpty()
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val pullState = rememberPullToRefreshState()

    val messages = remember { mutableStateListOf<DialogueMessage>() }
    var inputQuery by remember { mutableStateOf("") }
    var msgSeq by remember { mutableStateOf(1L) }
    var onnxNluReady by remember { mutableStateOf(false) }
    var analyzingSession by remember { mutableStateOf(false) }
    var anomalyReport by remember(strings.isIndonesian) {
        mutableStateOf<CoreFlowOnnxNlu.SessionAnomalyReport?>(null)
    }

    // Phase B Lifecycle Discipline: lazy-load ONNX off-main-thread only while Live AI is the active page,
    // deterministically close on ON_STOP / page leave so background RAM is strictly 0 MB.
    DisposableEffect(lifecycleOwner, context, isActivePage) {
        if (!isActivePage) {
            CoreFlowOnnxNlu.close()
            onnxNluReady = false
            return@DisposableEffect onDispose { }
        }
        var openJob: Job? = null
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    openJob?.cancel()
                    openJob = scope.launch {
                        delay(180L)
                        val ready = withContext(Dispatchers.IO) { CoreFlowOnnxNlu.open(context) }
                        onnxNluReady = ready && CoreFlowOnnxNlu.isLoaded
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    openJob?.cancel()
                    openJob = null
                    CoreFlowOnnxNlu.close()
                    onnxNluReady = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            openJob?.cancel()
            openJob = null
            lifecycleOwner.lifecycle.removeObserver(observer)
            CoreFlowOnnxNlu.close()
            onnxNluReady = false
        }
    }

    fun submitQuery(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        messages.add(DialogueMessage(id = msgSeq++, fromUser = true, text = trimmed))
        inputQuery = ""
        val statusSnapshot = status
        val isId = strings.isIndonesian
        scope.launch {
            val (res, loaded) = withContext(Dispatchers.IO) {
                val nluOpen = if (CoreFlowOnnxNlu.isLoaded) true else CoreFlowOnnxNlu.open(context)
                val evaluated = CoreFlowDialogueEngine.evaluate(
                    rawQuery = trimmed,
                    status = statusSnapshot,
                    isIndonesian = isId,
                    journalEntryCount = statusSnapshot?.baselineNodesSnapshotted,
                )
                evaluated to nluOpen
            }
            onnxNluReady = loaded && CoreFlowOnnxNlu.isLoaded
            messages.add(
                DialogueMessage(
                    id = msgSeq++,
                    fromUser = false,
                    text = res.reply,
                    tags = res.telemetryTags,
                ),
            )
            while (messages.size > 16) {
                messages.removeAt(0)
            }
            res.requestedInspectionMode?.let { onTogglePause(it) }
            res.requestedTamperResyncNode?.let { onResolveTamper(it) }
        }
    }

    LaunchedEffect(pendingPrompt, status?.isRunning) {
        if (!pendingPrompt.isNullOrBlank()) {
            submitQuery(pendingPrompt)
            onConsumePrompt()
        }
    }

    PullToRefresh(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        pullToRefreshState = pullState,
        topAppBarScrollBehavior = scrollBehavior,
        contentPadding = PaddingValues(top = contentPadding.calculateTopPadding()),
        refreshTexts = strings.pullToRefreshTexts,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical()
                .scrollEndHaptic()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 10.dp,
                bottom = contentPadding.calculateBottomPadding() + 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // CFAE Telemetry-Driven Sovereign Dialogue Console (iOS Messages Blue + Obsidian Glass)
            item { IosSectionHeader(title = strings.sectionDialogueConsole) }

            item {
                val consoleBg = Color(0xFF141414)
                val consoleBlue = IosPalette.blue(true)
                val consoleGreen = IosPalette.green(true)
                val consoleIndigo = IosPalette.indigo(true)
                val consoleOrange = IosPalette.orange(true)
                val consoleTeal = IosPalette.teal(true)
                val consolePurple = IosPalette.purple(true)
                val quickPrompts = remember(strings.isIndonesian) {
                    CoreFlowDialogueEngine.quickPrompts(strings.isIndonesian)
                }
                val guardedNodes = maxOf(
                    status?.tamperGuard?.guardedNodes ?: 0,
                    status?.tamperGuard?.lockedNodes ?: 0,
                )
                val tamperEvents = status?.tamperGuard?.totalEvents ?: 0L
                val busScale = status?.coupledOrchestration?.memoryBusScale ?: 1.0f

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.defaultColors(color = consoleBg),
                    cornerRadius = 20.dp,
                    insideMargin = PaddingValues(16.dp),
                ) {
                    // Active live telemetry indicator bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (tamperEvents > 0L) consoleOrange
                                        else if (status?.isRunning == true) consoleGreen
                                        else Color(0xFF6E6E73),
                                    ),
                            )
                            Text(
                                text = "CFAE TELEMETRY LINK",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFF5F5F7),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (onnxNluReady) {
                                BadgeTag("ONNX NLU", consolePurple)
                            }
                            BadgeTag("Guard: $guardedNodes", consoleBlue)
                            BadgeTag(
                                String.format(Locale.US, "BUS %.2fx", busScale),
                                if (busScale > 1.02f) consoleGreen else consoleTeal,
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // One-tap deterministic suggestion chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (chip in quickPrompts) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF1A202C))
                                    .border(BorderStroke(0.75.dp, consoleBlue.copy(alpha = 0.28f)), RoundedCornerShape(10.dp))
                                    .clickable { submitQuery(chip) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = chip,
                                    fontSize = 11.sp,
                                    color = Color(0xFFEAF2FF),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Dialogue transcript (or live sovereign welcome prompt)
                    if (messages.isEmpty()) {
                        val welcome = CoreFlowDialogueEngine.evaluate(
                            rawQuery = "",
                            status = status,
                            isIndonesian = strings.isIndonesian,
                            journalEntryCount = status?.baselineNodesSnapshotted,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF151923))
                                .padding(11.dp),
                        ) {
                            Text(
                                text = welcome.reply,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = Color(0xFFB4BED0),
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (m in messages.takeLast(6)) {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth(if (m.fromUser) 0.85f else 1f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(
                                                if (m.fromUser) Color(0xFFEBEBEB)
                                                else Color(0xFF141414),
                                            )
                                            .border(
                                                BorderStroke(
                                                    0.85.dp,
                                                    if (m.fromUser) Color(0xFFEBEBEB)
                                                    else Color(0xFF282828),
                                                ),
                                                RoundedCornerShape(14.dp),
                                            )
                                            .padding(10.dp),
                                    ) {
                                        Text(
                                            text = m.text,
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp,
                                            color = if (m.fromUser) Color(0xFF0A0A0A) else Color(0xFFEAEAEA),
                                        )
                                        if (m.tags.isNotEmpty()) {
                                            Spacer(Modifier.height(6.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                m.tags.take(3).forEachIndexed { tagIdx, tag ->
                                                    BadgeTag(tag, if (tagIdx % 2 == 0) consoleIndigo else consoleTeal)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Nothing Monochrome CFAE input row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF141414))
                                .border(
                                    BorderStroke(
                                        0.85.dp,
                                        if (inputQuery.isNotBlank()) Color(0xFFD71921).copy(alpha = 0.70f) else Color(0xFF282828),
                                    ),
                                    RoundedCornerShape(14.dp),
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            if (inputQuery.isEmpty()) {
                                Text(
                                    text = strings.dialogueInputHint,
                                    fontSize = 12.sp,
                                    color = Color(0xFF8A8A8A),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = inputQuery,
                                onValueChange = { inputQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = Color(0xFFF5F5F5),
                                    fontSize = 12.sp,
                                ),
                                cursorBrush = SolidColor(IosPalette.nothingRed),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (inputQuery.isNotBlank()) IosPalette.nothingRed else Color(0xFF222222),
                                )
                                .clickable(enabled = inputQuery.isNotBlank()) { submitQuery(inputQuery) }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = strings.dialogueSend,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (inputQuery.isNotBlank()) Color.White else Color(0xFF7A7A7A),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            item { IosSectionHeader(title = strings.sectionAiBrain) }

            item {
                val settledYields = status?.oemYieldedPaths.orEmpty().toSet()
                val activeContention = status?.contendedPaths.orEmpty().filterNot { it in settledYields }
                val contendedCount = maxOf(
                    (status?.contendedPaths.orEmpty() + settledYields).toSet().size,
                    status?.oemYieldedNodes ?: 0,
                )
                val sourceLabel = status?.let {
                    strings.humanizeThermalSource(it.thermalSource, contendedCount)
                } ?: "--"
                val sourceColor = when {
                    activeContention.isNotEmpty() -> orangeInk
                    status?.isRunning == true -> greenInk
                    else -> Color(0xFF8E8E93)
                }
                val vel = status?.thermalVelocityCpm ?: 0f
                val trendColor = when {
                    vel >= 0.25f -> redInk
                    vel <= -0.15f -> greenInk
                    else -> tealInk
                }

                val jankRiskPct = status?.let { (it.aiJankRisk * 100f).toInt().coerceIn(0, 100) }
                val jankAccent = when {
                    jankRiskPct == null -> secondaryInk
                    jankRiskPct >= 60 -> redInk
                    jankRiskPct >= 30 -> orangeInk
                    else -> greenInk
                }
                val backendLabel = status?.let { strings.humanizeAiBackend(it.aiBackend) } ?: "--"

                IosGroupedCard(
                    insideMargin = PaddingValues(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(sourceColor),
                        )
                        Text(
                            text = status?.let {
                                "${it.autonomousRegimeLabel(strings.isIndonesian)} · ${strings.humanizeMode(it.mode)}"
                            } ?: "Offline",
                            style = MiuixTheme.textStyles.headline1,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BadgeTag(backendLabel, indigoInk)
                        BadgeTag(sourceLabel, if (activeContention.isNotEmpty()) orangeInk else greenInk)
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill(
                            label = strings.labelForecast10s,
                            value = status?.let { "${it.aiPredicted10s.toInt().coerceIn(0, 130)}%" } ?: "--",
                            accent = blueInk,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = strings.labelJankRisk,
                            value = jankRiskPct?.let { "$it%" } ?: "--",
                            accent = jankAccent,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = strings.labelConfidence,
                            value = status?.let { "${(it.aiConfidence * 100f).toInt().coerceIn(0, 100)}%" } ?: "--",
                            accent = tealInk,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill(
                            label = strings.labelWorkload,
                            value = status?.let { strings.humanizeWorkload(it.aiWorkloadClass) } ?: "--",
                            accent = purpleInk,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = strings.labelTrend,
                            value = strings.formatTrend(vel),
                            accent = trendColor,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = strings.labelCpuLoad,
                            value = status?.let { "${it.cpuUtilPct.toInt().coerceIn(0, 100)}%" } ?: "--",
                            accent = orangeInk,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    IosPrimaryButton(
                        text = strings.runSessionAnalysis,
                        onClick = {
                            if (analyzingSession) return@IosPrimaryButton
                            val statusSnapshot = status
                            val isId = strings.isIndonesian
                            analyzingSession = true
                            scope.launch {
                                try {
                                    val (rep, loaded) = withContext(Dispatchers.IO) {
                                        val nluOpen = if (CoreFlowOnnxNlu.isLoaded) true else CoreFlowOnnxNlu.open(context)
                                        val report = CoreFlowOnnxNlu.analyzeSession(statusSnapshot, isId)
                                        report to nluOpen
                                    }
                                    onnxNluReady = loaded && CoreFlowOnnxNlu.isLoaded
                                    anomalyReport = rep
                                } finally {
                                    analyzingSession = false
                                }
                            }
                        },
                        enabled = status != null && !analyzingSession,
                        height = 44.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    anomalyReport?.let { rep ->
                        val anomColor = when (rep.category) {
                            CoreFlowOnnxNlu.AnomalyCategory.HEALTHY -> greenInk
                            CoreFlowOnnxNlu.AnomalyCategory.THERMAL_SATURATION,
                            CoreFlowOnnxNlu.AnomalyCategory.EXTERNAL_TAMPER,
                            -> redInk
                            else -> orangeInk
                        }
                        Spacer(Modifier.height(10.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(anomColor.copy(alpha = 0.10f))
                                .padding(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = rep.title,
                                    style = MiuixTheme.textStyles.body2,
                                    fontWeight = FontWeight.Bold,
                                    color = anomColor,
                                    modifier = Modifier.weight(1f),
                                )
                                BadgeTag("${rep.backendName} ${(rep.confidence * 100f).toInt()}%", anomColor)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = rep.summary,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = rep.recommendation,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            }

            // Phase 1-3 Physics & Silicon Intelligence Card (RC Thermal Model, Silicon EDP, p99, Causal Verification)
            if (status != null) {
                item {
                    IosSectionHeader(
                        title = if (strings.isIndonesian) {
                            "Fisika Termal, EDP Silikon & Kausal"
                        } else {
                            "Thermal Physics, Silicon EDP & Causal"
                        },
                    )
                }
                item {
                    val tm = status.thermalModel
                    val edp = status.siliconEdp
                    val hf = status.hyperFluid
                    val cv = status.causalVerification

                    val rcStateLabel = when {
                        tm.closedLoopActive -> if (strings.isIndonesian) "Closed-Loop Aktif" else "Closed-Loop Active"
                        tm.valid -> "Model Valid"
                        else -> if (strings.isIndonesian) "Kalibrasi (${tm.steps} step)" else "Calibrating (${tm.steps} steps)"
                    }
                    val rcColor = if (tm.closedLoopActive) greenInk else indigoInk
                    val edpColor = if (edp.calibrated) purpleInk else orangeInk
                    val budgetStr = tm.powerBudgetMw?.let { String.format(Locale.US, "%.2fW", it / 1000f) }
                        ?: tm.sustainablePowerMw?.let { String.format(Locale.US, "%.2fW", it / 1000f) }
                        ?: "--"
                    val rThetaStr = tm.rThetaCPerW?.let { String.format(Locale.US, "%.2f°/W", it) } ?: "--"
                    val tauStr = tm.tauSec?.let { "${it.toInt()}s" } ?: "--"
                    val kneeStr = if (edp.calibrated) String.format(Locale.US, "%.2fx", edp.kneeScale) else "--"
                    val alphaStr = if (edp.calibrated) String.format(Locale.US, "α %.2f", edp.effectiveExponent) else "${edp.populatedBins}/8 bin"
                    val p99Str = hf.p99FrameTimeMs?.let { String.format(Locale.US, "%.1fms", it) }
                        ?: String.format(Locale.US, "%.1fms", hf.frameBudgetMs)
                    val rqStr = if (hf.schedstatSupported) String.format(Locale.US, "%.2fms", hf.runqueueDelayMs) else "--"

                    IosGroupedCard(
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BadgeTag(rcStateLabel, rcColor)
                            if (tm.chassisFused) {
                                BadgeTag("Chassis Fused", tealInk)
                            }
                            if (tm.twinFlushes > 0L) {
                                BadgeTag("Twin ${tm.twinFlushes}×", blueInk)
                            }
                            BadgeTag(
                                if (edp.calibrated) "EDP ${edp.confidence}%" else "EDP Probing",
                                edpColor,
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MetricPill(
                                label = "P_budget",
                                value = budgetStr,
                                accent = blueInk,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            MetricPill(
                                label = "R_θ · τ",
                                value = if (tm.rThetaCPerW != null) "$rThetaStr" else "--",
                                accent = indigoInk,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            MetricPill(
                                label = "RC Conf",
                                value = "${tm.confidence}% · $tauStr",
                                accent = tealInk,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MetricPill(
                                label = "EDP Knee",
                                value = "$kneeStr · $alphaStr",
                                accent = edpColor,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            MetricPill(
                                label = if (hf.p99Available) "p99 Frame" else "Budget",
                                value = p99Str,
                                accent = greenInk,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            MetricPill(
                                label = "RQ Delay",
                                value = rqStr,
                                accent = purpleInk,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }

                        val co = status.coupledOrchestration
                        if (co.waterfillPowerTransferPct > 0.5f || kotlin.math.abs(co.gpuHeadroomScale - 1.0f) > 0.01f) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = String.format(
                                    Locale.US,
                                    if (strings.isIndonesian) {
                                        "Water-Filling: GPU %.2fx · Transfer %.1f%% · Bus %.2fx"
                                    } else {
                                        "Water-Filling: GPU %.2fx · Transfer %.1f%% · Bus %.2fx"
                                    },
                                    co.gpuHeadroomScale,
                                    co.waterfillPowerTransferPct,
                                    co.memoryBusScale,
                                ),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }

                        if (cv.domains.isNotEmpty()) {
                            var selectedCausalKey by remember { mutableStateOf<String?>(null) }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = if (strings.isIndonesian) {
                                    "Verifikasi Kausal CFEM3 (${cv.effectiveCount} efektif · ${cv.bypassedCount} auto-bypass)"
                                } else {
                                    "CFEM3 Causal Verification (${cv.effectiveCount} effective · ${cv.bypassedCount} auto-bypassed)"
                                },
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                for (dom in cv.domains) {
                                    val shortName = when (dom.key) {
                                        "thermal_uclamp_cap" -> "EAS UClamp"
                                        "thermal_gpu_cap" -> "GPU Cap"
                                        "cpu_gov_tuning" -> "CPU Gov"
                                        "semantic_cpu_gpu_boost" -> "Semantic"
                                        "memory_bus_floor" -> "MemBus"
                                        "storage_memory_tuning" -> "Storage/VM"
                                        else -> dom.key
                                    }
                                    val domColor = when (dom.state) {
                                        "effective" -> greenInk
                                        "bypassed" -> orangeInk
                                        else -> secondaryInk
                                    }
                                    val icon = when (dom.state) {
                                        "effective" -> "✓"
                                        "bypassed" -> "⊘"
                                        else -> "…"
                                    }
                                    Box(
                                        modifier = Modifier.clickable {
                                            selectedCausalKey = if (selectedCausalKey == dom.key) null else dom.key
                                        },
                                    ) {
                                        BadgeTag("$shortName $icon", domColor)
                                    }
                                }
                            }
                            val picked = cv.domains.firstOrNull { it.key == selectedCausalKey }
                            if (picked != null) {
                                Spacer(Modifier.height(6.dp))
                                val reasonSuffix = if (picked.state == "bypassed" &&
                                    picked.bypassReason.isNotBlank() &&
                                    picked.bypassReason != "none"
                                ) {
                                    " · ${picked.bypassReason.replace('_', ' ')}"
                                } else {
                                    ""
                                }
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%s · %s%s · score %+.3f · %d samples (%d%%)",
                                        picked.key,
                                        picked.state,
                                        reasonSuffix,
                                        picked.score,
                                        picked.samples,
                                        picked.confidence,
                                    ),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                }

                // 9-Brain Synaptic Cortex Live Consensus & Specialist Ganglia Card
                if (status.synapticCortex.tickCount > 0L || status.synapticCortex.ganglia.isNotEmpty()) {
                    item {
                        IosSectionHeader(title = "9-Brain Synaptic Cortex")
                    }
                    item {
                        val sc = status.synapticCortex
                        val cc = sc.consensus
                        val cb = sc.contextBelief
                        var selectedGanglionId by remember { mutableStateOf<String?>(null) }
                        val intentLabel = sc.dominantIntent.replace('_', ' ').uppercase(Locale.US)
                        val coherencePct = (cc.coherenceScore * 100f).toInt().coerceIn(0, 100)
                        val gamingProbPct = (cb.gamingProb * 100f).toInt().coerceIn(0, 100)
                        val excPct = (cc.netExcitation * 100f).toInt().coerceIn(0, 100)
                        val inhPct = (cc.netInhibition * 100f).toInt().coerceIn(0, 100)

                        IosGroupedCard(
                            insideMargin = PaddingValues(16.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                BadgeTag(intentLabel, if (cb.gamingLatched) purpleInk else blueInk)
                                BadgeTag("$coherencePct% Coherent", if (coherencePct >= 80) greenInk else orangeInk)
                                if (sc.bottleneck != "none") {
                                    BadgeTag(sc.bottleneck.replace('_', ' '), orangeInk)
                                }
                                for (veto in sc.activeVetoes) {
                                    BadgeTag("VETO: ${veto.replace('_', ' ')}", redInk)
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MetricPill(
                                    label = if (strings.isIndonesian) "Keyakinan Game" else "Gaming Belief",
                                    value = if (cb.gamingLatched) "$gamingProbPct% · Latch" else "$gamingProbPct%",
                                    accent = if (cb.gamingLatched) purpleInk else secondaryInk,
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                                MetricPill(
                                    label = "Exc · Brake",
                                    value = "E$excPct% · I$inhPct%",
                                    accent = blueInk,
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                                MetricPill(
                                    label = if (strings.isIndonesian) "Batas Cortex" else "Cortex Cap",
                                    value = "${(cc.recommendedHeadroom * 100f).toInt()}%",
                                    accent = tealInk,
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                            }

                            if (sc.ganglia.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = if (strings.isIndonesian) {
                                        "8 Ganglion Spesialis (ketuk untuk detail)"
                                    } else {
                                        "8 Specialist Ganglia (tap to inspect)"
                                    },
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    for (g in sc.ganglia) {
                                        val gColor = when {
                                            g.vetoMask != 0 -> redInk
                                            g.inhibitory >= 0.50f -> orangeInk
                                            g.excitatory >= 0.50f -> greenInk
                                            else -> secondaryInk
                                        }
                                        val label = g.id.replaceFirstChar { it.uppercaseChar() }
                                        Box(
                                            modifier = Modifier.clickable {
                                                selectedGanglionId = if (selectedGanglionId == g.id) null else g.id
                                            },
                                        ) {
                                            BadgeTag(label, gColor)
                                        }
                                    }
                                }
                                val pickedGanglion = sc.ganglia.firstOrNull { it.id == selectedGanglionId }
                                if (pickedGanglion != null) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "%s · exc %d%% · inh %d%% · conf %d%%%s",
                                            pickedGanglion.id.replaceFirstChar { it.uppercaseChar() },
                                            (pickedGanglion.excitatory * 100f).toInt(),
                                            (pickedGanglion.inhibitory * 100f).toInt(),
                                            (pickedGanglion.confidence * 100f).toInt(),
                                            if (pickedGanglion.vetoMask != 0) " · VETO" else "",
                                        ),
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                BenchmarkCard(strings = strings, status = status)
            }

            item { IosSectionHeader(title = "${strings.sectionEpisodes} (${episodes.size})") }

            if (episodes.isEmpty()) {
                item {
                    IosGroupedCard(
                        insideMargin = PaddingValues(18.dp),
                    ) {
                        Text(
                            text = strings.emptyEpisodes,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            } else {
                items(
                    items = episodes,
                    key = { it.id },
                    contentType = { "episode_card" },
                ) { ep ->
                    val domainColor = when (ep.domain) {
                        "sovereign" -> redInk
                        "thermal" -> indigoInk
                        else -> blueInk
                    }
                    val outcomeColor = when (ep.outcome) {
                        "oem_yield", "quarantined" -> orangeInk
                        "rolled_back" -> redInk
                        "skipped" -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                        else -> greenInk
                    }
                    val outcomeText = strings.humanizeOutcome(ep.outcome)
                    val tsLabel = if (ep.tsMs > 0L) timeFmt.format(Date(ep.tsMs)) else "--:--:--"

                    IosGroupedCard(
                        cornerRadius = 22.dp,
                        insideMargin = PaddingValues(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                BadgeTag(ep.domain.uppercase(Locale.US), domainColor)
                                Text(
                                    text = ep.trigger,
                                    style = MiuixTheme.textStyles.body2,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.size(8.dp))
                            BadgeTag(outcomeText, outcomeColor)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = ep.action,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tsLabel,
                                fontSize = 10.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            val meta = buildString {
                                ep.socTempC?.let { append(String.format(Locale.US, "%.1f°C · ", it)) }
                                append("RP ${(ep.renderPressure * 100f).toInt().coerceIn(0, 100)}% · ")
                                append("Scale ${(ep.capacityScale * 100f).toInt().coerceIn(0, 100)}%")
                            }
                            Text(
                                text = meta,
                                fontSize = 10.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
internal fun BadgeTag(label: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            softWrap = false,
        )
    }
}
