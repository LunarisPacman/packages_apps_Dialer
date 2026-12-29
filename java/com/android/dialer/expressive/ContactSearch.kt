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

package com.android.dialer.expressive

import android.telephony.PhoneNumberUtils
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import java.text.Normalizer
import java.util.Locale

private val DIALABLE_QUERY = Regex("[0-9+*#()./\\- ]+")
private val COMBINING_MARKS = Regex("\\p{Mn}+")
private val WORD_SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

private const val RANK_NAME_PREFIX = 0
private const val RANK_WORD_PREFIX = 1
private const val RANK_NAME_CONTAINS = 2
private const val RANK_NUMBER = 3
private const val RANK_KEYPAD_LETTERS = 4

internal fun isDialableSearchQuery(query: String): Boolean {
    val trimmed = query.trim()
    if (trimmed.isEmpty() || !DIALABLE_QUERY.matches(trimmed)) return false
    return trimmed.count(Char::isDigit) >= 3
}

internal fun highlightedSearchText(
    text: String,
    query: String,
    highlightColor: Color
): AnnotatedString {
    val trimmed = query.trim()
    if (trimmed.isEmpty() || text.isEmpty()) return AnnotatedString(text)
    val style = SpanStyle(color = highlightColor, fontWeight = FontWeight.Bold)
    val directIndex = text.indexOf(trimmed, ignoreCase = true)
    if (directIndex >= 0) {
        return buildAnnotatedString {
            append(text)
            addStyle(style, directIndex, directIndex + trimmed.length)
        }
    }
    if (DIALABLE_QUERY.matches(trimmed)) {
        val needleDigits = PhoneNumberUtils.normalizeNumber(trimmed)
        if (needleDigits.isNotEmpty()) {
            val digitPositions = mutableListOf<Int>()
            val normalizedText = StringBuilder()
            text.forEachIndexed { index, c ->
                if (c.isDigit() || (c == '+' && normalizedText.isEmpty())) {
                    digitPositions += index
                    normalizedText.append(c)
                }
            }
            val matchPos = normalizedText.indexOf(needleDigits)
            if (matchPos >= 0 && matchPos + needleDigits.length <= digitPositions.size) {
                val start = digitPositions[matchPos]
                val end = digitPositions[matchPos + needleDigits.length - 1] + 1
                return buildAnnotatedString {
                    append(text)
                    addStyle(style, start, end)
                }
            }
        }
    }
    val tokens = trimmed.split(WORD_SEPARATORS).filter(String::isNotEmpty)
    if (tokens.isNotEmpty()) {
        return buildAnnotatedString {
            append(text)
            tokens.forEach { token ->
                val idx = text.indexOf(token, ignoreCase = true)
                if (idx >= 0) addStyle(style, idx, idx + token.length)
            }
        }
    }
    return AnnotatedString(text)
}

internal fun matchRank(name: String, number: String, query: String): Int? {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return RANK_NAME_PREFIX
    val folded = foldForSearch(name)
    val needle = foldForSearch(trimmed)
    if (folded.startsWith(needle)) return RANK_NAME_PREFIX
    val words = folded.split(WORD_SEPARATORS).filter(String::isNotEmpty)
    val tokens = needle.split(WORD_SEPARATORS).filter(String::isNotEmpty)
    if (tokens.isNotEmpty() && tokens.all { token -> words.any { it.startsWith(token) } }) return RANK_WORD_PREFIX
    if (folded.contains(needle)) return RANK_NAME_CONTAINS
    if (!DIALABLE_QUERY.matches(trimmed)) return null
    val digits = PhoneNumberUtils.normalizeNumber(trimmed)
    if (digits.isEmpty()) return null
    if (PhoneNumberUtils.normalizeNumber(number).contains(digits)) return RANK_NUMBER
    if (PhoneNumberUtils.convertKeypadLettersToDigits(folded).filter(Char::isDigit).contains(digits)) return RANK_KEYPAD_LETTERS
    return null
}

internal fun matches(name: String, number: String, query: String): Boolean = matchRank(name, number, query) != null

internal fun searchPeople(people: List<Person>, query: String): List<Person> {
    if (query.isBlank()) return people
    return people.mapNotNull { person -> matchRank(person.name, person.number, query)?.let { person to it } }
        .sortedBy { it.second }
        .map { it.first }
}

private fun foldForSearch(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(COMBINING_MARKS, "").lowercase(Locale.ROOT)
