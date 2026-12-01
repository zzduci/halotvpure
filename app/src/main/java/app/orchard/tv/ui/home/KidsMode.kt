package app.orchard.tv.ui.home

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.key
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.orchard.tv.R
import app.orchard.tv.apps.AppEntry
import app.orchard.tv.guard.HomeGuardService
import app.orchard.tv.guard.KidsWatch
import app.orchard.tv.settings.KidsLock
import app.orchard.tv.ui.components.applySettingsFrost
import app.orchard.tv.settings.KidsTime
import app.orchard.tv.settings.Restricted
import app.orchard.tv.settings.RestrictedKind
import app.orchard.tv.settings.FamilyDesktop
import app.orchard.tv.ui.components.HaloSettingsMaterial
import app.orchard.tv.ui.components.Pressable
import app.orchard.tv.ui.components.consumeTaps
import app.orchard.tv.ui.components.smoothBackground
import app.orchard.tv.ui.theme.Glyph
import app.orchard.tv.ui.theme.GlyphIcon
import app.orchard.tv.ui.theme.Motion
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.Type
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

/** Minutes a day the TV offers; 0 is no limit. The phone page sets any. */
private val DAY_MINUTES = listOf(0, 30, 60, 90)
/** Where the window ends, in minutes of the day; 0 is all day. */
private val END_MINUTES = listOf(0, 20 * 60, 21 * 60)
private val BREAKS = listOf(0, 10, 20, 30)

/** The TV's few values, and the one set on the phone page after them when it is none of them. */
private fun withCustom(presets: List<Int>, current: Int) = if (current in presets) presets else presets + current

/** "1 h 30 min", "45 min", in the interface's language. */
@Composable
fun durationText(ms: Long): String {
    val minutes = ((ms + 30_000L) / 60_000L).toInt().coerceAtLeast(0)
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> stringResource(R.string.kids_m, m)
        m == 0 -> stringResource(R.string.kids_h, h)
        else -> stringResource(R.string.kids_hm, h, m)
    }
}

