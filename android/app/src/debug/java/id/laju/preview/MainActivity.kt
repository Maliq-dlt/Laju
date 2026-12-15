package id.laju.preview

import id.laju.R

import android.os.Bundle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import kotlin.math.exp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.togetherWith
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource as s
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

internal val LocalToggleDemo = compositionLocalOf<() -> Unit> { {} }
internal typealias Change = (PreviewState) -> Unit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[AccountModel::class.java]
        setContent {
            val controller by model.account.collectAsStateWithLifecycle()
            val account = controller
            var demo by rememberSaveable { mutableStateOf(false) }
            var sample by rememberSaveable { mutableStateOf(studioStart()) }
            val recording by model.recording.collectAsStateWithLifecycle()
            val active = account?.ui?.locked == true || recording
            val showingDemo = demo && !model.configured && !active
            val state = if (showingDemo) sample else account?.ui ?: PreviewState(garage = emptyList())
            StriveTheme(state) {
                StartScreen(active) {
                    if (showingDemo) {
                        BackHandler { if (sample.page == Page.HOME) demo = false else sample = sample.back() }
                        CompositionLocalProvider(LocalToggleDemo provides {
                            account?.let { it.navigate(it.ui.copy(page = Page.HOME, theme = sample.theme, reduce = sample.reduce)) }
                            demo = false
                        }) {
                            Shell(sample) { sample = it }
                        }
                    } else if (account == null) SignIn(model)
                    else key(account) {
                        BackHandler(state.page != Page.HOME || state.locked) { account.navigate(state.back()) }
                        CompositionLocalProvider(LocalAccount provides account, LocalToggleDemo provides {
                            if (account.deviceOnly && !account.ui.locked && !account.starting) {
                                sample = studioStart().copy(theme = state.theme, reduce = state.reduce)
                                demo = true
                            }
                        }) {
                            if (state.garage.isEmpty()) FirstVehicle(account)
                            else Shell(state, account::navigate)
                        }
                    }
                }
            }
        }
    }

    @Composable internal fun PreviewContent(state: PreviewState, change: Change) {
        StriveTheme(state) { Shell(state, change) }
    }

    @Composable private fun StriveTheme(state: PreviewState, content: @Composable () -> Unit) {
        val dark = when (state.theme) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
        }
        val view = LocalView.current
        val colors = if (dark) StudioNight else StudioDay
        SideEffect {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
        val scheme = if (dark) darkColorScheme() else lightColorScheme()
        val inkColor = Color(colors.onSurface)
        CompositionLocalProvider(LocalPalette provides colors, LocalReduce provides state.reduce) {
            MaterialTheme(colorScheme = scheme.copy(
                primary = inkColor, onPrimary = Color(colors.onPrimary), background = Color(colors.background),
                onBackground = inkColor, surface = Color(colors.surface), onSurface = inkColor,
                onSurfaceVariant = Color(colors.onSurfaceMuted), error = Color(colors.negative),
                outline = Color(colors.outlineStrong), outlineVariant = Color(colors.outlineSubtle),
                surfaceContainerHigh = Color(colors.surface), surfaceContainerHighest = Color(colors.segment),
                surfaceVariant = Color(colors.segment), surfaceTint = inkColor, secondary = inkColor,
                tertiary = inkColor, secondaryContainer = Color(colors.segment), onSecondaryContainer = inkColor,
                primaryContainer = Color(colors.segment), onPrimaryContainer = inkColor,
                onSecondary = Color(colors.onPrimary), onTertiary = Color(colors.onPrimary),
            )) {
                // Calm hover/focus/press tone instead of Material's ripple, everywhere.
                CompositionLocalProvider(androidx.compose.foundation.LocalIndication provides CalmIndication(inkColor, state.reduce)) {
                    CompositionLocalProvider(LocalFleet provides state.garage) { content() }
                }
            }
        }
    }
}

internal val tabs = listOf(Page.HOME, Page.GARAGE, Page.HISTORY, Page.SETTINGS)
private val names = listOf(R.string.home, R.string.garage, R.string.history, R.string.settings)
private val outlines = listOf(R.drawable.ic_house, R.drawable.ic_car, R.drawable.ic_clock_counter_clockwise, R.drawable.ic_gear_six)
private val fills = listOf(R.drawable.ic_house_fill, R.drawable.ic_car_fill, R.drawable.ic_clock_counter_clockwise_fill, R.drawable.ic_gear_six_fill)

