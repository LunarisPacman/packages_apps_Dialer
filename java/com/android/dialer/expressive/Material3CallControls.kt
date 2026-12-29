/*
 * Copyright (C) 2026 Lunaris AOSP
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

@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.android.dialer.expressive

import android.telecom.CallAudioState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.dialer.R
import com.android.incallui.incall.protocol.InCallButtonIds.*

internal enum class Material3TilePosition { Start, Middle, End, Single }

@Composable
internal fun Material3CallButton(
    symbol: DialerSymbol,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    isRecording: Boolean = false,
    isHold: Boolean = false,
    position: Material3TilePosition = Material3TilePosition.Single,
    onLongClick: (() -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val colors = MaterialTheme.colorScheme
    val monochromeActive = selected && LocalMonochromeTheme.current
    val dark = isSystemInDarkTheme()

    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) 0.94f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "m3_tile_scale"
    )

    // M3 Expressive connected-group corner morphing:
    // Resting connected tiles have 28dp outer / 10dp inner corners;
    // selecting morphs all corners to 26dp so the active tile pops out cleanly.
    val baseStart = when (position) {
        Material3TilePosition.Start, Material3TilePosition.Single -> 28.dp
        Material3TilePosition.Middle, Material3TilePosition.End -> 10.dp
    }
    val baseEnd = when (position) {
        Material3TilePosition.End, Material3TilePosition.Single -> 28.dp
        Material3TilePosition.Start, Material3TilePosition.Middle -> 10.dp
    }
    val startCorner by animateDpAsState(
        targetValue = when {
            enabled && pressed -> 16.dp
            selected -> 26.dp
            else -> baseStart
        },
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "m3_tile_start_corner"
    )
    val endCorner by animateDpAsState(
        targetValue = when {
            enabled && pressed -> 16.dp
            selected -> 26.dp
            else -> baseEnd
        },
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "m3_tile_end_corner"
    )

    val containerColor by animateColorAsState(
        targetValue = when {
            !enabled -> colors.surfaceContainerHigh
            isRecording -> colors.errorContainer
            isHold && selected -> colors.tertiaryContainer
            monochromeActive -> if (dark) Color.White else Color.Black
            selected -> colors.primary
            else -> colors.secondaryContainer
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "m3_tile_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            !enabled -> colors.onSurfaceVariant
            isRecording -> colors.onErrorContainer
            isHold && selected -> colors.onTertiaryContainer
            monochromeActive -> if (dark) Color.Black else Color.White
            selected -> colors.onPrimary
            else -> colors.onSecondaryContainer
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "m3_tile_fg"
    )

    val pulseTransition = rememberInfiniteTransition(label = "m3_rec_pulse")
    val recScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(720, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "m3_rec_icon_scale"
    )

    val shape = RoundedCornerShape(
        topStart = startCorner,
        bottomStart = startCorner,
        topEnd = endCorner,
        bottomEnd = endCorner
    )

    Box(
        modifier = modifier
            .height(74.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(containerColor)
            .semantics {
                this.selected = selected
                contentDescription = label
            }
            .combinedClickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interaction,
                indication = LocalIndication.current,
                onLongClick = onLongClick?.let { longClick ->
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        longClick()
                    }
                },
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .padding(horizontal = 8.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = symbol,
                    transitionSpec = {
                        (fadeIn(tween(140)) + scaleIn(initialScale = 0.84f, animationSpec = tween(160)))
                            .togetherWith(fadeOut(tween(110)) + scaleOut(targetScale = 0.84f, animationSpec = tween(110)))
                    },
                    label = "m3_call_icon"
                ) { currentSymbol ->
                    CompositionLocalProvider(LocalContentColor provides contentColor) {
                        Symbol(
                            currentSymbol,
                            modifier = Modifier
                                .size(24.dp)
                                .graphicsLayer {
                                    if (isRecording) {
                                        scaleX = recScale
                                        scaleY = recScale
                                    }
                                }
                        )
                    }
                }
            }
            Text(
                text = label,
                style = if (selected) MaterialTheme.typography.labelMediumEmphasized
                else MaterialTheme.typography.labelMedium,
                color = contentColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isRecording) {
            Box(
                Modifier
                    .size(7.dp)
                    .align(Alignment.TopEnd)
                    .padding(top = 0.dp)
                    .background(colors.error, CircleShape)
            )
        }
    }
}

@Composable
internal fun Material3EndCallButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) 0.96f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "m3_end_scale"
    )
    val radius by animateDpAsState(
        targetValue = if (enabled && pressed) 20.dp else 34.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "m3_end_radius"
    )
    val iconRotation by animateFloatAsState(
        targetValue = if (enabled && pressed) 8f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "m3_end_rotation"
    )
    val shape = RoundedCornerShape(radius)
    val endLabel = stringResource(R.string.expressive_end_call)

    Surface(
        modifier = modifier
            .height(64.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interaction,
                indication = LocalIndication.current
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .semantics { contentDescription = endLabel },
        shape = shape,
        color = EndCallRed,
        contentColor = Color.White
    ) {
        Row(
            Modifier.padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Symbol(
                DialerSymbol.EndCall,
                modifier = Modifier
                    .size(26.dp)
                    .graphicsLayer { rotationZ = iconRotation }
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = endLabel,
                style = MaterialTheme.typography.titleMediumEmphasized,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun Material3CallControls(
    audio: CallAudioState?,
    recording: Boolean,
    dialpad: Boolean,
    held: Boolean,
    endEnabled: Boolean,
    isVoicemailActive: Boolean = false,
    onPickupVoicemail: () -> Unit = {},
    isControlEnabled: (Int) -> Boolean,
    clickControl: (Int) -> Unit,
    endCall: () -> Unit,
    onSpeakerClick: () -> Unit,
    onSpeakerLongClick: (() -> Unit)? = null,
    onDialpadClick: () -> Unit,
    onMoreClick: () -> Unit,
    showMore: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val audioDisplay = audioRouteButtonDisplay(audio, preferSpeakerWhenIdle = true)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(36.dp),
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.28f))
    ) {
        AnimatedContent(
            targetState = isVoicemailActive,
            transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(initialScale = 0.96f, animationSpec = tween(200)))
                    .togetherWith(fadeOut(tween(140)) + scaleOut(targetScale = 0.96f, animationSpec = tween(140)))
            },
            label = "m3_controls_mode"
        ) { voicemailMode ->
            if (voicemailMode) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Material3CallButton(
                            symbol = audioDisplay.symbol,
                            label = stringResource(audioDisplay.labelRes),
                            onClick = onSpeakerClick,
                            onLongClick = onSpeakerLongClick,
                            enabled = isControlEnabled(BUTTON_AUDIO),
                            selected = audioDisplay.selected,
                            position = Material3TilePosition.Start,
                            modifier = Modifier.weight(1f)
                        )
                        Material3CallButton(
                            symbol = DialerSymbol.Phone,
                            label = stringResource(R.string.local_voicemail_pick_up),
                            onClick = onPickupVoicemail,
                            enabled = true,
                            selected = true,
                            position = Material3TilePosition.End,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Material3EndCallButton(
                        onClick = endCall,
                        enabled = endEnabled,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Row 1: Connected primary quick toggles
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Material3CallButton(
                            symbol = audioDisplay.symbol,
                            label = stringResource(audioDisplay.labelRes),
                            onClick = onSpeakerClick,
                            onLongClick = onSpeakerLongClick,
                            enabled = isControlEnabled(BUTTON_AUDIO),
                            selected = audioDisplay.selected,
                            position = Material3TilePosition.Start,
                            modifier = Modifier.weight(1f)
                        )
                        Material3CallButton(
                            symbol = if (audio?.isMuted == true) DialerSymbol.MicOff else DialerSymbol.Mic,
                            label = stringResource(R.string.expressive_mute),
                            onClick = { clickControl(BUTTON_MUTE) },
                            enabled = isControlEnabled(BUTTON_MUTE),
                            selected = audio?.isMuted == true,
                            position = Material3TilePosition.Middle,
                            modifier = Modifier.weight(1f)
                        )
                        Material3CallButton(
                            symbol = DialerSymbol.Keypad,
                            label = stringResource(R.string.expressive_keypad),
                            onClick = onDialpadClick,
                            enabled = isControlEnabled(BUTTON_DIALPAD),
                            selected = dialpad,
                            position = Material3TilePosition.End,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Row 2: Connected secondary controls
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Material3CallButton(
                            symbol = DialerSymbol.Pause,
                            label = stringResource(R.string.expressive_hold),
                            onClick = { clickControl(BUTTON_HOLD) },
                            enabled = isControlEnabled(BUTTON_HOLD),
                            selected = held,
                            isHold = true,
                            position = Material3TilePosition.Start,
                            modifier = Modifier.weight(1f)
                        )
                        Material3CallButton(
                            symbol = DialerSymbol.Record,
                            label = stringResource(R.string.expressive_record),
                            onClick = { clickControl(BUTTON_RECORD_CALL) },
                            enabled = isControlEnabled(BUTTON_RECORD_CALL),
                            selected = recording,
                            isRecording = recording,
                            position = Material3TilePosition.Middle,
                            modifier = Modifier.weight(1f)
                        )
                        Material3CallButton(
                            symbol = DialerSymbol.More,
                            label = stringResource(R.string.expressive_more),
                            onClick = onMoreClick,
                            enabled = true,
                            selected = showMore,
                            position = Material3TilePosition.End,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Row 3: Full-width expressive End Call stadium pill
                    Material3EndCallButton(
                        onClick = endCall,
                        enabled = endEnabled,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
internal fun Material3MoreSheet(
    onDismiss: () -> Unit,
    onActionClick: (Int) -> Unit,
    isControlEnabled: (Int) -> Boolean,
    held: Boolean = false,
    onSendToVoicemail: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val allActions = buildList {
        if (onSendToVoicemail != null) {
            add(Triple(-1, DialerSymbol.Voicemail, R.string.local_voicemail_send_to_voicemail))
        }
        val candidates = listOf(
            Triple(BUTTON_ADD_CALL, DialerSymbol.Add, R.string.expressive_add_call),
            Triple(BUTTON_UPGRADE_TO_VIDEO, DialerSymbol.Video, R.string.expressive_video),
            Triple(BUTTON_MERGE, DialerSymbol.People, R.string.expressive_merge),
            Triple(BUTTON_SWAP, DialerSymbol.Swap, R.string.expressive_swap),
            Triple(BUTTON_UPGRADE_TO_RTT, DialerSymbol.Message, R.string.expressive_rtt),
            Triple(BUTTON_SWAP_SIM, DialerSymbol.Sim, R.string.expressive_swap_sim),
            Triple(BUTTON_MANAGE_VOICE_CONFERENCE, DialerSymbol.People, R.string.expressive_manage_conference),
            Triple(BUTTON_HOLD, DialerSymbol.Pause, R.string.expressive_hold)
        )
        candidates.forEach { item ->
            if (isControlEnabled(item.first)) add(item)
        }
    }

    DialerModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.expressive_more),
                style = MaterialTheme.typography.headlineSmallEmphasized,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                allActions.forEachIndexed { index, (id, symbol, labelRes) ->
                    val active = id == BUTTON_HOLD && held
                    Surface(
                        onClick = {
                            onDismiss()
                            if (id == -1) onSendToVoicemail?.invoke() else onActionClick(id)
                        },
                        shape = dialerGroupedShape(index == 0, index == allActions.lastIndex),
                        color = if (active) colors.primaryContainer else colors.surfaceContainerLow,
                        contentColor = if (active) colors.onPrimaryContainer else colors.onSurface
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(40.dp),
                                shape = CircleShape,
                                color = if (active) colors.primary else colors.secondaryContainer,
                                contentColor = if (active) colors.onPrimary else colors.onSecondaryContainer
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Symbol(symbol, modifier = Modifier.size(20.dp))
                                }
                            }
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            if (active) {
                                Symbol(DialerSymbol.Check, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
