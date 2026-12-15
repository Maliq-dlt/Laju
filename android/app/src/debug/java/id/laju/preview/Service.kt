package id.laju.preview

import id.laju.R

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as s
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import id.laju.core.domain.OdometerMath

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType

@Composable internal fun Field(
    label: String, value: String, number: Boolean = false, error: String? = null, update: (String) -> Unit,
) {
    OutlinedTextField(value, {
        if (number) {
            if (it.length <= 7 && it.all { c -> c in '0'..'9' }) update(it)
        } else update(it.take(90))
    }, Modifier.fillMaxWidth(), label = { Text(label, style = Label) },
        supportingText = if (error == null) null else ({ Text(error, style = Small) }),
        isError = error != null, singleLine = number, maxLines = if (number) 1 else 3,
        textStyle = Body, shape = RoundedCornerShape(20.dp),
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text))
}

@Composable internal fun Service(state: PreviewState, set: Change) {
    val edit = state.edit ?: return
    val v = state.v
    val step = v.interval ?: return
    val panel = edit.meters
    val confirm = state.page == Page.CONFIRM
    val canCommit = state.online && v.waiting.isEmpty()
    val valid = edit.validFor(v)
    val label = s(R.string.new_target)
    val bad = when {
        panel == null -> s(R.string.invalid_panel)
        panel < v.anchor -> s(R.string.panel_low, km(v.anchor))
        panel + step > OdometerMath.MAX_VEHICLE_METERS -> s(R.string.too_large)
        else -> null
    }
    Heading(s(if (confirm) R.string.confirm_service else R.string.service), vehicleName(state.index))
    Reveal(!canCommit) { Notice(s(R.string.draft_hint), R.drawable.ic_wifi_slash, true) }
    if (!confirm) {
        PairLine(s(R.string.date), edit.date)

        Field(s(R.string.panel_input), edit.km, true, bad) { set(state.copy(edit = edit.copy(km = it))) }
        if (edit.bookingId != null) PairLine(s(R.string.job), edit.job)
        else Field(s(R.string.job), edit.job) { set(state.copy(edit = edit.copy(job = it))) }
        Reveal(panel != v.estimate && bad == null) {
            Field(s(R.string.reason), edit.reason, error = if (edit.reason.isBlank()) s(R.string.why) else null) {
                set(state.copy(edit = edit.copy(reason = it)))
            }
        }
    }
    if (bad == null && panel != null) {
        Panel {
            Text(s(if (confirm) R.string.review_data else R.string.preview), color = ink, style = Section)
            if (confirm) {
                PairLine(s(R.string.date), edit.date)
                PairLine(s(R.string.job), edit.job)
                if (edit.reason.isNotBlank()) PairLine(s(R.string.reason), edit.reason)
            }
            PairLine(s(R.string.device), km(v.estimate))
            PairLine(s(R.string.panel), km(panel))
            val delta = panel - v.estimate
            PairLine(s(R.string.delta), (if (delta > 0) "+" else "") + km(delta))
            Rule()
            PairLine(label, km(panel + step), accent)
        }
    }
    if (confirm) Text(s(R.string.effect), style = Body, color = subdued)
    if (edit.job.isBlank()) Text(s(R.string.job_help), style = Small, color = subdued)
    // Closing a service cycle is the one irreversible step, so it uses Hold to Confirm.
    if (confirm) HoldAction(s(R.string.confirm_service), s(R.string.hold_hint), R.drawable.ic_check, valid) { set(state.confirm()) }
    else Action(s(if (canCommit) R.string.check_data else R.string.draft), R.drawable.ic_check, enabled = valid) { set(state.store()) }
    if (confirm) Action(s(R.string.edit), R.drawable.ic_pencil_simple, false) { set(state.back()) }
}

@Composable internal fun Schedule(state: PreviewState, set: Change) {
    var interval by rememberSaveable { mutableStateOf((state.v.interval?.div(1000) ?: 5000).toString()) }
    val distance = interval.toLongOrNull()?.takeIf { it in 1..100000 }?.times(1000)
    val panel = if (state.v.interval == null) state.v.estimate else state.v.panel
    var months by rememberSaveable { mutableStateOf(state.v.months.toString()) }
    val period = months.toIntOrNull()?.takeIf { it in 1..60 }
    val date = if (state.v.interval == null) state.v.today else state.v.lastService
    Heading(s(R.string.schedule), vehicleName(state.index))
    Text(s(R.string.new_interval),
        color = subdued, style = Body)
    Field(s(R.string.interval), interval, true, if (distance == null) s(R.string.invalid_interval) else null) {
        interval = it
    }
    Field(s(R.string.months), months, true, if (period == null) s(R.string.month_error) else null) { months = it }
    if (period != null) PairLine(s(R.string.due_day), OdometerMath.addCalendarMonths(date, period).pretty())
    PairLine(s(R.string.start_point), km(panel))
    if (distance != null) PairLine(s(R.string.new_target), km(panel + distance), accent)
    Action(s(R.string.apply_schedule), enabled = distance != null && period != null && !state.locked && panel + distance <= OdometerMath.MAX_VEHICLE_METERS) {
        set(state.update(state.v.copy(panel = panel, interval = distance, lastService = date,
            months = requireNotNull(period))).copy(page = if (state.scheduleFrom == Page.SHOP) Page.SHOP else Page.HOME))
    }
}
