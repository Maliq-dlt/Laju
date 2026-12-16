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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideOut
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource as s
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val LocalToggleDemo = compositionLocalOf<() -> Unit> { {} }
internal typealias Change = (PreviewState) -> Unit

class MainActivity : ComponentActivity() {
    private lateinit var accountModel: AccountModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[AccountModel::class.java]
        accountModel = model
        model.consumeGoogleCallback(intent?.data)
        setContent {
            val controller by model.account.collectAsStateWithLifecycle()
            val account = controller
            val recording by model.recording.collectAsStateWithLifecycle()
            val state = account?.ui ?: PreviewState(garage = emptyList())
            val profile = model.profile?.takeIf { it.owner == account?.owner && account.signed }
            val active = state.locked || recording
            StriveTheme(state) {
                StartScreen(window, active) {
                    Box(Modifier.fillMaxSize()) {
                        if (profile != null && account != null) key(account) {
                            BackHandler(state.page != Page.HOME || state.locked) { account.navigate(state.back()) }
                            CompositionLocalProvider(LocalAccount provides account, LocalProfile provides profile) {
                                val appear = remember { androidx.compose.animation.core.Animatable(0f) }
                                val ms = motion(430)
                                LaunchedEffect(ms) { appear.animateTo(1f, travel(ms)) }
                                Box(Modifier.fillMaxSize().background(base)) {
                                    Box(Modifier.fillMaxSize().graphicsLayer {
                                        alpha = appear.value
                                        scaleX = .965f + .035f * appear.value
                                        scaleY = scaleX
                                        translationY = (1f - appear.value) * size.height * .018f
                                    }) {
                                        if (state.garage.isEmpty()) FirstVehicle(account)
                                        else Shell(state, account::navigate)
                                    }
                                }
                            }
                        }
                        val duration = motion(280)
                        AnimatedVisibility(profile == null || account == null,
                            enter = androidx.compose.animation.EnterTransition.None,
                            exit = fadeOut(fade(duration)) + scaleOut(travel(duration), targetScale = .97f)) {
                            if (recording) {
                                // Allow stopping an existing trip without showing private garage data.
                                val context = LocalContext.current
                                Entry {
                                    Heading("Perjalanan sedang direkam")
                                    Action("Akhiri perjalanan", R.drawable.ic_stop_fill,
                                        enabled = account?.stopping != true) {
                                        if (account?.ui?.recording == true) account.stop(context)
                                        else id.laju.core.location.TripRecorderService.stop(context)
                                    }
                                }
                            } else SignIn(model)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        accountModel.consumeGoogleCallback(intent.data)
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
        val night by animateFloatAsState(if (dark) 1f else 0f,
            fade(if (state.reduce) 0 else motion(Motion.Screen)), label = "theme")
        val colors = studioPalette(night)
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
    val source = remember { SheetSource() }
    var lastTab by rememberSaveable { mutableStateOf(Page.HOME) }
    val open = state.page !in tabs
    val behind = if (open) lastTab else state.page
    SideEffect { if (!open) lastTab = state.page }
    val scrolls = tabs.associateWith { rememberScrollState() }
    CompositionLocalProvider(LocalSource provides source) {
        BoxWithConstraints(Modifier.fillMaxSize().then(if (LocalOpening.current) Modifier else Modifier.background(base))) {
            val sheetMax = maxHeight * .92f
            val selected = tabs.indexOf(behind)
            val swipe = remember { SwipeMotion(selected) }
            val enabled = !open && !state.locked && LocalAccount.current?.starting != true
            SwipePages(selected, tabs.size, enabled, swipe,
                Modifier.fillMaxSize().then(if (open) Modifier.clearAndSetSemantics { } else Modifier),
                select = { index ->
                    val page = tabs[index]
                    set(if (page == Page.HISTORY) state.history() else state.copy(page = page, confirmed = false))
                }) { index, active ->
                val tab = tabs[index]
                val shown = if (!active && tab == Page.HISTORY) state.history() else state.copy(page = tab)
                TabScreen(shown, if (active && !open) set else { _ -> }, scrolls.getValue(tab))
            }
            Navigation(behind, state, if (open) { _ -> } else set, swipe,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
            SheetHost(state, set, open, sheetMax, constraints.maxWidth, constraints.maxHeight)
        }
    }
}

@Composable private fun TabScreen(state: PreviewState, set: Change, scroll: ScrollState) {
    val home = state.page == Page.HOME
    val backdrop = if (home) Brush.verticalGradient(0f to Color(palette.heroTop), .62f to Color(palette.heroBottom))
        else Brush.linearGradient(0f to Color(palette.pageTop), .65f to Color(palette.background),
            start = Offset.Zero, end = Offset(900f, 1600f))
    BoxWithConstraints(Modifier.fillMaxSize().then(if (LocalOpening.current) Modifier else Modifier.background(backdrop))) {
        val gutter = if (maxWidth < 480.dp) 16.dp else 24.dp
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 620.dp).fillMaxSize().statusBarsPadding()
            .navigationBarsPadding().padding(bottom = 88.dp).verticalScroll(scroll)
            .padding(horizontal = gutter).padding(top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (home) 14.dp else 18.dp)) {
            TopBar(state, set)
            LocalAccount.current?.let { if (it.ui.page in tabs) AccountStatus(it) }
            if (state.locked && !home) Action(s(if (state.review) R.string.review else R.string.resume),
                R.drawable.ic_navigation_arrow_fill) { set(state.copy(page = state.current)) }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (home) 14.dp else 18.dp)) {
                when (state.page) {
                    Page.GARAGE -> Garage(state, set)
                    Page.HISTORY -> History(state, set)
                    Page.SETTINGS -> if (LocalAccount.current != null) AccountSettings(state, set) else Settings(state, set)
                    else -> Home(state, set, gutter)
                }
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
        val source = LocalSource.current
        var bell by remember { mutableStateOf(Rect.Zero) }
        Box(Modifier.onGloballyPositioned { bell = it.boundsInRoot() }) {
            RoundAction(if (unread) R.drawable.ic_bell_fill else R.drawable.ic_bell,
                s(if (unread) R.string.reminder_unread else R.string.reminder)) {
                source.bounds = bell
                source.page = Page.REMINDER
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
@Composable private fun Navigation(current: Page, state: PreviewState, change: Change, swipe: SwipeMotion, modifier: Modifier) {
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
    val night = palette.dark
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
        val iconsOnly = width.value < 76f * density.fontScale
        val cellPx = with(density) { width.toPx() }
        val follow = pointer.takeIf { dragging }
        val rim = Brush.verticalGradient(listOf(Color.White.copy(alpha = if (night) .38f else .95f),
            Color.White.copy(alpha = if (night) .06f else .35f)))
        Box(Modifier.offset {
            val position = follow?.let { (it / cellPx - .5f).coerceIn(0f, tabs.lastIndex.toFloat()) }
                ?: swipe.position
            IntOffset((width * position).roundToPx(), 0)
        }.width(width).height(58.dp)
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
                val label = s(names[i])
                Column(Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(32.dp))
                    .then(if (iconsOnly) Modifier.semantics { contentDescription = label } else Modifier)
                    .selectable(selected, role = Role.Tab) { go(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                    Box(Modifier.graphicsLayer {
                        scaleX = grow; scaleY = grow; translationY = lift * density.density
                    }) { FadeGlyph(if (selected) fills[i] else outlines[i], color, if (iconsOnly) 28 else 22) }
                    if (!iconsOnly) Text(label, color = color, maxLines = 1, textAlign = TextAlign.Center,
                        style = Small.copy(fontSize = 12.sp, lineHeight = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium))
                }
            }
        }
    }
}

internal class SheetSource {
    var bounds = Rect.Zero
    var page: Page? = null
}
internal val LocalSource = compositionLocalOf { SheetSource() }
private class Held(var value: PreviewState) {
    var origin: Rect? = null
    var first: Page? = null
    var visible = false
}

// Match the first panel to its actual tap target. Nested sheets retain that same anchor.
@Composable private fun BoxScope.SheetHost(state: PreviewState, set: Change, open: Boolean,
    maxHeight: androidx.compose.ui.unit.Dp, width: Int, height: Int) {
    val held = remember { Held(state) }
    val source = LocalSource.current
    if (open && !held.visible) {
        held.first = state.page
        held.origin = source.bounds.takeIf { source.page == state.page && !it.isEmpty }
        source.page = null
    }
    held.visible = open
    if (open) held.value = state
    val anchor = held.origin
    val bell = anchor != null && held.first == Page.REMINDER
    val zoom = motion(if (bell) 390 else 440)
    val close = motion(285)
    val start = if (bell) .11f else .68f
    val inset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 10.dp
    val top = with(LocalDensity.current) { inset.roundToPx() }
    val offset: (IntSize) -> IntOffset = { size ->
        val y = if (bell) top + size.height / 2 else height - size.height / 2
        if (anchor == null) IntOffset.Zero else IntOffset(
            (anchor.center.x - width / 2f).roundToInt(), (anchor.center.y - y).roundToInt())
    }
    val shown = if (open) state else held.value
    val rise = with(LocalDensity.current) { 22.dp.roundToPx() }
    AnimatedVisibility(open, Modifier.matchParentSize(), // The scrim follows the sheet's own curve, one frame later, so the screen
        // never darkens before the light sheet arrives.
        enter = fadeIn(fade(motion(Motion.Sheet), if (motion(Motion.Sheet) > 0) 32 else 0)),
        exit = fadeOut(fade(motion(Motion.ScrimOut)))) {
        Box(Modifier.fillMaxSize().background(Color(palette.scrim))
            .clickable(remember { MutableInteractionSource() }, null, enabled = open && !state.locked) { set(state.back()) })
    }
    val placement = if (bell) Modifier.align(Alignment.TopCenter).padding(top = inset, start = 12.dp, end = 12.dp)
        else Modifier.align(Alignment.BottomCenter)
    AnimatedVisibility(open, placement,
        enter = if (anchor != null) fadeIn(fade(motion(190))) + scaleIn(travel(zoom), initialScale = start) +
            slideIn(travel(zoom), offset)
        else fadeIn(fade(motion(Motion.Screen))) + slideInVertically(travel(motion(Motion.Sheet))) { rise },
        exit = if (anchor != null) fadeOut(fade(close)) + scaleOut(travel(close), targetScale = start) +
            slideOut(travel(close), offset)
        else fadeOut(fade(motion(Motion.SheetOut))) + slideOutVertically(travel(motion(Motion.SheetOut))) { rise / 2 }) {
        val shape = if (bell) RoundedCornerShape(30.dp) else RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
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
    if (state.page == Page.PROFILE) return ProfilePanel(state)
    if (state.page == Page.VEHICLE) return GarageDetail(state, set)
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