// One shell, one navigation, one sheet. Tabs stay in place and every follow-up
// screen rises as a bottom sheet over them, like the dialog in design test.zip.
@Composable private fun Shell(state: PreviewState, set: Change) {
    var lastTab by rememberSaveable { mutableStateOf(Page.HOME) }
    val open = state.page !in tabs
    val behind = if (open) lastTab else state.page
    SideEffect { if (!open) lastTab = state.page }
    val scrolls = tabs.associateWith { rememberScrollState() }
    BoxWithConstraints(Modifier.fillMaxSize().background(base)) {
        val sheetMax = maxHeight * .92f
        // Tab layer. Inert while a sheet is open.
        Box(Modifier.fillMaxSize().then(if (open) Modifier.clearAndSetSemantics { } else Modifier)) {
            // Keep an opaque surface under the new tab. A short, shallow fade prevents ghost text.
            val tabFade = motion(Motion.Screen)
            AnimatedContent(behind, transitionSpec = {
                fadeIn(fade(tabFade)).togetherWith(ExitTransition.KeepUntilTransitionsFinished)
                    .using(androidx.compose.animation.SizeTransform(false) { _, _ -> snap() })
            }, label = "tab") { tab ->
                // Each layer renders its own tab; only the current one takes input.
                val live = !open && tab == state.page
                TabScreen(state.copy(page = tab), if (live) set else { _ -> }, scrolls.getValue(tab))
            }
        }
        Navigation(behind, state, if (open) { _ -> } else set,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        SheetHost(state, set, open, sheetMax)
    }
}

@Composable private fun TabScreen(state: PreviewState, set: Change, scroll: ScrollState) {
    val home = state.page == Page.HOME
    val backdrop = if (home) Brush.verticalGradient(0f to Color(palette.heroTop), .62f to Color(palette.heroBottom))
        else Brush.linearGradient(0f to Color(palette.pageTop), .65f to Color(palette.background),
            start = Offset.Zero, end = Offset(900f, 1600f))
    BoxWithConstraints(Modifier.fillMaxSize().background(backdrop)) {
        val gutter = if (maxWidth < 480.dp) 16.dp else 24.dp
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 620.dp).fillMaxSize().statusBarsPadding()
            .navigationBarsPadding().padding(bottom = 88.dp).verticalScroll(scroll)
            .padding(horizontal = gutter).padding(top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (home) 14.dp else 18.dp)) {
            TopBar(state, set)
            LocalAccount.current?.let { if (it.ui.page in tabs) AccountStatus(it) }
            if (state.locked && !home) Action(s(if (state.review) R.string.review else R.string.resume),
                R.drawable.ic_navigation_arrow_fill) { set(state.copy(page = state.current)) }
            when (state.page) {
                Page.GARAGE -> Garage(state, set)
                Page.HISTORY -> History(state, set)
                Page.SETTINGS -> if (LocalAccount.current != null) AccountSettings(state, set) else Settings(state, set)
                else -> Home(state, set, gutter)
            }
        }
    }
}

