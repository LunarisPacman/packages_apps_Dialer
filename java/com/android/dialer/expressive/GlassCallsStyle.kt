/*
 * Copyright (C) 2026 Lunaris AOSP
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *      http://www.apache.org/licenses/LICENSE-2.0
 */
@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.android.dialer.expressive

import android.provider.CallLog.Calls
import android.text.format.DateUtils
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.dialer.R
import com.android.dialer.spam.CarrierCallIdentity

internal data class GlassMenuAction(val label: String, val selected: Boolean = false, val action: () -> Unit)

private data class GlassColors(
    val background: Color, val text: Color, val muted: Color, val fill: Color,
    val panel: Color, val edge: Color, val line: Color, val glow: Color
)

@Composable
private fun glassColors(): GlassColors = if (isSystemInDarkTheme()) {
    GlassColors(Color(0xFF000000), Color(0xFFF5F5F7), Color(0xFF9A9BA1),
        Color.White.copy(alpha = .08f), Color(0xFF26262A), Color.White.copy(alpha = .24f),
        Color.White.copy(alpha = .09f), Color(0xFF8291AA).copy(alpha = .17f))
} else {
    GlassColors(Color(0xFFF5F5F7), Color(0xFF0B0B0D), Color(0xFF55565C),
        Color.Black.copy(alpha = .06f), Color.White, Color.White.copy(alpha = .95f),
        Color.Black.copy(alpha = .09f), Color(0xFF96A5BE).copy(alpha = .26f))
}

@Composable
internal fun glassCallsBaseColor(): Color = glassColors().background

@Composable
internal fun glassFilterLabel(filter: RecentsFilter): String = when (filter) {
    RecentsFilter.ALL -> stringResource(R.string.glass_all)
    RecentsFilter.INCOMING -> stringResource(R.string.expressive_incoming)
    RecentsFilter.OUTGOING -> stringResource(R.string.expressive_outgoing)
    RecentsFilter.MISSED -> stringResource(R.string.expressive_missed)
    RecentsFilter.VOIP -> stringResource(R.string.expressive_filter_voip)
    RecentsFilter.RECORDED -> stringResource(R.string.expressive_filter_recorded)
    RecentsFilter.SIM1 -> stringResource(R.string.expressive_sim_number, 1)
    RecentsFilter.SIM2 -> stringResource(R.string.expressive_sim_number, 2)
}

@Composable
internal fun Modifier.glassCallsBackground(): Modifier {
    val colors = glassColors()
    return background(colors.background).drawBehind {
        drawRect(Brush.radialGradient(listOf(colors.glow, Color.Transparent),
            center = Offset(size.width, 0f), radius = size.width * 1.1f))
        drawRect(Brush.radialGradient(listOf(colors.glow, Color.Transparent),
            center = Offset(0f, size.height), radius = size.width * .85f))
    }
}

private fun Modifier.glassPanel(colors: GlassColors, radius: Int): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    return shadow(12.dp, shape).clip(shape)
        .background(Brush.verticalGradient(listOf(colors.panel.copy(alpha = .76f),
            colors.panel.copy(alpha = .52f))))
        .border(1.dp, Brush.verticalGradient(listOf(colors.edge, colors.line)), shape)
}

