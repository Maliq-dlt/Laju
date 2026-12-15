package id.laju.preview

import id.laju.R

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource as s
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp

@Composable internal fun Sync(state: PreviewState, set: Change) {
    Heading(s(R.string.sync), s(R.string.demo_network))
    Panel {
        state.garage.forEachIndexed { i, vehicle ->
            Text(vehicleName(i), color = ink, style = Section)
            PairLine(s(R.string.device), km(vehicle.estimate))
            PairLine(s(R.string.official), km(vehicle.official))
            PairLine(s(R.string.queue), androidx.compose.ui.res.pluralStringResource(R.plurals.count_trips, vehicle.waiting.size, vehicle.waiting.size))
            if (vehicle.draft != null) Text(s(R.string.draft_saved), color = subdued, style = Label)
            if (i != state.garage.lastIndex) Rule()
        }
    }
    Text(s(if (state.online) R.string.go_offline_info
        else R.string.go_online_info),
        style = Body, color = subdued)
    Action(s(if (state.online) R.string.go_offline else R.string.go_online),
        R.drawable.ic_arrows_clockwise) { set(state.connect(!state.online).back()) }
}

@Composable internal fun Settings(state: PreviewState, set: Change) {
    var reset by rememberSaveable { mutableStateOf(false) }
    Heading(s(R.string.settings))
    Text(vehicleName(state.index), style = Body, color = subdued)
    Action("Kembali ke GPS perangkat", R.drawable.ic_map_pin, click = LocalToggleDemo.current)
    StudioList {
        RowItem(R.drawable.ic_device_mobile, s(R.string.demo), s(R.string.demo_desc)) {
            set(state.copy(page = Page.INTRO))
        }
        Rule()
        RowItem(R.drawable.ic_arrows_clockwise, s(R.string.sync),
            s(if (state.online) R.string.demo_on else R.string.demo_off)) { set(state.copy(page = Page.SYNC, returnPage = Page.SETTINGS)) }
    }
    Text(s(R.string.appearance), color = ink, style = Section)
    Options(listOf(s(R.string.system), s(R.string.light), s(R.string.dark)), state.theme.ordinal) {
        set(state.copy(theme = ThemeMode.entries[it]))
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(22.dp))
        .toggleable(state.reduce, role = Role.Switch) { set(state.copy(reduce = it)) },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(s(R.string.reduce), style = Strong, color = ink)
            Text(s(R.string.reduce_help), style = Small, color = subdued)
        }
        CalmSwitch(state.reduce)
    }
    Rule()
    StudioList {
        RowItem(R.drawable.ic_shield_check, s(R.string.privacy), s(R.string.no_permissions)) {
            set(state.copy(page = Page.PRIVACY, returnPage = Page.SETTINGS))
        }
        if (!state.locked) {
            Rule()
            RowItem(R.drawable.ic_calendar_blank, s(R.string.simulation_day), state.v.today.pretty()) {
                set(state.copy(page = Page.DATE))
            }
            Rule()
            RowItem(R.drawable.ic_arrow_counter_clockwise, s(R.string.reset), s(R.string.restore_example)) { reset = true }
        }
    }
    if (reset) ConfirmDialog(s(R.string.reset_title), s(R.string.reset_info),
        s(R.string.reset), { reset = false }) {
            reset = false
            set(studioStart().copy(theme = state.theme, reduce = state.reduce))
        }
}

@Composable internal fun About(state: PreviewState, set: Change) {
    if (state.page == Page.INTRO) {
        Heading(s(R.string.welcome), s(R.string.benefit))
        Panel {
            RowItem(R.drawable.ic_motorcycle, s(R.string.first), s(R.string.first_body))
            RowItem(R.drawable.ic_path, s(R.string.second), s(R.string.second_body))
            RowItem(R.drawable.ic_wrench, s(R.string.third), s(R.string.third_body))
        }
        Notice(s(R.string.intro_demo))
        Action(s(R.string.to_home), R.drawable.ic_arrow_right) { set(state.copy(page = Page.HOME)) }
        Action(s(R.string.privacy), primary = false) { set(state.copy(page = Page.PRIVACY, returnPage = Page.INTRO)) }
    } else {
        Heading(s(R.string.privacy))
        Text(if (LocalAccount.current == null) s(R.string.privacy_text)
            else if (LocalAccount.current?.deviceOnly == true) "GPS hanya aktif saat merekam. Ringkasan disimpan di ponsel tanpa koordinat mentah dan tidak diunggah. Menghapus data aplikasi akan menghapus semua rekaman lokal."
            else "Rekaman berjalan setelah Anda menekan Mulai. Ringkasan perjalanan disimpan per akun. Koordinat mentah tidak dikirim ke server.",
            style = Body, color = ink)
        Text(s(R.string.licenses), style = Section, color = ink)
        val ctx = androidx.compose.ui.platform.LocalContext.current
        var file by rememberSaveable { mutableStateOf("") }
        val terms = listOf(s(R.string.manrope), s(R.string.inter), s(R.string.phosphor), s(R.string.photo_credits))
        val files = listOf("manrope-OFL.txt", "inter-OFL.txt", "Phosphor-MIT.txt", "Vehicles.txt")
        StudioList {
            files.forEachIndexed { i, value ->
                RowItem(R.drawable.ic_info, terms[i], active = file == value) { file = if (file == value) "" else value }
                if (file == value) {
                    val text by produceState("", value) {
                        this.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            ctx.assets.open("licenses/" + value).bufferedReader().use { it.readText() }
                        }
                    }
                    Text(text, color = subdued, style = Small)
                }
            }
        }
    }
}