// Header: brand mark + Strive, connection status, glass bell with unread dot.
@Composable private fun TopBar(state: PreviewState, set: Change) {
    val unread = state.garage.any { it.due && !it.read }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.strive_logo), null, Modifier.size(width = 32.dp, height = 22.dp), ink)
            Text(s(R.string.brand), style = BrandStyle, color = ink)
        }
        val device = LocalAccount.current?.deviceOnly == true
        if (device) Text("Lokal", color = subdued, style = Small)
        else if (LocalAccount.current == null) Text("Demo", color = subdued, style = Small)
        RoundAction(if (device) R.drawable.ic_device_mobile else if (state.online) R.drawable.ic_cloud_check else R.drawable.ic_cloud_slash,
            if (device) "Penyimpanan lokal" else if (LocalAccount.current != null) "Sinkronisasi" else s(if (state.online) R.string.demo_on else R.string.demo_off), glass = false) {
            set(state.copy(page = Page.SYNC, returnPage = state.page))
        }
        Spacer(Modifier.width(6.dp))
        Box {
            RoundAction(if (unread) R.drawable.ic_bell_fill else R.drawable.ic_bell,
                s(if (unread) R.string.reminder_unread else R.string.reminder)) {
                val first = state.garage.indexOfFirst { it.due && !it.read }
                set(if (first >= 0 && !state.locked) state.copy(index = first, historyIndex = first).reminder() else state.reminder())
            }
            androidx.compose.animation.AnimatedVisibility(unread, Modifier.align(Alignment.TopEnd).padding(11.dp),
                enter = fadeIn(fade(motion(Motion.Reveal))) + scaleIn(ease(motion(Motion.Reveal)), initialScale = .6f),
                exit = fadeOut(fade(motion(Motion.Reveal))) + scaleOut(ease(motion(Motion.Reveal)), targetScale = .6f)) {
                Box(Modifier.size(8.dp).background(Color(palette.negative), CircleShape).border(1.5.dp, Color(palette.sky), CircleShape))
            }
        }
    }
}

