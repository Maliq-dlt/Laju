package id.laju.app

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import id.laju.R
import id.laju.core.designsystem.LajuPalette
import id.laju.core.designsystem.LajuTokens
import id.laju.core.domain.OdometerMath
import id.laju.core.model.VehicleSnapshot
import id.laju.core.model.VehicleType
import id.laju.feature.MainTab
import id.laju.feature.SyntheticPreviewFixtures

// Native Android UI container implementing Quiet Performance tokens and 4-tab IA (PRD §10.1, DESIGN §3).
// ponytail: uses native Android Views so the foundation compiles with zero external UI deps under
// strict Gradle verification. Frontend team can swap screen containers to Jetpack Compose incrementally
// while reusing core.model, core.domain, core.network, core.designsystem, and feature.UiStates.
class MainActivity : Activity() {

    private var currentTab: MainTab = MainTab.BERANDA
    private var selectedVehicle: VehicleSnapshot = SyntheticPreviewFixtures.motor
    private lateinit var contentContainer: LinearLayout
    private lateinit var navBar: LinearLayout
    private lateinit var palette: LajuPalette

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        palette = resolvePalette()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            fitsSystemWindows = true
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(LajuTokens.SpacingDp.MD), dp(LajuTokens.SpacingDp.LG), dp(LajuTokens.SpacingDp.MD), dp(LajuTokens.SpacingDp.LG))
        }
        scroll.addView(contentContainer)

        val divider = View(this).apply {
            setBackgroundColor(palette.outlineSubtle)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        }

        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(palette.surface)
            setPadding(dp(LajuTokens.SpacingDp.SM), dp(LajuTokens.SpacingDp.SM), dp(LajuTokens.SpacingDp.SM), dp(LajuTokens.SpacingDp.SM))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        root.addView(scroll)
        root.addView(divider)
        root.addView(navBar)
        setContentView(root)

        renderAll()
    }

    private fun renderAll() {
        renderNavBar()
        contentContainer.removeAllViews()
        when (currentTab) {
            MainTab.BERANDA -> renderDashboard()
            MainTab.GARASI -> renderGarage()
            MainTab.RIWAYAT -> renderHistory()
            MainTab.PENGATURAN -> renderSettings()
        }
    }

    // UI03 — Beranda (One Answer First: active vehicle + remaining service distance + primary start action)
    private fun renderDashboard() {
        val state = SyntheticPreviewFixtures.dashboard(selectedVehicle)
        val v = state.activeVehicle ?: return

        contentContainer.addView(badge(getString(R.string.label_simulation_banner), palette.info))
        contentContainer.addView(spacer(LajuTokens.SpacingDp.MD))
        contentContainer.addView(heading(getString(R.string.app_name), LajuTokens.TextSizeSp.DISPLAY))
        contentContainer.addView(muted(getString(R.string.tagline_every_km)))
        contentContainer.addView(spacer(LajuTokens.SpacingDp.LG))

        // Primary Quiet Performance focus panel
        val heroPanel = panel().apply {
            addView(label("${if (v.type == VehicleType.MOTOR) "Motor" else "Mobil"} • ${v.alias}"))
            addView(spacer(LajuTokens.SpacingDp.SM))
            addView(
                metricText(
                    OdometerMath.formatServiceCountdown(v.remainingM),
                    LajuTokens.TextSizeSp.METRIC_PRIMARY,
                    if ((v.remainingM ?: 1L) <= 0L) palette.warning else palette.onSurface,
                ),
            )
            addView(spacer(LajuTokens.SpacingDp.SM))
            addView(
                body(
                    getString(
                        R.string.dashboard_odometer_estimate,
                        OdometerMath.formatOdometerKm(state.localEstimateM),
                    ),
                ),
            )
            val targetText = v.dueM?.let {
                getString(R.string.dashboard_service_target, OdometerMath.formatOdometerKm(it))
            } ?: getString(R.string.schedule_unset)
            addView(muted(targetText))
            addView(spacer(LajuTokens.SpacingDp.MD))
            addView(
                primaryButton(getString(R.string.action_start_trip)) {
                    // Frontend hook: navigate to UI04 Persiapan -> UI05 Rekaman
                    currentTab = MainTab.RIWAYAT
                    renderAll()
                },
            )
        }
        contentContainer.addView(heroPanel)
        contentContainer.addView(spacer(LajuTokens.SpacingDp.MD))

        val statusPanel = panel().apply {
            addView(label(getString(R.string.section_sync_status)))
            addView(spacer(LajuTokens.SpacingDp.XS))
            addView(body(getString(R.string.status_offline_ready)))
            addView(muted(getString(R.string.dashboard_frontend_shell_note)))
        }
        contentContainer.addView(statusPanel)
    }

    // UI02 — Garasi
    private fun renderGarage() {
        val state = SyntheticPreviewFixtures.garage(selectedVehicle.vehicleId)
        contentContainer.addView(heading(getString(R.string.tab_garage), LajuTokens.TextSizeSp.TITLE))
        contentContainer.addView(muted(getString(R.string.garage_subtitle)))
        contentContainer.addView(spacer(LajuTokens.SpacingDp.MD))

        for (v in state.vehicles) {
            val isActive = v.vehicleId == state.activeVehicleId
            val card = panel(highlighted = isActive).apply {
                addView(label(if (v.type == VehicleType.MOTOR) "Motor" else "Mobil"))
                addView(heading(v.alias, LajuTokens.TextSizeSp.SECTION))
                addView(body(OdometerMath.formatOdometerKm(v.estimateM)))
                addView(muted(OdometerMath.formatServiceCountdown(v.remainingM)))
                if (!isActive) {
                    addView(spacer(LajuTokens.SpacingDp.SM))
                    addView(
                        secondaryButton(getString(R.string.action_select_vehicle)) {
                            selectedVehicle = v
                            currentTab = MainTab.BERANDA
                            renderAll()
                        },
                    )
                }
            }
            contentContainer.addView(card)
            contentContainer.addView(spacer(LajuTokens.SpacingDp.MD))
        }
    }

    // UI09 — Riwayat
    private fun renderHistory() {
        val state = SyntheticPreviewFixtures.history()
        contentContainer.addView(heading(getString(R.string.tab_history), LajuTokens.TextSizeSp.TITLE))
        contentContainer.addView(muted(getString(R.string.history_subtitle)))
        contentContainer.addView(spacer(LajuTokens.SpacingDp.MD))

        for (trip in state.trips) {
            val card = panel().apply {
                addView(label("${trip.quality.name} • ${trip.syncStatus.name}"))
                addView(
                    heading(
                        "${OdometerMath.formatOdometerKm(trip.distanceM.toLong())} • ${trip.durationS / 60} menit",
                        LajuTokens.TextSizeSp.SECTION,
                    ),
                )
                val peak = trip.peakKmh?.let { "${it.toInt()} km/jam" } ?: "—"
                addView(body("Rata-rata ${trip.averageKmh.toInt()} km/jam • Puncak $peak"))
                addView(muted("Engine ${trip.filterVersion} • Titik valid ${trip.acceptedPoints}"))
            }
            contentContainer.addView(card)
            contentContainer.addView(spacer(LajuTokens.SpacingDp.MD))
        }
    }

    // UI10 — Pengaturan
    private fun renderSettings() {
        val state = SyntheticPreviewFixtures.settings()
        contentContainer.addView(heading(getString(R.string.tab_settings), LajuTokens.TextSizeSp.TITLE))
        contentContainer.addView(spacer(LajuTokens.SpacingDp.MD))

        val accountCard = panel().apply {
            addView(label(getString(R.string.section_account)))
            addView(body(state.accountLabel))
            addView(muted(getString(R.string.settings_privacy_note)))
        }
        contentContainer.addView(accountCard)
        contentContainer.addView(spacer(LajuTokens.SpacingDp.MD))

        val prefCard = panel().apply {
            addView(label(getString(R.string.section_preferences)))
            addView(body("Tema: ${state.themeMode} • Bahasa: ${state.languageLabel}"))
            addView(muted(getString(R.string.settings_backup_note)))
        }
        contentContainer.addView(prefCard)
    }

    private fun renderNavBar() {
        navBar.removeAllViews()
        val tabs = listOf(
            MainTab.BERANDA to getString(R.string.tab_home),
            MainTab.GARASI to getString(R.string.tab_garage),
            MainTab.RIWAYAT to getString(R.string.tab_history),
            MainTab.PENGATURAN to getString(R.string.tab_settings),
        )
        for ((tab, title) in tabs) {
            val active = tab == currentTab
            val btn = Button(this).apply {
                text = title
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, LajuTokens.TextSizeSp.LABEL)
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (active) palette.primary else palette.onSurfaceMuted)
                setBackgroundColor(0x00000000)
                minHeight = dp(LajuTokens.SpacingDp.MIN_TOUCH_TARGET)
                contentDescription = title
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    if (currentTab != tab) {
                        currentTab = tab
                        renderAll()
                    }
                }
            }
            navBar.addView(btn)
        }
    }

    private fun panel(highlighted: Boolean = false): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(LajuTokens.SpacingDp.MD), dp(LajuTokens.SpacingDp.MD), dp(LajuTokens.SpacingDp.MD), dp(LajuTokens.SpacingDp.MD))
        background = GradientDrawable().apply {
            setColor(palette.surface)
            cornerRadius = dp(LajuTokens.SpacingDp.CARD_RADIUS).toFloat()
            setStroke(dp(1), if (highlighted) palette.primary else palette.outlineSubtle)
        }
    }

    private fun primaryButton(labelText: String, onClick: () -> Unit): Button = Button(this).apply {
        text = labelText
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, LajuTokens.TextSizeSp.ACTION)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(palette.onPrimary)
        minHeight = dp(LajuTokens.SpacingDp.MIN_TOUCH_TARGET)
        background = GradientDrawable().apply {
            setColor(palette.primary)
            cornerRadius = dp(LajuTokens.SpacingDp.BUTTON_RADIUS).toFloat()
        }
        setOnClickListener { onClick() }
    }

    private fun secondaryButton(labelText: String, onClick: () -> Unit): Button = Button(this).apply {
        text = labelText
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, LajuTokens.TextSizeSp.LABEL)
        setTextColor(palette.onSurface)
        minHeight = dp(LajuTokens.SpacingDp.MIN_TOUCH_TARGET)
        background = GradientDrawable().apply {
            setColor(palette.surfaceMuted)
            cornerRadius = dp(LajuTokens.SpacingDp.BUTTON_RADIUS).toFloat()
            setStroke(dp(1), palette.outlineStrong)
        }
        setOnClickListener { onClick() }
    }

    private fun badge(textValue: String, accentColor: Int): TextView = TextView(this).apply {
        text = textValue
        setTextSize(TypedValue.COMPLEX_UNIT_SP, LajuTokens.TextSizeSp.CAPTION)
        setTextColor(accentColor)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            setColor(palette.surfaceMuted)
            cornerRadius = dp(8).toFloat()
        }
    }

    private fun heading(textValue: String, sizeSp: Float): TextView = TextView(this).apply {
        text = textValue
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(palette.onSurface)
    }

    private fun metricText(textValue: String, sizeSp: Float, color: Int): TextView = TextView(this).apply {
        text = textValue
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        typeface = Typeface.DEFAULT_BOLD
        fontFeatureSettings = "tnum"
        setTextColor(color)
    }

    private fun label(textValue: String): TextView = TextView(this).apply {
        text = textValue
        setTextSize(TypedValue.COMPLEX_UNIT_SP, LajuTokens.TextSizeSp.LABEL)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(palette.onSurfaceMuted)
    }

    private fun body(textValue: String): TextView = TextView(this).apply {
        text = textValue
        setTextSize(TypedValue.COMPLEX_UNIT_SP, LajuTokens.TextSizeSp.BODY)
        setTextColor(palette.onSurface)
    }

    private fun muted(textValue: String): TextView = TextView(this).apply {
        text = textValue
        setTextSize(TypedValue.COMPLEX_UNIT_SP, LajuTokens.TextSizeSp.CAPTION)
        setTextColor(palette.onSurfaceMuted)
    }

    private fun spacer(dpHeight: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(dpHeight))
    }

    private fun resolvePalette(): LajuPalette {
        val nightFlags = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return if (nightFlags == Configuration.UI_MODE_NIGHT_YES) LajuTokens.Dark else LajuTokens.Light
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
}
