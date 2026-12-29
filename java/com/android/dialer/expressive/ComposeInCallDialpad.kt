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

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.android.dialer.expressive

import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.dialer.R
import com.android.incallui.DialpadFragment
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object ComposeInCallDialpad {
    @JvmStatic
    fun create(fragment: DialpadFragment, field: EditText): ComposeView = ComposeView(fragment.requireContext()).apply {
        id = R.id.expressive_dtmf
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            var digits by remember { mutableStateOf(field.text.toString()) }
            var visible by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { visible = true }
            DisposableEffect(field) {
                val watcher = object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { digits = s.toString() }
                    override fun afterTextChanged(s: Editable?) {}
                }
                field.addTextChangedListener(watcher)
                onDispose { field.removeTextChangedListener(watcher); fragment.onExpressiveDigit('0', false) }
            }
            DialerExpressiveTheme {
                val callerStyle = rememberCallerScreenStyle()
                val roundedControls = rememberRoundedCallControls()
                val glassStyle = callerStyle == CALLER_STYLE_COLOROS17 ||
                    callerStyle == CALLER_STYLE_ONEUI9 ||
                    callerStyle == CALLER_STYLE_NOS_REDESIGN ||
                    callerStyle == CALLER_STYLE_HYPEROS ||
                    callerStyle == CALLER_STYLE_FULLSCREEN ||
                    roundedControls
                val colors = MaterialTheme.colorScheme

                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(180)) + slideInVertically(spring(dampingRatio = 0.82f, stiffness = 480f)) { it / 6 }
                ) {
                    if (glassStyle) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.64f)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 28.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp)
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Spacer(Modifier.size(40.dp))
                                Text(
                                    text = digits,
                                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontFeatureSettings = "tnum",
                                        letterSpacing = 1.5.sp
                                    ),
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.StartEllipsis
                                )
                                Surface(
                                    onClick = { fragment.requireActivity().onBackPressed() },
                                    modifier = Modifier.size(40.dp),
                                    shape = CircleShape,
                                    color = Color.White.copy(alpha = 0.14f),
                                    contentColor = Color.White,
                                    border = BorderStroke(0.85.dp, Color.White.copy(alpha = 0.24f))
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Symbol(
                                            DialerSymbol.Close,
                                            stringResource(R.string.expressive_close_keypad),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            Column(
                                modifier = Modifier.widthIn(max = 312.dp).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                listOf("123", "456", "789", "*0#").forEach { row ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly
                                    ) {
                                        row.forEach { digit ->
                                            GlassDtmfKey(fragment, digit)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                            color = colors.surfaceContainer,
                            contentColor = colors.onSurface,
                            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .28f))
                        ) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * .65f)
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = colors.surfaceContainerHigh,
                                    contentColor = colors.onSurface
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            digits,
                                            Modifier.weight(1f).padding(horizontal = 12.dp),
                                            style = MaterialTheme.typography.headlineMediumEmphasized.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.StartEllipsis
                                        )
                                        FilledTonalIconButton(onClick = { fragment.requireActivity().onBackPressed() }) {
                                            Symbol(DialerSymbol.Close, stringResource(R.string.expressive_close_keypad))
                                        }
                                    }
                                }
                                listOf("123", "456", "789", "*0#").forEach { row ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        row.forEach { digit ->
                                            DtmfKey(fragment, digit, Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun dtmfLetters(digit: Char): String = when (digit) {
    '2' -> "ABC"
    '3' -> "DEF"
    '4' -> "GHI"
    '5' -> "JKL"
    '6' -> "MNO"
    '7' -> "PQRS"
    '8' -> "TUV"
    '9' -> "WXYZ"
    '0' -> "+"
    else -> ""
}

@Composable
private fun GlassDtmfKey(fragment: DialpadFragment, digit: Char) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 500f),
        label = "glass dtmf scale"
    )
    val background by animateColorAsState(
        targetValue = if (pressed) Color.White.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.14f),
        animationSpec = tween(90),
        label = "glass dtmf color"
    )
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val letters = dtmfLetters(digit)

    Surface(
        modifier = Modifier
            .size(68.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .semantics {
                role = Role.Button
                contentDescription = digit.toString()
                onClick {
                    scope.launch {
                        pressed = true
                        fragment.onExpressiveDigit(digit, true)
                        try { delay(120) } finally { pressed = false; fragment.onExpressiveDigit(digit, false) }
                    }
                    true
                }
            }
            .onKeyEvent { event ->
                if (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.DirectionCenter) {
                    if (event.type == KeyEventType.KeyDown && !pressed) {
                        pressed = true; fragment.onExpressiveDigit(digit, true)
                    } else if (event.type == KeyEventType.KeyUp) {
                        pressed = false; fragment.onExpressiveDigit(digit, false)
                    }
                    true
                } else false
            }
            .focusable()
            .pointerInput(fragment, digit) {
                detectTapGestures(onPress = {
                    pressed = true
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    fragment.onExpressiveDigit(digit, true)
                    try { tryAwaitRelease() } finally {
                        pressed = false; fragment.onExpressiveDigit(digit, false)
                    }
                })
            },
        shape = CircleShape,
        color = background,
        contentColor = Color.White,
        border = BorderStroke(
            0.85.dp,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.10f))
            )
        )
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = digit.toString(),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = 27.sp,
                    fontWeight = FontWeight.Normal,
                    fontFeatureSettings = "tnum"
                ),
                color = Color.White
            )
            if (letters.isNotEmpty()) {
                Text(
                    text = letters,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        letterSpacing = 1.6.sp
                    ),
                    color = Color.White.copy(alpha = 0.62f)
                )
            }
        }
    }
}

@Composable
private fun DtmfKey(fragment: DialpadFragment, digit: Char, modifier: Modifier) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        if (pressed) .94f else 1f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "dtmf press"
    )
    val radius by animateDpAsState(
        if (pressed) 18.dp else 52.dp,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "dtmf shape"
    )
    val background by animateColorAsState(
        if (pressed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "dtmf color"
    )
    val foreground by animateColorAsState(
        if (pressed) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "dtmf content"
    )
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    Surface(
        modifier
            .heightIn(min = 60.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .semantics {
                role = Role.Button
                contentDescription = digit.toString()
                onClick {
                    scope.launch {
                        pressed = true
                        fragment.onExpressiveDigit(digit, true)
                        try { delay(120) } finally { pressed = false; fragment.onExpressiveDigit(digit, false) }
                    }
                    true
                }
            }
            .onKeyEvent { event ->
                if (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.DirectionCenter) {
                    if (event.type == KeyEventType.KeyDown && !pressed) {
                        pressed = true; fragment.onExpressiveDigit(digit, true)
                    } else if (event.type == KeyEventType.KeyUp) {
                        pressed = false; fragment.onExpressiveDigit(digit, false)
                    }
                    true
                } else false
            }
            .focusable()
            .pointerInput(fragment, digit) {
                detectTapGestures(onPress = {
                    pressed = true
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    fragment.onExpressiveDigit(digit, true)
                    try { tryAwaitRelease() } finally {
                        pressed = false; fragment.onExpressiveDigit(digit, false)
                    }
                })
            },
        shape = RoundedCornerShape(radius),
        color = background,
        contentColor = foreground
    ) {
        val letters = dtmfLetters(digit)
        Column(Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(digit.toString(), style = MaterialTheme.typography.headlineMediumEmphasized)
            Text(
                letters.ifBlank { " " },
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 1.5.sp,
                color = if (pressed) foreground.copy(alpha = .85f) else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