// The active pill follows a drag directly and settles without elastic deformation.
@Composable private fun Navigation(current: Page, state: PreviewState, change: Change, modifier: Modifier) {
    val shape = RoundedCornerShape(40.dp)
    val index = tabs.indexOf(current).coerceAtLeast(0)
    val go by rememberUpdatedState { i: Int ->
        val page = tabs[i]
        if (page != current) change(if (page == Page.HISTORY) state.history() else state.copy(page = page, confirmed = false))
    }
    var pointer by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val calm = motion(Motion.Lens) > 0
    val night = palette == StudioNight
    BoxWithConstraints(modifier.padding(bottom = 12.dp).widthIn(max = 460.dp).fillMaxWidth(.94f)
        .glass(Color(palette.dock), Color(palette.glassEdge), shape, Color(palette.shadow), 14.dp)
        .padding(5.dp).selectableGroup()
        .hoverPosition { if (!dragging) pointer = it?.x }
        .pointerInput(Unit) {
            val cell = size.width / tabs.size.toFloat()
            detectHorizontalDragGestures(
                onDragStart = { dragging = true; pointer = it.x },
                onDragEnd = {
                    pointer?.let { go((it / cell).toInt().coerceIn(0, tabs.lastIndex)) }
                    dragging = false; pointer = null
                },
                onDragCancel = { dragging = false; pointer = null },
            ) { change, _ -> change.consume(); pointer = change.position.x }
        }) {
        val width = maxWidth / tabs.size
        val cellPx = with(density) { width.toPx() }
        val follow = pointer.takeIf { dragging }
        val target = if (follow != null) with(density) { (follow - cellPx / 2).coerceIn(0f, cellPx * tabs.lastIndex).toDp() }
            else width * index
        val x by animateDpAsState(target, if (follow != null) snap() else lens(), label = "lens")
        val rim = Brush.verticalGradient(listOf(Color.White.copy(alpha = if (night) .38f else .95f),
            Color.White.copy(alpha = if (night) .06f else .35f)))
        Box(Modifier.offset { IntOffset(x.roundToPx(), 0) }.width(width).height(58.dp)
            .testTag("lens")
            .shadow(3.dp, RoundedCornerShape(32.dp), ambientColor = Color(palette.shadow), spotColor = Color(palette.shadow))
            .background(Color(palette.lens), RoundedCornerShape(32.dp))
            .border(1.dp, rim, RoundedCornerShape(32.dp)))
        Row(Modifier.fillMaxWidth()) {
            tabs.forEachIndexed { i, page ->
                val selected = i == index
                val near = pointer?.let { p -> val d = (p - cellPx * (i + .5f)) / cellPx; exp(-d * d * 1.35f) } ?: 0f
                val grow by animateFloatAsState(if (!calm) 1f else maxOf(1f + .05f * near, if (selected) 1.035f else 1f),
                    ease(motion(Motion.Press + 40)), label = "magnify")
                val lift by animateFloatAsState(if (!calm) 0f else -1f * near, ease(motion(Motion.Press + 40)), label = "lift")
                val color by animateColorAsState(if (selected) ink else subdued, fade(motion(Motion.Tab)), label = "tabColor")
                Column(Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(32.dp))
                    .selectable(selected, role = Role.Tab) { go(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                    Box(Modifier.graphicsLayer {
                        scaleX = grow; scaleY = grow; translationY = lift * density.density
                    }) { FadeGlyph(if (selected) fills[i] else outlines[i], color, 22) }
                    Text(s(names[i]), color = color, maxLines = 1, textAlign = TextAlign.Center,
                        style = Small.copy(fontSize = 12.sp, lineHeight = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium))
                }
            }
        }
    }
}

private class Held(var value: PreviewState)

// dialog in preview.css: backdrop fades (200ms), sheet rises 14dp with a fade
// (280ms, ScreenBench ease cubic-bezier .16,1,.3,1) and leaves with a 150ms fade.
@Composable private fun BoxScope.SheetHost(state: PreviewState, set: Change, open: Boolean, maxHeight: androidx.compose.ui.unit.Dp) {
    val held = remember { Held(state) }
    if (open) held.value = state
    val shown = if (open) state else held.value
    val rise = with(LocalDensity.current) { 8.dp.roundToPx() }
    AnimatedVisibility(open, Modifier.matchParentSize(), // The scrim follows the sheet's own curve, one frame later, so the screen
        // never darkens before the light sheet arrives.
        enter = fadeIn(fade(motion(Motion.Sheet), if (motion(Motion.Sheet) > 0) 32 else 0)),
        exit = fadeOut(fade(motion(Motion.ScrimOut)))) {
        Box(Modifier.fillMaxSize().background(Color(palette.scrim))
            .clickable(remember { MutableInteractionSource() }, null, enabled = open && !state.locked) { set(state.back()) })
    }
    AnimatedVisibility(open, Modifier.align(Alignment.BottomCenter),
        enter = fadeIn(fade(motion(Motion.Sheet))) + slideInVertically(ease(motion(Motion.Sheet))) { rise },
        exit = fadeOut(fade(motion(Motion.SheetOut)))) {
        val shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
        Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().heightIn(max = maxHeight)
            .shadow(24.dp, shape, ambientColor = Color(palette.shadow), spotColor = Color(palette.shadow))
            .background(Color(palette.sheet), shape).clip(shape)
            .navigationBarsPadding().imePadding()) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(36.dp, 4.dp)
                .background(line, CircleShape))
            val change: Change = if (open) set else { _ -> }
            CompositionLocalProvider(LocalSheetClose provides { if (open) set(shown.back()) }) {
                PageFade(shown, change, Modifier.weight(1f, fill = false)) { st, ch ->
                    Column(Modifier.verticalScroll(rememberScrollState())
                        .padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) { SheetContent(st, ch) }
                }
            }
            // Keep the stop action within reach while recording.
            if (shown.page == Page.RECORD) Box(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp)) {
                val account = LocalAccount.current
                val context = LocalContext.current
                if (account != null) {
                    Action(if (account.stopping) "Mengakhiri…" else "Akhiri perjalanan", R.drawable.ic_stop_fill,
                        enabled = !account.stopping && open) { account.stop(context) }
                } else Action(s(if (shown.signal == Signal.INTERRUPTED) R.string.break_demo else R.string.finish),
                    R.drawable.ic_stop_fill) { change(shown.stop()) }
            }
        }
    }
}

@Composable private fun SheetContent(state: PreviewState, set: Change) {
    LocalAccount.current?.let {
        AccountSheet(it, state, set)
        return
    }
    when (state.page) {
        Page.PREPARE, Page.RECORD, Page.REVIEW -> Trip(state, set, false)
        Page.SUMMARY, Page.DETAIL -> Detail(state, set)
        Page.SERVICE, Page.CONFIRM -> Service(state, set)
        Page.REMINDER -> Reminder(state, set)
        Page.SYNC -> Sync(state, set)
        Page.SCHEDULE -> Schedule(state, set)
        Page.INTRO, Page.PRIVACY -> About(state, set)
        Page.SHOP, Page.BOOK, Page.ORDER, Page.DATE -> Workshop(state, set)
        Page.MANUAL -> ManualTrip(state, set)
        Page.STATS -> Statistics(state, set)
        else -> {}
    }
}
