package app.orchard.tv.island

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.orchard.tv.ui.components.RemoteDialog
import androidx.compose.ui.window.DialogProperties
import app.orchard.tv.R
import app.orchard.tv.apps.AppEntry
import app.orchard.tv.system.SystemProbe
import app.orchard.tv.ui.components.Pressable
import app.orchard.tv.ui.components.HaloSettingsMaterial
import app.orchard.tv.ui.components.settingsFrost
import app.orchard.tv.ui.theme.Glyph
import app.orchard.tv.ui.theme.GlyphIcon
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.Type
import app.orchard.tv.ui.wallpaper.LocalSettingsSidebarFocus

@Composable
internal fun IslandSettings(
    preferences: IslandPreferences,
    apps: List<AppEntry>,
    master: FocusRequester,
    verifySystemAccess: (() -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val options = preferences.options
    val sourceButton = remember { FocusRequester() }
    val candidates = remember(apps, context.packageName) {
        apps.asSequence()
            .filter { it.source == null && it.folder == null && it.shortcut == null && it.packageName != context.packageName }
            .distinctBy { it.packageName }.sortedBy { it.label.lowercase() }.toList()
    }
    var choosing by remember { mutableStateOf(false) }
    var choosingPosition by remember { mutableStateOf(false) }
    val positionButton = remember { FocusRequester() }
    var returnToPosition by remember { mutableStateOf(false) }
    var returnToSource by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(islandNotificationAccess(context)) }
    var couldNotOpen by remember { mutableStateOf(false) }
    val focused = LocalWindowInfo.current.isWindowFocused
    if (options.enabled && options.music) {
        DisposableEffect(context) {
            val remove = observeIslandAccess(context) { allowed = islandNotificationAccess(context) }
            allowed = islandNotificationAccess(context)
            onDispose { remove() }
        }
        LaunchedEffect(focused) { if (focused) allowed = islandNotificationAccess(context) }
    }

    if (choosing) {
        CompositionLocalProvider(LocalSettingsSidebarFocus provides null) {
            IslandAppPicker(candidates, options.musicPackages, onClose = { choosing = false; returnToSource = true }) { pkg ->
                preferences.change { options ->
                    val selected = options.musicPackages
                    options.copy(musicPackages = if (pkg in selected) selected - pkg else selected + pkg)
                }
            }
        }
    }

    if (choosingPosition) {
        CompositionLocalProvider(LocalSettingsSidebarFocus provides null) {
            IslandPositionPicker(options.position, onClose = { choosingPosition = false; returnToPosition = true }) { position ->
                preferences.change { it.copy(position = position) }
            }
        }
    }

    LaunchedEffect(returnToPosition) {
        if (returnToPosition) {
            withFrameNanos { }
            runCatching { positionButton.requestFocus() }
            returnToPosition = false
        }
    }

    LaunchedEffect(returnToSource) {
        if (returnToSource) {
            withFrameNanos { }
            runCatching { sourceButton.requestFocus() }
            returnToSource = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        IslandOption(R.string.island_enabled, options.enabled, master) { enabled -> preferences.change { it.copy(enabled = enabled) } }
        BasicText(
            stringResource(R.string.island_cost) + "\n" + stringResource(R.string.island_playback_hint),
            style = Type.Caption.copy(color = Palette.SecondaryLabel),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
        )
        if (options.enabled) {
            IslandOption(R.string.island_music, options.music) { enabled -> preferences.change { it.copy(music = enabled) } }
            if (options.music) {
                val selected = candidates.filter { it.packageName in options.musicPackages }
                val sourceLabel = when (selected.size) {
                    0 -> stringResource(R.string.island_no_source)
                    1 -> selected.single().label
                    else -> stringResource(R.string.island_sources_selected, selected.size)
                }
                IslandSettingRow(stringResource(R.string.island_source), sourceLabel,
                    sourceButton, arrow = true, onClick = { choosing = true })
                IslandSettingRow(
                    stringResource(R.string.island_access),
                    stringResource(if (allowed) R.string.island_access_on else R.string.island_access_off),
                    arrow = true,
                ) {
                    verifySystemAccess {
                        couldNotOpen = !runCatching {
                            val intent = SystemProbe.revivalSettingsIntent(context) ?: return@runCatching false
                            context.startActivity(intent)
                            true
                        }.getOrDefault(false)
                    }
                }
                BasicText(stringResource(if (couldNotOpen) R.string.island_access_manual else R.string.island_access_hint) +
                    "\n" + stringResource(R.string.island_media_hint),
                    style = Type.Caption.copy(color = Palette.SecondaryLabel),
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
            }
            IslandSettingRow(
                stringResource(R.string.island_position), stringResource(options.position.label), positionButton,
                arrow = true, onClick = { choosingPosition = true },
            )
            IslandOption(R.string.island_transfers, options.transfers) { enabled -> preferences.change { it.copy(transfers = enabled) } }
            IslandOption(R.string.island_updates, options.updates) { enabled -> preferences.change { it.copy(updates = enabled) } }
        }
    }
}

@Composable
private fun IslandOption(label: Int, current: Boolean, requester: FocusRequester? = null, choose: (Boolean) -> Unit) {
    IslandSettingRow(stringResource(label), stringResource(if (current) R.string.st_on else R.string.st_off), requester) {
        choose(!current)
    }
}

@Composable
private fun IslandPositionPicker(current: IslandPosition, onClose: () -> Unit, onChoose: (IslandPosition) -> Unit) {
    val first = remember { FocusRequester() }
    RemoteDialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.widthIn(max = 360.dp).fillMaxWidth().settingsFrost(22.dp).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            BasicText(stringResource(R.string.island_position), style = Type.Title.copy(fontWeight = FontWeight.SemiBold))
            IslandPosition.entries.forEach { position ->
                IslandSettingRow(
                    stringResource(position.label), requester = if (position == current) first else null, check = position == current,
                ) { onChoose(position); onClose() }
            }
        }
        LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
    }
}

