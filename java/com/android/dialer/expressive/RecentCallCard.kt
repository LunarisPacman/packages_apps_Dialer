/*
 * Copyright (C) 2024-2026 Lunaris AOSP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License
 */

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package com.android.dialer.expressive

import android.provider.CallLog.Calls
import android.text.format.DateUtils
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.dialer.R
import com.android.dialer.spam.CarrierCallIdentity
import com.android.dialer.voip.VoipContacts
import kotlin.math.abs

@Composable
internal fun RecentCallCard(
    group: RecentCallGroup, expanded: Boolean, onExpand: () -> Unit,
    onActions: () -> Unit, onHistory: () -> Unit, onRecordings: () -> Unit, onCall: () -> Unit,
    onRequestDelete: () -> Unit, onDelete: ((Boolean) -> Unit) -> Unit,
    onWhatsAppCall: (RecentCall, Boolean) -> Unit = { _, _ -> },
    onWhatsAppMessage: (RecentCall) -> Unit = {},
    onCallLongClick: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    modifier: Modifier = Modifier,
    first: Boolean = true,
    last: Boolean = true,
    glassStyle: Boolean = false
) {
    if (glassStyle) {
        GlassRecentRow(group, expanded, onExpand, onActions, onHistory, onRecordings, onCall,
            onRequestDelete, onCallLongClick, selectionMode, selected, onToggleSelect, modifier)
        return
    }
    val call = group.latest
    val name = call.displayName()
    val shape = rememberAnimatedGroupedShape(first, last, expanded && !selectionMode)
    val cardColor by animateColorAsState(
        when {
            selectionMode && selected -> MaterialTheme.colorScheme.primaryContainer
            expanded && !selectionMode -> MaterialTheme.colorScheme.surfaceContainerHigh
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        MaterialTheme.motionScheme.fastEffectsSpec(), label = "recent call background"
    )
    val swipe = rememberSpringSwipeState()
    var deleting by remember { mutableStateOf(false) }
    val currentCall by rememberUpdatedState(onCall)
    val currentDelete by rememberUpdatedState(onDelete)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val context = LocalContext.current
    val expandRotation by animateFloatAsState(if (expanded) 180f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(), label = "call details")
    val expandedLabel = stringResource(if (expanded) R.string.expressive_collapse_calls else R.string.expressive_expand_calls)
    val deleteLabel = stringResource(R.string.expressive_delete_history)
    val actionsLabel = stringResource(R.string.expressive_number_actions)
    val canSwipeCall = call.callable || call.voipPackage != null
    BoxWithConstraints(modifier.fillMaxWidth().clip(shape)) {
        val width = with(density) { maxWidth.toPx() }
        val threshold = with(density) { (maxWidth * .3f).coerceIn(72.dp, 112.dp).toPx() }
        val direction = swipeDirection(swipe.distance, threshold, positiveEnabled = canSwipeCall)
        LaunchedEffect(direction) {
            if (swipe.dragging && direction != 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        val progress = (abs(swipe.offset) / threshold).coerceIn(0f, 1f)
        val actionScale by animateFloatAsState(if (direction != 0) 1.08f else .9f,
            MaterialTheme.motionScheme.fastSpatialSpec(), label = "swipe feedback")
        val calling = swipe.offset > 0
        val colors = MaterialTheme.colorScheme
        if (progress > 0f && (!calling || canSwipeCall)) Surface(
            Modifier.matchParentSize(), shape = shape,
            color = if (calling) AnswerGreen else colors.errorContainer,
            contentColor = if (calling) Color.White else colors.onErrorContainer
        ) {
            Box(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                Column(Modifier.align(if (calling) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
                    .graphicsLayer { alpha = progress; scaleX = actionScale; scaleY = actionScale }
                    .clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Symbol(if (calling) DialerSymbol.Phone else DialerSymbol.Delete)
                    Text(stringResource(if (calling) R.string.expressive_call else R.string.expressive_delete),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Surface(Modifier.fillMaxWidth()
            .springSwipe(swipe, Orientation.Horizontal, threshold, enabled = !deleting && !selectionMode,
                positiveEnabled = canSwipeCall) { action, velocity ->
                when (action) {
                    -1 -> {
                        deleting = true
                        swipe.settle(-width, velocity) {
                            currentDelete { success ->
                                if (!success) { deleting = false; swipe.settle() }
                            }
                        }
                    }
                    1 -> { swipe.settle(velocity = velocity); currentCall() }
                    else -> swipe.settle(velocity = velocity)
                }
            }.graphicsLayer { translationX = swipe.offset }, shape = shape, color = cardColor) {
            Column {
                Row(Modifier.fillMaxWidth().semantics {
                    stateDescription = expandedLabel
                    customActions = listOf(CustomAccessibilityAction(deleteLabel) { onRequestDelete(); true })
                }.combinedClickable(
                    enabled = !deleting,
                    onClickLabel = expandedLabel,
                    onClick = if (selectionMode) onToggleSelect else onExpand,
                    onLongClickLabel = actionsLabel,
                    onLongClick = if (selectionMode) onToggleSelect else onActions
                )
                    .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val resolvedNumber = if (call.number.isNotBlank()) call.number
                        else (call.voipContactUri?.takeIf { it.startsWith("tel:") }?.removePrefix("tel:").orEmpty())
                    Box(contentAlignment = Alignment.BottomEnd) {
                        ContactAvatar(
                            name,
                            modifier = if (call.type == Calls.MISSED_TYPE) {
                                Modifier.border(1.5.dp, colors.error.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                            } else {
                                Modifier
                            },
                            number = resolvedNumber
                        )
                        if (call.voipPackage != null) {
                            val appIcon = remember(call.voipPackage) {
                                try {
                                    context.packageManager.getApplicationIcon(call.voipPackage).toBitmap().asImageBitmap()
                                } catch (_: Throwable) { null }
                            }
                            if (appIcon != null) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surface,
                                    tonalElevation = 4.dp,
                                    shadowElevation = 2.dp,
                                    modifier = Modifier.size(18.dp).offset(x = 2.dp, y = 2.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(2.dp)) {
                                        Image(
                                            bitmap = appIcon,
                                            contentDescription = call.voipAppName,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                name,
                                modifier = Modifier.weight(1f, fill = false),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMediumEmphasized,
                                color = if (call.type == Calls.MISSED_TYPE) colors.error else colors.onSurface
                            )
                            if (group.calls.size > 1) {
                                Text(
                                    "(${group.calls.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (call.type == Calls.MISSED_TYPE) colors.error.copy(alpha = 0.85f)
                                    else colors.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                        if (call.spamStatus == CarrierCallIdentity.SPAM_CONFIRMED) {
                            ExpressiveStatusBadge(
                                stringResource(R.string.expressive_confirmed_spam),
                                CallerBadgeTone.Error,
                                Modifier.padding(top = 4.dp, bottom = 2.dp),
                                DialerSymbol.Block
                            )
                        } else if (call.spamStatus == CarrierCallIdentity.SPAM_SUSPECTED) {
                            ExpressiveStatusBadge(
                                stringResource(R.string.expressive_suspected_spam),
                                CallerBadgeTone.Warning,
                                Modifier.padding(top = 4.dp, bottom = 2.dp),
                                DialerSymbol.Info
                            )
                        } else if (call.verificationStatus == CarrierCallIdentity.VERIFICATION_VERIFIED) {
                            ExpressiveStatusBadge(
                                stringResource(R.string.expressive_verified_caller),
                                CallerBadgeTone.Verified,
                                Modifier.padding(top = 4.dp, bottom = 2.dp),
                                DialerSymbol.Check
                            )
                        } else if (call.spamStatus == CarrierCallIdentity.SPAM_NOT_SPAM) {
                            ExpressiveStatusBadge(
                                stringResource(R.string.expressive_not_spam),
                                CallerBadgeTone.Neutral,
                                Modifier.padding(top = 4.dp, bottom = 2.dp)
                            )
                        }
                        Text(call.typeLabel() + " · " + DateUtils.formatDateTime(LocalContext.current,
                            call.date, DateUtils.FORMAT_SHOW_TIME), style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (call.voipAppName != null) Text(call.voipAppName,
                                style = MaterialTheme.typography.labelSmall, color = colors.primary)
                            else CallSimLabel(call.simNumber)
                            val transportLabel = CallTransport.historyLabel(call.features)
                            if (transportLabel != 0) {
                                ExpressiveStatusBadge(
                                    stringResource(transportLabel),
                                    CallerBadgeTone.Neutral
                                )
                            }
                            if (call.hasRecording) {
                                ExpressiveStatusBadge(
                                    stringResource(R.string.expressive_recorded),
                                    CallerBadgeTone.Neutral,
                                    icon = DialerSymbol.Record
                                )
                            }
                        }
                    }
                    if (selectionMode) {
                        Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                            Surface(
                                modifier = Modifier.size(26.dp),
                                shape = CircleShape,
                                color = if (selected) colors.primary else Color.Transparent,
                                contentColor = colors.onPrimary,
                                border = if (selected) null else BorderStroke(2.dp, colors.outline)
                            ) {
                                if (selected) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Symbol(DialerSymbol.Check, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    } else {
                        Symbol(DialerSymbol.Expand, modifier = Modifier.size(20.dp).graphicsLayer {
                            rotationZ = expandRotation
                        })
                        if (call.callable) CallIconActionButton(
                            onClick = onCall,
                            onLongClick = onCallLongClick,
                            enabled = !deleting,
                            contentDescription = stringResource(R.string.expressive_call_person, name)
                        )
                        else if (call.voipPackage != null) IconButton(onClick = { onWhatsAppCall(call, false) }, enabled = !deleting) {
                            Symbol(DialerSymbol.Phone, stringResource(R.string.expressive_whatsapp_call))
                        }
                    }
                }
                AnimatedVisibility(expanded && !selectionMode,
                    enter = expandVertically(spring(.82f, 420f), expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(spring(.85f, 450f), shrinkTowards = Alignment.Top) + fadeOut()) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                        HorizontalDivider(color = colors.outlineVariant)
                        if (group.calls.size > 5) Text(stringResource(R.string.expressive_latest_five),
                            Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelMedium)
                        group.preview.forEach { RecentCallDetail(it, showDate = true) }
                        if (call.voipPackage != null) {
                            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { onWhatsAppCall(call, false) },
                                    modifier = Modifier.weight(1f),
                                    shape = CircleShape
                                ) {
                                    Symbol(DialerSymbol.Phone, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.expressive_whatsapp_call), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                FilledTonalButton(
                                    onClick = { onWhatsAppCall(call, true) },
                                    modifier = Modifier.weight(1f),
                                    shape = CircleShape
                                ) {
                                    Symbol(DialerSymbol.Video, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.expressive_whatsapp_video_call), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            TextButton(
                                onClick = { onWhatsAppMessage(call) },
                                enabled = !deleting,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Symbol(DialerSymbol.Message)
                                Text(stringResource(R.string.expressive_whatsapp_message), Modifier.padding(start = 8.dp))
                            }
                        }
                        if (call.callable) TextButton(onClick = onHistory, enabled = !deleting,
                            modifier = Modifier.fillMaxWidth()) {
                            Symbol(DialerSymbol.History)
                            Text(stringResource(R.string.expressive_full_history), Modifier.padding(start = 8.dp))
                        }
                        if (call.callable || call.voipPackage != null) TextButton(onClick = onRecordings, enabled = !deleting,
                            modifier = Modifier.fillMaxWidth()) {
                            Symbol(DialerSymbol.Record)
                            Text(stringResource(R.string.expressive_call_recordings), Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentCallDetail(call: RecentCall, showDate: Boolean) {
    val flags = DateUtils.FORMAT_SHOW_TIME or if (showDate)
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR else 0
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(call.typeLabel(), style = MaterialTheme.typography.bodyMedium,
                color = if (call.type == Calls.MISSED_TYPE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            Text(DateUtils.formatDateTime(LocalContext.current, call.date, flags),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (call.voipAppName != null) Text(call.voipAppName,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            else CallSimLabel(call.simNumber, Modifier.padding(top = 4.dp))
        }
        if (call.duration > 0) Text(DateUtils.formatElapsedTime(call.duration),
            Modifier.padding(start = 12.dp),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
    }
}

@Composable
private fun CallSimLabel(simNumber: Int?, modifier: Modifier = Modifier) {
    Row(modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Symbol(DialerSymbol.Sim, modifier = Modifier.size(14.dp))
        Text(if (simNumber != null) stringResource(R.string.expressive_sim_number, simNumber)
            else stringResource(R.string.expressive_sim_unavailable),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/* Forget her. She is history. */
@Composable
internal fun NumberCallHistory(selected: RecentCall, calls: List<RecentCall>,
    onDismiss: () -> Unit, onRecordings: () -> Unit) {
    val context = LocalContext.current
    val history = remember(calls, selected.numberKey) { calls.filter { selected.isSameNumber(it) } }
    DialerModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.85f)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.expressive_full_history), style = MaterialTheme.typography.titleLargeEmphasized)
                    Text(selected.displayName(), style = MaterialTheme.typography.titleMedium)
                    if (selected.name.isNotBlank()) Text(selected.number, style = MaterialTheme.typography.bodyMedium)
                }
                IconButton(onClick = onDismiss) { Symbol(DialerSymbol.Close, stringResource(R.string.expressive_close_history)) }
            }
            TextButton(onClick = onRecordings, modifier = Modifier.padding(horizontal = 16.dp)) {
                Symbol(DialerSymbol.Record)
                Text(stringResource(R.string.expressive_call_recordings), Modifier.padding(start = 8.dp))
            }
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (history.isEmpty()) item {
                    Text(stringResource(R.string.expressive_no_calls_body), Modifier.padding(vertical = 24.dp))
                }
                val days = history.map { call ->
                    DateUtils.formatDateTime(context, call.date,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH)
                }
                history.forEachIndexed { index, call ->
                    val first = index == 0 || days[index - 1] != days[index]
                    val last = index == history.lastIndex || days[index + 1] != days[index]
                    if (first) {
                        item(key = "day_${call.id}") { SectionLabel(days[index]) }
                    }
                    item(key = call.id) {
                        Surface(
                            shape = dialerGroupedShape(first, last),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                RecentCallDetail(call, showDate = false)
                            }
                        }
                    }
                }
            }
        }
    }
}
