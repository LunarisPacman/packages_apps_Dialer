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
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)
package com.android.dialer.expressive

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.os.Bundle
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.MediaStore
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import com.android.dialer.R
import com.android.dialer.callrecord.CallRecordingDataStore
import com.android.dialer.util.PermissionsUtil
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class RecordingManagerItem(
    val recorded: RecordedCall,
    val contactName: String,
    val sizeBytes: Long
)

private val RECORDING_SPEEDS = listOf(1f, 1.5f, 2f)

class AllCallRecordingsActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            DialerExpressiveTheme {
                AllCallRecordingsScreen(onBack = { onBackPressedDispatcher.onBackPressed() })
            }
        }
    }
}

private suspend fun loadAllRecordingItems(context: Context): List<RecordingManagerItem> =
    withContext(Dispatchers.IO) {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        val country = (telephony?.networkCountryIso?.takeIf { it.isNotBlank() }
            ?: telephony?.simCountryIso?.takeIf { it.isNotBlank() }
            ?: Locale.getDefault().country).uppercase(Locale.ROOT)
        val contactNames = mutableMapOf<String, String>()
        if (PermissionsUtil.hasPermission(context, Manifest.permission.READ_CONTACTS)) {
            runCatching {
                context.contentResolver.query(
                    Phone.CONTENT_URI,
                    arrayOf(Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER),
                    null, null,
                    "${Phone.IS_SUPER_PRIMARY} DESC, ${Phone.IS_PRIMARY} DESC, ${Phone._ID} ASC"
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(0)?.trim().orEmpty()
                        val number = cursor.getString(1).orEmpty()
                        if (name.isBlank() || number.isBlank()) continue
                        val key = recentNumberKey(number, country).ifBlank { number }
                        contactNames.putIfAbsent(key, name)
                        if (!PhoneNumberUtils.isUriNumber(number)) {
                            val network = PhoneNumberUtils.extractNetworkPortion(key)
                            if (network.isNotBlank()) contactNames.putIfAbsent(network, name)
                        }
                    }
                }
            }
        }
        val store = CallRecordingDataStore()
        try {
            store.open(context)
            store.allRecordings.distinctBy { it.mediaId }.mapNotNull { recording ->
                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, recording.mediaId)
                context.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.IS_PENDING),
                    null, null, null
                )?.use { cursor ->
                    if (!cursor.moveToFirst() || cursor.getInt(2) != 0) null
                    else {
                        val number = recording.phoneNumber.orEmpty()
                        val key = recentNumberKey(number, country).ifBlank { number }
                        val resolved = contactNames[key]
                            ?: if (!PhoneNumberUtils.isUriNumber(number)) contactNames[PhoneNumberUtils.extractNetworkPortion(key)] else null
                        RecordingManagerItem(
                            recorded = RecordedCall(recording, (cursor.getLong(0) / 1000L).coerceAtLeast(0L)),
                            contactName = resolved?.takeIf { it.isNotBlank() } ?: number.ifBlank { context.getString(R.string.expressive_unknown) },
                            sizeBytes = cursor.getLong(1).coerceAtLeast(0L)
                        )
                    }
                }
            }
        } finally {
            store.close()
        }
    }