@Composable
private fun IslandAppPicker(apps: List<AppEntry>, selected: Set<String>, onClose: () -> Unit, onToggle: (String) -> Unit) {
    val first = remember { FocusRequester() }
    val done = remember { FocusRequester() }
    val initialApp = remember(apps) { apps.indexOfFirst { it.packageName in selected }.coerceAtLeast(0) }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = initialApp)
    RemoteDialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth()
                .settingsFrost(22.dp).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BasicText(stringResource(R.string.island_source), style = Type.Title.copy(fontWeight = FontWeight.SemiBold))
            BasicText(stringResource(if (apps.isEmpty()) R.string.island_empty_sources else R.string.island_sources_hint),
                style = Type.Caption.copy(color = Palette.SecondaryLabel))
            LazyColumn(state = list, modifier = Modifier.heightIn(max = 288.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                itemsIndexed(apps, key = { _, app -> app.packageName }) { index, app ->
                    val checked = app.packageName in selected
                    IslandSettingRow(app.label, requester = if (index == initialApp) first else null,
                        check = checked, modifier = Modifier.semantics {
                            role = Role.Checkbox
                            toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
                        }.focusProperties { right = done }) {
                        onToggle(app.packageName)
                    }
                }
            }
            IslandSettingRow(stringResource(R.string.island_sources_done), requester = done, onClick = onClose)
        }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            if (!runCatching { first.requestFocus() }.getOrDefault(false)) runCatching { done.requestFocus() }
        }
    }
}

@Composable
private fun IslandSettingRow(
    title: String,
    value: String? = null,
    requester: FocusRequester? = null,
    arrow: Boolean = false,
    check: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val sidebar = LocalSettingsSidebarFocus.current
    Pressable(onClick, modifier.fillMaxWidth().focusProperties {
        if (sidebar != null) left = sidebar
    }, focusRequester = requester, focusedScale = 1f) { state ->
        val fg = Color(HaloSettingsMaterial.light)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 42.dp)
                .background(Color(if (state.focused) HaloSettingsMaterial.focus else HaloSettingsMaterial.chip), shape)
                .then(if (state.focused) Modifier.border(2.dp, Color(HaloSettingsMaterial.accent), shape) else Modifier)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicText(title, Modifier.weight(1f), style = Type.Body.copy(color = fg), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (value != null) BasicText(value, Modifier.widthIn(max = 210.dp),
                style = Type.Caption.copy(color = fg), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (arrow || check) GlyphIcon(if (arrow) Glyph.ChevronRight else Glyph.Check, fg, 14.dp)
        }
    }
}