private fun clockText(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime().let { "%d:%02d".format(it.hour, it.minute) }

/**
 * Setting up Kids and Elders mode, reached from Personalize behind the PIN: who it is for, the
 * tiles it shows (on the right, in the order picked) and, for children, the time limits. Each
 * choice is kept at once; "Start" goes into the mode.
 */
@Composable
internal fun KidsSetupSheet(
    mode: RestrictedKind?,
    candidates: List<AppEntry>,
    onStart: (RestrictedKind) -> Unit,
    onStartup: (RestrictedKind, Boolean) -> Unit,
    onDismiss: (RestrictedKind) -> Unit,
) {
    var shown by remember { mutableStateOf(mode ?: RestrictedKind.Kids) }
    if (mode != null && mode != shown) shown = mode
    val visible = mode != null
    val dismiss = { onDismiss(shown) }
    BackHandler(enabled = visible, onBack = dismiss)
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(160, easing = Motion.EaseOut)),
        exit = fadeOut(tween(130, easing = Motion.EaseOut)),
        modifier = Modifier.fillMaxSize(),
    ) {
        key(shown) {
            var selectedApps by remember { mutableStateOf(Restricted.allowedFor(shown)) }
            val allowed = if (Restricted.kind == shown) Restricted.allowed else selectedApps
            Box(Modifier.fillMaxSize().consumeTaps()) {
                Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 23.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GlyphIcon(if (shown == RestrictedKind.Kids) Glyph.Kids else Glyph.Elders,
                            Color(HaloSettingsMaterial.accent), 25.dp)
                        BasicText(stringResource(if (shown == RestrictedKind.Kids) R.string.settings_children else R.string.settings_elders),
                            style = Type.LargeTitle)
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        SetupSettings(shown, allowed.isNotEmpty(), candidates.isNotEmpty(), { onStart(shown) },
                            { onStartup(shown, it) }, dismiss, Modifier.weight(1.26f).fillMaxHeight())
                        val desktopLocked = shown == RestrictedKind.Elders && Restricted.desktop.locked
                        AllowedApps(candidates, allowed, desktopLocked, { key ->
                            val next = if (key in allowed) allowed - key else allowed + key
                            Restricted.chooseAllowedFor(shown, next)
                            selectedApps = next
                        }, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupSettings(
    kind: RestrictedKind,
    appsSelected: Boolean,
    hasApps: Boolean,
    onStart: () -> Unit,
    onStartup: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    var note by remember { mutableStateOf<String?>(null) }
    val kids = kind == RestrictedKind.Kids
    var block by remember { mutableStateOf(Restricted.blockOthersFor(kind)) }
    val rules = Restricted.rules
    val guard = HomeGuardService.isRunning
    val context = LocalContext.current
    Column(modifier.verticalScroll(rememberScrollState())) {
        val hint = if (kids) R.string.kids_kind_kids_hint else R.string.kids_kind_elders_hint
        BasicText(stringResource(hint), style = Type.Callout, modifier = Modifier.padding(start = 6.dp, bottom = 12.dp))
        Column(Modifier.fillMaxWidth().smoothBackground(Color(HaloSettingsMaterial.surface), 14.dp)) {
            val desktop = Restricted.desktop
            if (!kids) SetupRow(R.string.elder_lock_desktop, stringResource(R.string.elder_lock_hint), { note = it }, first = true) {
                SmallChip(stringResource(R.string.st_off), !desktop.locked) { Restricted.chooseDesktop(desktop.copy(locked = false)) }
                SmallChip(stringResource(R.string.st_on), desktop.locked) { Restricted.chooseDesktop(desktop.copy(locked = true)) }
            }
            if (kids || !desktop.locked) {
                SetupRow(if (kids) R.string.kids_dock_count else R.string.family_dock_columns, null, { note = it }, first = kids) {
                    FamilyDesktop.COLUMNS.forEach { count ->
                        SmallChip(count.toString(), desktop.columns(!kids) == count) {
                            Restricted.chooseDesktop(desktop.withColumns(!kids, count))
                        }
                    }
                }
                if (!kids) SetupRow(R.string.elder_wallpaper, null, { note = it }) {
                    SmallChip(stringResource(R.string.elder_follow_app), desktop.followApp) {
                        Restricted.chooseDesktop(desktop.copy(followApp = true))
                    }
                    SmallChip(stringResource(R.string.elder_main_wallpaper), !desktop.followApp) {
                        Restricted.chooseDesktop(desktop.copy(followApp = false))
                    }
                }
            }
            if (kids) SetupRow(R.string.kids_block, stringResource(if (guard) R.string.kids_block_hint else R.string.kids_block_no_guard), { note = it }, first = true) {
                SmallChip(stringResource(R.string.kids_block_on), block, first) {
                    Restricted.chooseBlockOthers(true, kind)
                    block = true
                }
                SmallChip(stringResource(R.string.kids_block_off), !block) {
                    Restricted.chooseBlockOthers(false, kind)
                    block = false
                }
            }
            val minutesHint = stringResource(R.string.kids_minutes_hint)
            if (kids) SetupRow(R.string.kids_weekday, minutesHint, { note = it }) {
                DAY_MINUTES.forEach { m ->
                    SmallChip(if (m == 0) stringResource(R.string.kids_no_limit) else m.toString(), rules.weekdayMinutes == m) {
                        Restricted.chooseRules(rules.copy(weekdayMinutes = m)); KidsWatch.poke()
                    }
                }
                SmallChip(stringResource(R.string.halo_kids_custom), rules.weekdayMinutes !in DAY_MINUTES) {
                    customKidsTime(context, context.getString(R.string.kids_weekday), rules.weekdayMinutes, false) { value -> val next = rules.copy(weekdayMinutes = value); Restricted.chooseRules(next); KidsWatch.poke() }
                }
            }
            if (kids) SetupRow(R.string.kids_weekend, minutesHint, { note = it }) {
                DAY_MINUTES.forEach { m ->
                    SmallChip(if (m == 0) stringResource(R.string.kids_no_limit) else m.toString(), rules.weekendMinutes == m) {
                        Restricted.chooseRules(rules.copy(weekendMinutes = m)); KidsWatch.poke()
                    }
                }
                SmallChip(stringResource(R.string.halo_kids_custom), rules.weekendMinutes !in DAY_MINUTES) {
                    customKidsTime(context, context.getString(R.string.kids_weekend), rules.weekendMinutes, false) { value -> val next = rules.copy(weekendMinutes = value); Restricted.chooseRules(next); KidsWatch.poke() }
                }
            }
            if (kids) SetupRow(R.string.kids_latest, stringResource(R.string.kids_latest_hint, KidsTime.clock(rules.startMinute)), { note = it }) {
                // An end before the start the phone page set leaves the window all day.
                END_MINUTES.forEach { m ->
                    SmallChip(if (m == 0) stringResource(R.string.kids_no_limit) else KidsTime.clock(m), rules.endMinute == m) {
                        val next = rules.copy(endMinute = m)
                        Restricted.chooseRules(if (next.valid) next else next.copy(startMinute = KidsTime.DEFAULT_START)); KidsWatch.poke()
                    }
                }
                SmallChip(stringResource(R.string.halo_kids_custom), rules.endMinute !in END_MINUTES) {
                    customKidsTime(context, context.getString(R.string.kids_latest), rules.endMinute, true) { value -> val next = rules.copy(endMinute = value); Restricted.chooseRules(if (next.valid) next else next.copy(startMinute = KidsTime.DEFAULT_START.coerceAtMost(value - 1))); KidsWatch.poke() }
                }
            }
            val intervalLabel = when {
                !kids -> R.string.elder_reminder
                rules.breakRequiresQuiz -> R.string.quiz_interval
                else -> R.string.family_session_minutes
            }
            if (kids) SetupRow(R.string.family_session_action, null, { note = it }) {
                SmallChip(stringResource(R.string.family_session_quiz), rules.breakRequiresQuiz) {
                    quizRenewalPicker(context, Restricted.rules.quizDailyLimit) { limit ->
                        Restricted.chooseRules(Restricted.rules.copy(breakRequiresQuiz = true, quizDailyLimit = limit))
                        KidsWatch.poke()
                    }.applySettingsFrost()
                }
                SmallChip(stringResource(R.string.family_session_rest), !rules.breakRequiresQuiz) {
                    Restricted.chooseRules(Restricted.rules.copy(breakRequiresQuiz = false))
                    KidsWatch.poke()
                }
            }
            if (kids && rules.breakRequiresQuiz) SetupRow(R.string.quiz_daily_limit, null, { note = it }) {
                SmallChip(quizRenewalLabel(context, rules.quizDailyLimit) + "  ›", false) {
                    quizRenewalPicker(context, Restricted.rules.quizDailyLimit) { limit ->
                        Restricted.chooseRules(Restricted.rules.copy(quizDailyLimit = limit))
                        KidsWatch.poke()
                    }.applySettingsFrost()
                }
            }
            SetupRow(intervalLabel, null, { note = it }, wideLabel = intervalLabel == R.string.quiz_interval) {
                val currentInterval = if (kids) rules.breakEvery else Restricted.elderReminderMinutes
                BREAKS.forEachIndexed { index, m ->
                    SmallChip(if (m == 0) stringResource(R.string.st_off) else m.toString(), currentInterval == m, first.takeIf { !kids && index == 0 }) {
                        if (kids) Restricted.chooseRules(rules.copy(breakEvery = m)) else Restricted.chooseElderReminder(m)
                        KidsWatch.poke()
                    }
                }
                SmallChip(stringResource(R.string.halo_kids_custom), currentInterval !in BREAKS) {
                    customKidsTime(context, context.getString(intervalLabel), currentInterval, false) { value ->
                        if (kids) Restricted.chooseRules(rules.copy(breakEvery = value)) else Restricted.chooseElderReminder(value)
                        KidsWatch.poke()
                    }
                }
            }
            if (kids && !rules.breakRequiresQuiz) SetupRow(R.string.family_rest_minutes, null, { note = it }) {
                val restChoices = listOf(0, 5, 10, 15, 30)
                for (minutes in restChoices) {
                    SmallChip(if (minutes == 0) stringResource(R.string.st_off) else minutes.toString(), rules.breakMinutes == minutes) {
                        Restricted.chooseRules(Restricted.rules.copy(breakMinutes = minutes))
                        KidsWatch.poke()
                    }
                }
                SmallChip(stringResource(R.string.halo_kids_custom), rules.breakMinutes !in restChoices) {
                    customKidsTime(context, context.getString(R.string.family_rest_minutes), rules.breakMinutes, false, maxMinutes = 120) { minutes ->
                        Restricted.chooseRules(Restricted.rules.copy(breakMinutes = minutes))
                        KidsWatch.poke()
                    }
                }
            }
            if (kids && rules.breakRequiresQuiz) SetupRow(R.string.quiz_reward_max, null, { note = it }, wideLabel = true) {
                listOf(5, 10, 20).forEach { m -> SmallChip(m.toString(), Restricted.quizRewardMax == m) { Restricted.chooseQuizRewardMax(m) } }
                SmallChip(stringResource(R.string.halo_kids_custom), Restricted.quizRewardMax !in listOf(5, 10, 20)) {
                    customKidsTime(context, context.getString(R.string.quiz_reward_max), Restricted.quizRewardMax, false, maxMinutes = 120) { Restricted.chooseQuizRewardMax(it) }
                }
            }
            if (kids && rules.breakRequiresQuiz) {
                SetupRow(R.string.quiz_stage, null, { note = it }) {
                    SmallChip(stringResource(QuizOptions.stageLabel(Restricted.quizStage)) + "  ›", false) {
                        quizOptionPicker(context, R.string.quiz_stage, QuizOptions.stages, Restricted.quizStage,
                            Restricted::chooseQuizStage).applySettingsFrost()
                    }
                }
                SetupRow(R.string.quiz_subject, null, { note = it }) {
                    SmallChip(stringResource(QuizOptions.subjectLabel(Restricted.quizSubject)) + "  ›", false) {
                        quizOptionPicker(context, R.string.quiz_subject, QuizOptions.subjects, Restricted.quizSubject,
                            Restricted::chooseQuizSubject).applySettingsFrost()
                    }
                }
                BasicText(stringResource(R.string.parent_quiz_hint), modifier = Modifier.padding(8.dp),
                    style = Type.Caption.copy(color = Palette.SecondaryLabel))
            }
        }
        Box(Modifier.height(38.dp).padding(start = 16.dp, top = 7.dp)) {
            note?.let { BasicText(it, style = Type.Caption.copy(color = Palette.TertiaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        val start = stringResource(if (kids) R.string.kids_start_kids else R.string.kids_start_elders)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ModeAction(start, Modifier.weight(1f)) { if (appsSelected) onStart() }
            if (!appsSelected) {
                BasicText(
                    stringResource(if (hasApps) R.string.kids_pick_first else R.string.kids_loading),
                    modifier = Modifier.weight(1f), style = Type.Caption.copy(color = Palette.Orange), maxLines = 2,
                )
            } else if (Restricted.enabled && Restricted.kind == kind) {
                ModeAction(stringResource(R.string.kids_turn_off), Modifier.weight(1f)) { Restricted.chooseEnabled(false); KidsWatch.poke() }
            }
            val auto = Restricted.startupKind == kind
            ModeAction(stringResource(R.string.family_startup), Modifier.weight(1.2f), checked = auto) {
                if (!auto && !appsSelected) note = context.getString(R.string.kids_pick_first)
                else onStartup(!auto)
            }
        }
        ModeAction(stringResource(android.R.string.cancel), Modifier.padding(top = 10.dp), onClick = onDismiss)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ModeAction(label: String, modifier: Modifier, checked: Boolean? = null, onClick: () -> Unit) {
    Pressable(onClick = onClick, modifier = modifier, focusedScale = 1f, animateScale = false,
        label = checked?.let { label + " · " + stringResource(if (it) R.string.st_on else R.string.st_off) }) { state ->
        val ink = Color(HaloSettingsMaterial.light)
        val shape = RoundedCornerShape(11.dp)
        Row(Modifier.fillMaxWidth().background(Color(if (state.focused) HaloSettingsMaterial.focus else HaloSettingsMaterial.chip), shape)
            .border(if (state.focused) 2.dp else 1.dp, Color(if (state.focused) HaloSettingsMaterial.accent else HaloSettingsMaterial.divider), shape)
            .heightIn(min = 40.dp).padding(8.dp), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) {
            if (checked != null) {
                Box(Modifier.size(14.dp).border(1.dp, ink, RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                    if (checked) GlyphIcon(Glyph.Check, ink, 12.dp)
                }
                Spacer(Modifier.width(4.dp))
            }
            BasicText(label, style = Type.Callout.copy(color = ink, textAlign = TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A setting's row: its name, then its chips. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetupRow(
    label: Int, hint: String?, note: (String?) -> Unit, first: Boolean = false,
    wideLabel: Boolean = false, chips: @Composable () -> Unit,
) {
    if (!first) Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(1.dp).background(Palette.Hairline))
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
            .onFocusChanged { if (it.hasFocus) note(hint) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(stringResource(label), style = Type.Body, modifier = Modifier.fillMaxWidth(if (wideLabel) 0.41f else 0.31f).padding(end = 7.dp),
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        FlowRow(Modifier.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) { chips() }
    }
}

@Composable
private fun SmallChip(label: String, on: Boolean, focusRequester: FocusRequester? = null, onClick: () -> Unit) {
    Pressable(onClick = onClick, focusRequester = focusRequester, focusedScale = 1f, animateScale = false) { state ->
        val bg = Color(if (state.focused) HaloSettingsMaterial.focus else if (on) HaloSettingsMaterial.selected else HaloSettingsMaterial.chip)
        val fg = Color(HaloSettingsMaterial.light)
        val shape = RoundedCornerShape(50)
        Row(
            Modifier.background(bg, shape).then(if (state.focused) Modifier.border(2.dp, Color(HaloSettingsMaterial.accent), shape) else Modifier)
                .height(33.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (on) GlyphIcon(Glyph.Check, fg, 12.dp)
            BasicText(label, style = Type.Callout.copy(color = fg), maxLines = 1)
        }
    }
}

@Composable
private fun WideButton(label: String, glyph: Glyph?, focusRequester: FocusRequester? = null, onClick: () -> Unit) {
    Pressable(onClick = onClick, focusRequester = focusRequester, focusedScale = 1.05f) { state ->
        val bg by animateColorAsState(if (state.focused) Palette.Focus else Palette.FillStrong, tween(140, easing = Motion.EaseOut), label = "kids-button")
        val fg = if (state.focused) Palette.OnFocus else Palette.Label
        Row(
            Modifier.smoothBackground({ bg }, 14.dp).height(48.dp).padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (glyph != null) GlyphIcon(glyph, fg, 18.dp)
            BasicText(label, style = Type.Headline.copy(color = fg), maxLines = 1)
        }
    }
}

/** Every tile the mode can show; picking one puts it at the end of the mode's Home. */
@Composable
private fun AllowedApps(candidates: List<AppEntry>, allowed: List<String>, locked: Boolean, toggle: (String) -> Unit, modifier: Modifier) {
    Column(modifier.smoothBackground(Color(HaloSettingsMaterial.surface), 14.dp).padding(12.dp)) {
        BasicText(stringResource(R.string.kids_apps, allowed.size), style = Type.Headline)
        // An input picked lets the others through too: one player plays them all (TCL com.tcl.tv,
        // Xiaomi's tvplayer), and which input it shows is not reliably readable (TCL's
        // global tvInputId went empty on an input with no signal, MT5879).
        val inputPicked = candidates.any { it.source != null && it.key in allowed }
        BasicText(
            stringResource(if (inputPicked) R.string.kids_sources_note else R.string.kids_apps_hint),
            style = Type.Caption.copy(color = if (inputPicked) Palette.Orange else Palette.SecondaryLabel),
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
        )
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                // Room for the focused tile's scale.
                .padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            candidates.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                    row.forEach { app ->
                        val index = allowed.indexOf(app.key)
                        Pressable(onClick = { if (!locked) toggle(app.key) }, modifier = Modifier.weight(1f), focusedScale = 1.02f) { state ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box {
                                    MiniTile(app, state.focused, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                                    if (index >= 0) {
                                        // The place it takes on the mode's Home.
                                        Box(
                                            Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).clip(CircleShape).background(Palette.Green),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            BasicText("${index + 1}", style = Type.Caption.copy(color = Color.White, textAlign = TextAlign.Center))
                                        }
                                    } else {
                                        Box(Modifier.matchParentSize().clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.35f)))
                                    }
                                }
                                Spacer(Modifier.height(5.dp))
                                BasicText(
                                    app.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = Type.Caption.copy(color = if (state.focused || index >= 0) Palette.Label else Palette.SecondaryLabel),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * Over Home while Kids mode is locked: the day's time used, a break, or the hours the TV may be
 * watched. Nothing behind it can be reached; a parent's PIN gives more time or leaves the mode.
 * Home Guard (or KidsWatch) keeps every app away meanwhile.
 */
@Composable
fun KidsLockScreen(lock: KidsLock?, pinOpen: Boolean, onParent: (onRight: () -> Unit) -> Unit, onLeave: () -> Unit) {
    var shown by remember { mutableStateOf(lock) }
    if (lock != null) shown = lock
    var granting by remember(lock != null) { mutableStateOf(false) }
    BackHandler(enabled = lock != null && !pinOpen) {}
    AnimatedVisibility(
        visible = lock != null,
        enter = fadeIn(tween(300, easing = Motion.EaseOut)),
        exit = fadeOut(tween(220, easing = Motion.EaseOut)),
        modifier = Modifier.fillMaxSize(),
    ) {
        val current = shown ?: return@AnimatedVisibility
        if (current is KidsLock.Break && current.untilMs == Long.MAX_VALUE && !granting) {
            val askParent by rememberUpdatedState(onParent)
            AndroidView(
                factory = { context ->
                    QuizPanel(context, onPassed = { reward ->
                        Restricted.completeQuiz(reward)
                        KidsWatch.poke()
                    }, onParent = {
                        setInteractionEnabled(false)
                        askParent { granting = true }
                    })
                },
                update = { it.setInteractionEnabled(!pinOpen) },
                modifier = Modifier.fillMaxSize().focusProperties { canFocus = !pinOpen }.consumeTaps(),
            )
            return@AnimatedVisibility
        }
        val first = remember { FocusRequester() }
        LaunchedEffect(granting, pinOpen) {
            if (pinOpen) return@LaunchedEffect
            withFrameNanos { }
            runCatching { first.requestFocus() }
        }
        // A break counts down by the second.
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        if (current is KidsLock.Break && current.untilMs != Long.MAX_VALUE) LaunchedEffect(current) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1_000)
            }
        }
        // Dark enough that the tiles under it do not read through the buttons.
        Box(Modifier.fillMaxSize().consumeTaps().background(Color.Black), contentAlignment = Alignment.Center) {
            app.orchard.tv.wallpaper.Wallpapers.frosted?.let { blurred ->
                androidx.compose.foundation.Image(
                    bitmap = blurred, contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.94f)))
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 620.dp)) {
                GlyphIcon(if (current is KidsLock.Break) Glyph.Sun else Glyph.Moon, Palette.Label, 44.dp)
                Spacer(Modifier.height(18.dp))
                val (title, sub) = when (current) {
                    KidsLock.DayUsed -> {
                        val used = stringResource(R.string.kids_lock_day_sub, durationText(Restricted.usage.usedMs))
                        val cap = Restricted.rules.quizLimitSpent(Restricted.usage.quizRenewalsUsed)
                        stringResource(R.string.kids_lock_day) to
                            if (cap) "$used\n${stringResource(R.string.quiz_daily_limit_used)}" else used
                    }
                    KidsLock.QuizLimit -> stringResource(R.string.quiz_daily_limit_used) to
                        stringResource(R.string.quiz_daily_limit_parent)
                    KidsLock.Late -> stringResource(R.string.kids_lock_late) to
                        stringResource(R.string.kids_lock_late_sub, KidsTime.clock(Restricted.rules.startMinute), KidsTime.clock(Restricted.rules.endMinute))
                    is KidsLock.Break -> {
                        val left = current.remainingSeconds(now)
                        val message = if (left == null) stringResource(R.string.quiz_parent_allowance_hint)
                            else stringResource(R.string.kids_lock_break_sub, "%d:%02d".format(left / 60, left % 60))
                        stringResource(R.string.kids_lock_break) to message
                    }
                }
                BasicText(title, style = Type.LargeTitle.copy(textAlign = TextAlign.Center))
                Spacer(Modifier.height(8.dp))
                BasicText(sub, style = Type.Body.copy(color = Palette.SecondaryLabel, textAlign = TextAlign.Center))
                Spacer(Modifier.height(30.dp))
                if (!granting) {
                    WideButton(stringResource(R.string.kids_parent), Glyph.Shield, focusRequester = first) {
                        onParent { granting = true }
                    }
                } else {
                    BasicText(stringResource(R.string.kids_grant_title), style = Type.Headline)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WideButton(stringResource(R.string.kids_grant, 15), null, focusRequester = first) { Restricted.allow(15); KidsWatch.poke() }
                        WideButton(stringResource(R.string.kids_grant, 30), null) { Restricted.allow(30); KidsWatch.poke() }
                        WideButton(stringResource(R.string.kids_grant, 60), null) { Restricted.allow(60); KidsWatch.poke() }
                        WideButton(stringResource(R.string.kids_grant_day), null) { Restricted.allow(null); KidsWatch.poke() }
                    }
                    Spacer(Modifier.height(10.dp))
                    WideButton(stringResource(if (Restricted.kind == RestrictedKind.Kids) R.string.cc_kids_leave else R.string.cc_elders_leave), null) { onLeave() }
                }
            }
        }
    }
}

/** Control Center's line about the day: time left, a parent's allowance, or no limit. */
@Composable
fun kidsTimeLine(): String? {
    if (!Restricted.active || Restricted.kind == RestrictedKind.Elders) return null
    val now = System.currentTimeMillis()
    val usage = Restricted.usage
    if (usage.allowUntil > now) return stringResource(R.string.cc_kids_allowed_until, clockText(usage.allowUntil))
    val limit = Restricted.limitToday(now)
    if (limit == 0) return stringResource(R.string.cc_kids_no_limit, durationText(usage.usedMs))
    return stringResource(R.string.cc_kids_left, durationText((limit * 60_000L - usage.usedMs).coerceAtLeast(0)))
}
