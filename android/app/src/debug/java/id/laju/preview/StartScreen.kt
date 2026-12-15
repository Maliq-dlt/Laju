package id.laju.preview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.laju.R
import kotlinx.coroutines.delay

// A visual entry gesture only. Never gate a running recorder or an interrupted journey.
@Composable internal fun StartScreen(skip: Boolean, content: @Composable () -> Unit) {
    var entered by rememberSaveable { mutableStateOf(skip) }
    var charging by rememberSaveable { mutableStateOf(false) }
    val duration = motion(1800)
    val progress = remember { Animatable(0f) }
    LaunchedEffect(charging, duration, skip) {
        if (skip) entered = true
        if (!entered && charging) {
            if (duration > 0) {
                progress.animateTo(1f, tween(duration, easing = LinearOutSlowInEasing))
                delay(125)
            }
            entered = true
        }
    }
    Box(Modifier.fillMaxSize().background(base)) {
        if (entered || skip) content()
        AnimatedVisibility(!entered && !skip, enter = EnterTransition.None,
            exit = fadeOut(fade(if (skip) 0 else motion(260)))) {
            val name = stringResource(R.string.enter_strive)
            Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                Color(palette.heroTop), Color(palette.heroBottom), base)))
                .safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(painterResource(R.drawable.strive_logo), null, Modifier.size(48.dp, 32.dp), ink)
                    Text("Strive", color = ink, style = BrandStyle.copy(fontSize = 38.sp, lineHeight = 46.sp))
                }
                Spacer(Modifier.height(38.dp))
                Box(Modifier.widthIn(max = 400.dp).fillMaxWidth()) { Studio(0, 178.dp) }
                Spacer(Modifier.height(32.dp))
                val color = ink
                val inverse = Color(palette.onPrimary)
                val percent by remember { derivedStateOf { (progress.value * 100).toInt() } }
                Box(Modifier.size(190.dp).clip(CircleShape)
                    .clickable(enabled = !charging, role = Role.Button, onClickLabel = name) { charging = true }
                    .semantics {
                        contentDescription = name
                        if (charging) progressBarRangeInfo = ProgressBarRangeInfo(percent / 100f, 0f..1f)
                    }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = 5.dp.toPx()
                        val r = size.minDimension / 2 - 17.dp.toPx()
                        repeat(60) { step ->
                            rotate(6f * step) {
                                val len = if (step % 5 == 0) 7.dp.toPx() else 3.dp.toPx()
                                drawLine(color.copy(alpha = if (step % 5 == 0) .46f else .20f),
                                    Offset(center.x, 2.dp.toPx()), Offset(center.x, 2.dp.toPx()+len), 1.4.dp.toPx(), StrokeCap.Round)
                            }
                        }
                        drawCircle(color.copy(alpha = .10f), r, style = Stroke(w))
                        if (progress.value > 0f) drawArc(color, -90f, 360f * progress.value, false,
                            Offset(center.x-r,center.y-r), androidx.compose.ui.geometry.Size(r*2,r*2),
                            style = Stroke(w,cap = StrokeCap.Round))
                    }
                    Box(Modifier.size(130.dp).shadow(6.dp, CircleShape).background(Brush.verticalGradient(
                        listOf(Color(palette.primaryTop), Color(palette.primaryBottom))), CircleShape),
                        contentAlignment = Alignment.Center) {
                        if (charging) Text("$percent%", color = inverse, style = if (wideText) Section else Hero,
                            modifier = Modifier.clearAndSetSemantics { })
                        else Canvas(Modifier.size(44.dp)) {
                            val stroke = 3.5.dp.toPx()
                            val pad = 4.dp.toPx()
                            drawArc(inverse, -53f, 286f, false, Offset(pad,pad),
                                androidx.compose.ui.geometry.Size(size.width-pad*2, size.height-pad*2),
                                style = Stroke(stroke, cap = StrokeCap.Round))
                            drawLine(inverse, Offset(center.x, 1.dp.toPx()), Offset(center.x, center.y), stroke, StrokeCap.Round)
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text(stringResource(if (charging) R.string.opening_strive else R.string.tap_to_enter),
                    style = Strong, color = subdued, textAlign = TextAlign.Center)
            }
        }
    }
}