@Composable
internal fun GlassRecentsHeader(
    allSelected: Boolean, missedSelected: Boolean, onAll: () -> Unit, onMissed: () -> Unit,
    actions: List<GlassMenuAction>, activeLabel: String
) {
    val colors = glassColors()
    var menuOpen by remember { mutableStateOf(false) }
    val moreDescription = stringResource(R.string.glass_more_options)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)
        .glassPanel(colors, 32).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.expressive_recents), Modifier.padding(start = 4.dp).semantics { heading() },
                color = colors.text, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
            Box {
                Box(Modifier.size(44.dp).clip(CircleShape).background(colors.fill)
                    .clickable(role = Role.Button) { menuOpen = true }
                    .semantics { contentDescription = moreDescription }, contentAlignment = Alignment.Center) {
                    Text("•••", color = colors.text, fontSize = 16.sp)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    actions.forEach { item ->
                        DropdownMenuItem(text = { Text(item.label) }, onClick = {
                            menuOpen = false
                            item.action()
                        }, leadingIcon = if (item.selected) ({ Symbol(DialerSymbol.Check) }) else null)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().clip(CircleShape).background(colors.fill).padding(2.dp)) {
            GlassSegment(stringResource(R.string.expressive_all), allSelected, onAll, Modifier.weight(1f), colors)
            GlassSegment(stringResource(R.string.expressive_missed), missedSelected, onMissed, Modifier.weight(1f), colors)
        }
        if (!allSelected && !missedSelected) {
            Text(activeLabel, Modifier.padding(start = 8.dp), color = colors.muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun GlassSegment(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier,
    colors: GlassColors) {
    Box(modifier.height(44.dp).clip(CircleShape)
        .background(if (selected) colors.panel.copy(alpha = .92f) else Color.Transparent)
        .selectable(selected, role = Role.Tab, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = if (selected) colors.text else colors.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun GlassDialerDock(tab: Int, onRecents: () -> Unit, onContacts: () -> Unit,
    onKeypad: () -> Unit, onVoicemail: () -> Unit, onSearch: () -> Unit) {
    val colors = glassColors()
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 380
    val sidePadding = if (compact) 8.dp else 16.dp
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = sidePadding, end = sidePadding, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).glassPanel(colors, 32).padding(5.dp)) {
            GlassDockItem(DialerSymbol.History, stringResource(R.string.expressive_recents), tab == 0,
                onRecents, Modifier.weight(1f), colors)
            GlassDockItem(DialerSymbol.People, stringResource(R.string.expressive_contacts), tab == 3,
                onContacts, Modifier.weight(1f), colors)
            GlassDockItem(DialerSymbol.Keypad, stringResource(R.string.expressive_keypad), false,
                onKeypad, Modifier.weight(1f), colors)
            GlassDockItem(DialerSymbol.Voicemail, stringResource(R.string.expressive_voicemail), tab == 4,
                onVoicemail, Modifier.weight(1f), colors)
        }
        Box(Modifier.size(if (compact) 48.dp else 64.dp).glassPanel(colors, 32).clickable(role = Role.Button, onClick = onSearch),
            contentAlignment = Alignment.Center) {
            Symbol(DialerSymbol.Search, stringResource(R.string.expressive_search), Modifier.size(24.dp))
        }
    }
}

@Composable
private fun GlassDockItem(icon: DialerSymbol, label: String, selected: Boolean, onClick: () -> Unit,
    modifier: Modifier, colors: GlassColors) {
    Column(modifier.heightIn(min = 54.dp).clip(CircleShape)
        .background(if (selected) colors.fill else Color.Transparent)
        .selectable(selected, role = Role.Tab, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CompositionLocalProvider(LocalContentColor provides if (selected) colors.text else colors.muted) {
            Symbol(icon, modifier = Modifier.size(22.dp))
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GlassRecentRow(group: RecentCallGroup, expanded: Boolean, onExpand: () -> Unit,
    onActions: () -> Unit, onHistory: () -> Unit, onRecordings: () -> Unit, onCall: () -> Unit,
    onDelete: () -> Unit, onCallLongClick: (() -> Unit)?, selectionMode: Boolean, selected: Boolean,
    onToggleSelect: () -> Unit, modifier: Modifier = Modifier) {
    val colors = glassColors()
    val call = group.latest
    val name = call.displayName()
    val photo = rememberCallerPhoto(call.number, 128, name)
    val initials = if (call.number == name || name.isBlank()) "#" else
        name.trim().split(Regex("\\s+")).take(2).joinToString("") { it.take(1).uppercase() }
    val context = LocalContext.current
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 72.dp)
            .combinedClickable(onClick = if (selectionMode) onToggleSelect else onExpand,
                onLongClick = if (selectionMode) onToggleSelect else onActions),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(colors.fill), contentAlignment = Alignment.Center) {
                if (photo != null) Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Text(initials, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
            Column(Modifier.weight(1f).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val count = group.calls.size
                val type = call.typeLabel()
                val extra = listOfNotNull(
                    if (count > 1) stringResource(R.string.expressive_call_count, count) else null,
                    call.voipAppName ?: call.numberLabel
                ).joinToString(" · ").takeIf { it.isNotEmpty() }
                Text((if (call.type == Calls.OUTGOING_TYPE) "↗ " else "↙ ") + type +
                    (extra?.let { " · $it" } ?: ""), color = colors.muted, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (call.spamStatus == CarrierCallIdentity.SPAM_CONFIRMED ||
                    call.spamStatus == CarrierCallIdentity.SPAM_SUSPECTED ||
                    call.verificationStatus == CarrierCallIdentity.VERIFICATION_VERIFIED) {
                    val status = when (call.spamStatus) {
                        CarrierCallIdentity.SPAM_CONFIRMED -> R.string.expressive_confirmed_spam
                        CarrierCallIdentity.SPAM_SUSPECTED -> R.string.expressive_suspected_spam
                        else -> R.string.expressive_verified_caller
                    }
                    Text(stringResource(status), color = colors.muted, fontSize = 12.sp)
                }
            }
            Text(DateUtils.formatDateTime(context, call.date, DateUtils.FORMAT_SHOW_TIME),
                color = colors.muted, fontSize = 12.sp, maxLines = 1)
            if (selectionMode) {
                Checkbox(checked = selected, onCheckedChange = { onToggleSelect() })
            } else if (call.callable || call.voipPackage != null) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(colors.fill)
                    .combinedClickable(onClick = onCall, onLongClick = onCallLongClick),
                    contentAlignment = Alignment.Center) {
                    Symbol(DialerSymbol.Phone, stringResource(R.string.expressive_call_person, name), Modifier.size(20.dp))
                }
            }
        }
        if (expanded && !selectionMode) {
            Column(Modifier.padding(start = 58.dp, bottom = 8.dp)) {
                group.preview.forEach { entry ->
                    Text(entry.typeLabel() + " · " + DateUtils.formatDateTime(context, entry.date,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME),
                        color = colors.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onActions) { Text(stringResource(R.string.expressive_number_actions)) }
                    TextButton(onClick = onHistory) { Text(stringResource(R.string.expressive_full_history)) }
                }
                Row {
                    if (call.hasRecording || call.voipPackage != null) {
                        TextButton(onClick = onRecordings) { Text(stringResource(R.string.expressive_call_recordings)) }
                    }
                    TextButton(onClick = onDelete) { Text(stringResource(R.string.expressive_delete)) }
                }
            }
        }
        HorizontalDivider(Modifier.padding(start = 58.dp), color = colors.line)
    }
}