@Composable
private fun AllCallRecordingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playback = remember(context) { RecordingPlayback(context.applicationContext) }
    var items by remember { mutableStateOf<List<RecordingManagerItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var speedIndex by remember { mutableIntStateOf(0) }

    DisposableEffect(playback) {
        onDispose { playback.stop() }
    }
    LaunchedEffect(revision) {
        loading = true
        items = try {
            loadAllRecordingItems(context)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        } finally {
            loading = false
        }
    }

    val filtered = remember(items, query) {
        if (query.isBlank()) items
        else items.filter {
            matches(it.contactName, it.recorded.recording.phoneNumber.orEmpty(), query) ||
                it.recorded.recording.fileName.orEmpty().contains(query.trim(), ignoreCase = true)
        }
    }
    val totalBytes = remember(items) { items.sumOf { it.sizeBytes } }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            )
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(onClick = onBack) {
                    Symbol(DialerSymbol.Back, stringResource(R.string.expressive_back))
                }
                if (items.isNotEmpty()) {
                    FilledTonalIconButton(
                        onClick = {
                            selectionMode = !selectionMode
                            if (!selectionMode) selectedIds = emptySet()
                        },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (selectionMode) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (selectionMode) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Symbol(
                            if (selectionMode) DialerSymbol.Close else DialerSymbol.Delete,
                            stringResource(if (selectionMode) R.string.expressive_cancel else R.string.expressive_delete)
                        )
                    }
                }
            }

            Text(
                stringResource(R.string.expressive_all_recordings_title),
                Modifier.padding(start = 24.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
                style = MaterialTheme.typography.headlineLargeEmphasized
            )

            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (items.isNotEmpty()) {
                    item(key = "recordings_summary") {
                        Surface(
                            Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(28.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                DialerEmblem(DialerSymbol.Record, Modifier.size(48.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        stringResource(R.string.expressive_all_recordings_count, items.size),
                                        style = MaterialTheme.typography.titleLargeEmphasized
                                    )
                                    Text(
                                        stringResource(
                                            R.string.expressive_all_recordings_storage,
                                            Formatter.formatShortFileSize(context, totalBytes)
                                        ),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                    item(key = "recordings_search") {
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            placeholder = { Text(stringResource(R.string.expressive_search)) },
                            leadingIcon = { Symbol(DialerSymbol.Search) },
                            trailingIcon = {
                                if (query.isNotEmpty()) {
                                    IconButton(onClick = { query = "" }) {
                                        Symbol(DialerSymbol.Close, stringResource(R.string.expressive_clear))
                                    }
                                }
                            },
                            singleLine = true,
                            shape = CircleShape,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            )
                        )
                    }
                }

                if (selectionMode && filtered.isNotEmpty()) {
                    item(key = "recordings_batch_bar") {
                        val visibleIds = filtered.map { it.recorded.id }.toSet()
                        val activeSelected = selectedIds.intersect(visibleIds)
                        val allSelected = activeSelected.size == visibleIds.size && visibleIds.isNotEmpty()
                        Surface(
                            Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    stringResource(R.string.expressive_selected_count, activeSelected.size),
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleSmallEmphasized
                                )
                                TextButton(onClick = {
                                    selectedIds = if (allSelected) emptySet() else visibleIds
                                }) {
                                    Text(stringResource(if (allSelected) R.string.expressive_cancel else R.string.expressive_select_all))
                                }
                                FilledTonalButton(
                                    onClick = { confirmBatchDelete = true },
                                    enabled = activeSelected.isNotEmpty(),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                ) {
                                    Symbol(DialerSymbol.Delete, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.expressive_delete))
                                }
                            }
                        }
                    }
                }

                when {
                    loading -> item { ExpressiveLoading(stringResource(R.string.expressive_loading)) }
                    filtered.isEmpty() -> item {
                        EmptyDialerState(
                            DialerSymbol.Record,
                            stringResource(R.string.expressive_all_recordings_empty),
                            stringResource(if (query.isNotBlank()) R.string.expressive_no_results else R.string.expressive_no_recordings_body)
                        )
                    }
                    else -> itemsIndexed(filtered, key = { _, it -> it.recorded.id }) { index, item ->
                        val entry = item.recorded
                        val active = playback.mediaId == entry.id
                        val isSelected = entry.id in selectedIds
                        val date = DateUtils.formatDateTime(
                            context,
                            entry.recording.creationTime,
                            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or
                                DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME
                        )
                        val fraction = if (active && playback.durationMillis > 0) {
                            (playback.positionMillis.toFloat() / playback.durationMillis).coerceIn(0f, 1f)
                        } else 0f
                        val progress by animateFloatAsState(fraction, tween(250, easing = LinearEasing), label = "mgr rec progress")
                        val speedLabel = when (RECORDING_SPEEDS[speedIndex]) {
                            1f -> "1×"
                            1.5f -> "1.5×"
                            else -> "2×"
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth().then(
                                if (selectionMode) Modifier.clickable {
                                    selectedIds = if (isSelected) selectedIds - entry.id else selectedIds + entry.id
                                } else Modifier
                            ),
                            shape = dialerGroupedShape(index == 0, index == filtered.lastIndex),
                            color = if (selectionMode && isSelected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    ContactAvatar(item.contactName, number = entry.recording.phoneNumber.orEmpty())
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            item.contactName,
                                            style = MaterialTheme.typography.titleMediumEmphasized,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "$date · ${Formatter.formatShortFileSize(context, item.sizeBytes)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (selectionMode) {
                                        Surface(
                                            modifier = Modifier.size(26.dp),
                                            shape = CircleShape,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                            border = if (isSelected) null else BorderStroke(2.dp, MaterialTheme.colorScheme.outline)
                                        ) {
                                            if (isSelected) Box(contentAlignment = Alignment.Center) {
                                                Symbol(DialerSymbol.Check, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        DateUtils.formatElapsedTime(if (active) playback.positionMillis / 1000L else 0L),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                                    )
                                    if (active && playback.preparing) {
                                        LinearWavyProgressIndicator(Modifier.weight(1f))
                                    } else {
                                        LinearWavyProgressIndicator(progress = { progress }, modifier = Modifier.weight(1f))
                                    }
                                    Text(
                                        DateUtils.formatElapsedTime(
                                            if (active && !playback.preparing) playback.durationMillis / 1000L
                                            else entry.durationSeconds
                                        ),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                                    )
                                }
                                if (!selectionMode) {
                                    FlowRow(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilledTonalButton(
                                            onClick = {
                                                if (active) playback.stop()
                                                else playback.play(entry.id, entry.uri)
                                            }
                                        ) {
                                            Symbol(if (active) DialerSymbol.Stop else DialerSymbol.Play)
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(if (active) R.string.expressive_stop else R.string.expressive_play))
                                        }
                                        if (active) {
                                            FilledTonalButton(
                                                onClick = {
                                                    speedIndex = (speedIndex + 1) % RECORDING_SPEEDS.size
                                                    playback.setSpeed(RECORDING_SPEEDS[speedIndex])
                                                }
                                            ) {
                                                Text(speedLabel, style = MaterialTheme.typography.labelLargeEmphasized)
                                            }
                                        }
                                        FilledTonalIconButton(
                                            onClick = {
                                                scope.launch {
                                                    runCatching { shareCallRecording(context, entry) }.onFailure {
                                                        Toast.makeText(context, R.string.expressive_recording_share_failed, Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            }
                                        ) {
                                            Symbol(DialerSymbol.Share, stringResource(R.string.expressive_share_recording))
                                        }
                                        FilledTonalIconButton(
                                            onClick = {
                                                if (active) playback.stop()
                                                scope.launch {
                                                    runCatching {
                                                        deleteCallRecording(context.applicationContext, entry)
                                                        items = items.filterNot { it.recorded.id == entry.id }
                                                        Toast.makeText(context, R.string.expressive_recording_deleted, Toast.LENGTH_SHORT).show()
                                                    }.onFailure {
                                                        Toast.makeText(context, R.string.expressive_recording_delete_failed, Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            },
                                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        ) {
                                            Symbol(DialerSymbol.Delete, stringResource(R.string.expressive_delete_recording))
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

    if (confirmBatchDelete) {
        val targets = filtered.filter { it.recorded.id in selectedIds }
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            icon = { Symbol(DialerSymbol.Delete) },
            iconContentColor = MaterialTheme.colorScheme.error,
            title = { Text(stringResource(R.string.expressive_delete_recording_title)) },
            text = { Text(stringResource(R.string.expressive_delete_selected_body, targets.size)) },
            confirmButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        confirmBatchDelete = false
                        playback.stop()
                        scope.launch {
                            targets.forEach { target ->
                                runCatching { deleteCallRecording(context.applicationContext, target.recorded) }
                            }
                            selectionMode = false
                            selectedIds = emptySet()
                            revision++
                        }
                    }
                ) { Text(stringResource(R.string.expressive_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchDelete = false }) {
                    Text(stringResource(R.string.expressive_cancel))
                }
            }
        )
    }
}
