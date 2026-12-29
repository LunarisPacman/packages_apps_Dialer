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

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package com.android.dialer.expressive

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.Normalizer
import java.util.Locale

internal fun contactSectionLetter(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "#"
    val normalized = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
    val first = normalized.firstOrNull { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
        ?: return "#"
    return if (first.isLetter()) first.uppercaseChar().toString().uppercase(Locale.ROOT) else "#"
}

@Composable
internal fun ContactsAlphabetRail(
    letters: List<String>,
    activeLetter: String?,
    onSelectLetter: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (letters.isEmpty()) return
    val haptic = LocalHapticFeedback.current
    val currentLetters by rememberUpdatedState(letters)
    val currentOnSelect by rememberUpdatedState(onSelectLetter)
    var railHeight by remember { mutableIntStateOf(0) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubbedLetter by remember { mutableStateOf<String?>(null) }

    fun pickLetter(y: Float) {
        val list = currentLetters
        if (list.isEmpty() || railHeight <= 0) return
        val index = ((y / railHeight) * list.size).toInt().coerceIn(0, list.lastIndex)
        val letter = list[index]
        if (letter != scrubbedLetter) {
            scrubbedLetter = letter
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            currentOnSelect(letter)
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AnimatedVisibility(
            visible = scrubbing && scrubbedLetter != null,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                scaleIn(MaterialTheme.motionScheme.fastSpatialSpec(), initialScale = 0.7f),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                scaleOut(MaterialTheme.motionScheme.fastSpatialSpec(), targetScale = 0.7f)
        ) {
            Surface(
                modifier = Modifier.size(60.dp),
                shape = MaterialShapes.Cookie9Sided.toShape(),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shadowElevation = 4.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        scrubbedLetter.orEmpty(),
                        style = MaterialTheme.typography.headlineSmallEmphasized
                    )
                }
            }
        }

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 24.dp)
                    .padding(vertical = 8.dp, horizontal = 4.dp)
                    .onSizeChanged { railHeight = it.height }
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            scrubbedLetter = null
                            pickLetter(offset.y)
                            scrubbedLetter = null
                        }
                    }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { offset ->
                                scrubbing = true
                                pickLetter(offset.y)
                            },
                            onDragEnd = {
                                scrubbing = false
                                scrubbedLetter = null
                            },
                            onDragCancel = {
                                scrubbing = false
                                scrubbedLetter = null
                            },
                            onVerticalDrag = { change, _ ->
                                change.consume()
                                pickLetter(change.position.y)
                            }
                        )
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                val highlighted = if (scrubbing) scrubbedLetter else activeLetter
                letters.forEach { letter ->
                    val isActive = letter == highlighted
                    Text(
                        text = letter,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                        color = if (isActive) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
