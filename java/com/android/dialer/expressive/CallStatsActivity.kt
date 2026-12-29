/*
 * Copyright (C) 2026 Lunaris AOSP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.android.dialer.expressive

import android.Manifest
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.android.dialer.R
import com.android.dialer.callintent.CallInitiationType
import com.android.dialer.callintent.CallIntentBuilder
import com.android.dialer.callstats.CallStatsDetails
import com.android.dialer.callstats.CallStatsQueryHandler
import com.android.dialer.phonenumbercache.ContactInfo
import com.android.dialer.precall.PreCall
import com.android.dialer.util.PermissionsUtil
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CallStatsActivity : FragmentActivity(), CallStatsQueryHandler.Listener {
    private var details by mutableStateOf<List<CallStatsDetails>>(emptyList())
    private var total by mutableStateOf<CallStatsDetails?>(null)
    private var loading by mutableStateOf(false)
    private var permissionGranted by mutableStateOf(false)
    private var selectedRange by mutableStateOf(DateRange.ALL_TIME)
    private var selectedType by mutableStateOf(CallType.ALL)
    private var dailyActivity by mutableStateOf<List<DailyActivityBucket>>(emptyList())
    private var selectedContact by mutableStateOf<ContactMetric?>(null)
    private lateinit var queryHandler: CallStatsQueryHandler
    private var resolveJob: Job? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        if (granted) loadCalls() else loading = false
    }

    private val callLogObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            loadCalls()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        queryHandler = CallStatsQueryHandler(contentResolver, this)
        contentResolver.registerContentObserver(CallLog.CONTENT_URI, true, callLogObserver)
        setContent {
            DialerExpressiveTheme {
                CallStatsScreen(
                    details = details,
                    total = total,
                    dailyActivity = dailyActivity,
                    loading = loading,
                    permissionGranted = permissionGranted,
                    range = selectedRange,
                    type = selectedType,
                    onRangeSelected = { selectedRange = it; loadCalls() },
                    onTypeSelected = { selectedType = it },
                    onBack = { onBackPressedDispatcher.onBackPressed() },
                    onContactSelected = { selectedContact = it },
                    onRequestPermission = { permissionLauncher.launch(Manifest.permission.READ_CALL_LOG) }
                )
                selectedContact?.let { chosen ->
                    CallStatsContactDetailSheet(
                        contact = chosen,
                        total = total,
                        onDismiss = { selectedContact = null },
                        onCall = {
                            selectedContact = null
                            if (chosen.number.isNotBlank()) {
                                PreCall.start(
                                    this,
                                    CallIntentBuilder(chosen.number, CallInitiationType.Type.CALL_LOG)
                                )
                            }
                        },
                        onMessage = {
                            selectedContact = null
                            if (chosen.number.isNotBlank()) {
                                runCatching {
                                    startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", chosen.number, null)))
                                }
                            }
                        }
                    )
                }
            }
        }
        permissionGranted = PermissionsUtil.hasPermission(this, Manifest.permission.READ_CALL_LOG)
        if (permissionGranted) {
            loadCalls()
        } else {
            permissionLauncher.launch(Manifest.permission.READ_CALL_LOG)
        }
    }

    override fun onDestroy() {
        resolveJob?.cancel()
        contentResolver.unregisterContentObserver(callLogObserver)
        super.onDestroy()
    }

    override fun onCallsFetched(calls: Map<ContactInfo, CallStatsDetails>) {
        val values = calls.values.toList()
        resolveJob?.cancel()
        resolveJob = lifecycleScope.launch {
            val resolved = withContext(Dispatchers.IO) { resolveContactNames(values) }
            val weekly = withContext(Dispatchers.IO) { loadWeeklyActivity() }
            details = resolved
            dailyActivity = weekly
            total = CallStatsDetails(null, 0, null, null, null, null, null, 0).also { summary ->
                resolved.forEach(summary::mergeWith)
            }
            loading = false
        }
    }

    private fun loadWeeklyActivity(): List<DailyActivityBucket> {
        if (!PermissionsUtil.hasPermission(this, Manifest.permission.READ_CALL_LOG)) return emptyList()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, -6)
        }
        val dayStarts = LongArray(7) { idx ->
            (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, idx) }.timeInMillis
        }
        val dayFormat = SimpleDateFormat("EEE", Locale.getDefault())
        val labels = Array(7) { idx -> dayFormat.format(Date(dayStarts[idx])) }
        val counts = IntArray(7)
        val durations = LongArray(7)
        val inCounts = IntArray(7)
        val inDurations = LongArray(7)
        val outCounts = IntArray(7)
        val outDurations = LongArray(7)
        val missedCounts = IntArray(7)
        val startMs = dayStarts[0]
        runCatching {
            contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE),
                "${CallLog.Calls.DATE} >= ?",
                arrayOf(startMs.toString()),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val date = cursor.getLong(0)
                    val duration = cursor.getLong(1).coerceAtLeast(0L)
                    val callType = cursor.getInt(2)
                    val dayIdx = ((date - startMs) / 86_400_000L).toInt()
                    if (dayIdx !in 0..6) continue
                    counts[dayIdx]++
                    durations[dayIdx] += duration
                    when (callType) {
                        CallLog.Calls.INCOMING_TYPE -> {
                            inCounts[dayIdx]++
                            inDurations[dayIdx] += duration
                        }
                        CallLog.Calls.OUTGOING_TYPE -> {
                            outCounts[dayIdx]++
                            outDurations[dayIdx] += duration
                        }
                        CallLog.Calls.MISSED_TYPE -> missedCounts[dayIdx]++
                    }
                }
            }
        }
        return List(7) { idx ->
            DailyActivityBucket(
                label = labels[idx],
                allCount = counts[idx],
                allDuration = durations[idx],
                inCount = inCounts[idx],
                inDuration = inDurations[idx],
                outCount = outCounts[idx],
                outDuration = outDurations[idx],
                missedCount = missedCounts[idx]
            )
        }
    }

    private fun resolveContactNames(items: List<CallStatsDetails>): List<CallStatsDetails> {
        if (items.isEmpty() || !PermissionsUtil.hasPermission(this, Manifest.permission.READ_CONTACTS)) {
            return items
        }
        val telephony = getSystemService(TelephonyManager::class.java)
        val country = (telephony?.networkCountryIso?.takeIf { it.isNotBlank() }
            ?: telephony?.simCountryIso?.takeIf { it.isNotBlank() }
            ?: Locale.getDefault().country).uppercase(Locale.ROOT)
        val contactNames = mutableMapOf<String, String>()
        runCatching {
            contentResolver.query(
                Phone.CONTENT_URI,
                arrayOf(Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER),
                null,
                null,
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
        items.forEach { item ->
            val number = item.number?.trim().orEmpty()
            if (number.isBlank() || item.numberPresentation != CallLog.Calls.PRESENTATION_ALLOWED) return@forEach
            val key = recentNumberKey(number, country).ifBlank { number }
            var matched = contactNames[key]
            if (matched == null && !PhoneNumberUtils.isUriNumber(number)) {
                matched = contactNames[PhoneNumberUtils.extractNetworkPortion(key)]
            }
            if (matched == null) {
                matched = lookupContactNameByFilter(number)
            }
            if (!matched.isNullOrBlank()) {
                item.name = matched
                item.displayName = matched
            }
        }
        return items
    }

    private fun lookupContactNameByFilter(number: String): String? = runCatching {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull()

    private fun loadCalls() {
        if (!permissionGranted) return
        details = emptyList()
        total = null
        loading = true
        queryHandler.fetchCalls(selectedRange.from(), selectedRange.to(), null)
    }
}

private data class DailyActivityBucket(
    val label: String,
    val allCount: Int,
    val allDuration: Long,
    val inCount: Int,
    val inDuration: Long,
    val outCount: Int,
    val outDuration: Long,
    val missedCount: Int
) {
    fun metricFor(type: CallType): CallMetric = when (type) {
        CallType.ALL -> CallMetric(allCount, allDuration)
        CallType.INCOMING -> CallMetric(inCount, inDuration)
        CallType.OUTGOING -> CallMetric(outCount, outDuration)
        CallType.MISSED -> CallMetric(missedCount, 0L)
    }
}

private enum class DateRange {
    ALL_TIME,
    TODAY,
    SEVEN_DAYS,
    THIRTY_DAYS;

    fun from(): Long {
        if (this == ALL_TIME) return -1
        val calendar = Calendar.getInstance()
        if (this == TODAY) {
            calendar.set(Calendar.HOUR_OF_DAY, 0)
            calendar.set(Calendar.MINUTE, 0)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
        } else {
            calendar.add(Calendar.DAY_OF_YEAR, if (this == SEVEN_DAYS) -7 else -30)
        }
        return calendar.timeInMillis
    }

    fun to(): Long = if (this == ALL_TIME) -1 else System.currentTimeMillis()
}

private enum class CallType {
    ALL,
    INCOMING,
    OUTGOING,
    MISSED
}

private data class CallMetric(val count: Int, val duration: Long)

private data class ContactMetric(
    val details: CallStatsDetails,
    val name: String,
    val number: String,
    val metric: CallMetric
)

@Composable
private fun CallStatsScreen(
    details: List<CallStatsDetails>,
    total: CallStatsDetails?,
    dailyActivity: List<DailyActivityBucket>,
    loading: Boolean,
    permissionGranted: Boolean,
    range: DateRange,
    type: CallType,
    onRangeSelected: (DateRange) -> Unit,
    onTypeSelected: (CallType) -> Unit,
    onBack: () -> Unit,
    onContactSelected: (ContactMetric) -> Unit,
    onRequestPermission: () -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var showAllContacts by remember { mutableStateOf(false) }
    val metrics = remember(details, type, searchQuery) {
        details.map { item ->
            val metric = when (type) {
                CallType.ALL -> CallMetric(item.getTotalCount(), item.getFullDuration())
                CallType.INCOMING -> CallMetric(item.incomingCount, item.inDuration)
                CallType.OUTGOING -> CallMetric(item.outgoingCount, item.outDuration)
                CallType.MISSED -> CallMetric(item.missedCount, 0)
            }
            val displayNum = item.displayNumber?.takeIf(String::isNotBlank)
                ?: item.number?.takeIf(String::isNotBlank).orEmpty()
            val name = item.displayName?.takeIf(String::isNotBlank)
                ?: item.name?.takeIf(String::isNotBlank)
                ?: displayNum.takeIf {
                    it.isNotBlank() && item.numberPresentation == CallLog.Calls.PRESENTATION_ALLOWED
                }
                ?: context.getString(R.string.call_statistics_unknown)
            ContactMetric(item, name, displayNum, metric)
        }.filter {
            it.metric.count > 0 && (searchQuery.isBlank() || matches(it.name, it.number, searchQuery))
        }
    }
    val summary = remember(total, type) {
        total?.let { item ->
            when (type) {
                CallType.ALL -> CallMetric(item.getTotalCount(), item.getFullDuration())
                CallType.INCOMING -> CallMetric(item.incomingCount, item.inDuration)
                CallType.OUTGOING -> CallMetric(item.outgoingCount, item.outDuration)
                CallType.MISSED -> CallMetric(item.missedCount, 0)
            }
        } ?: CallMetric(0, 0)
    }
    val sortByDuration = type != CallType.MISSED && summary.duration > 0
    val sortedMetrics = remember(metrics, sortByDuration) {
        if (sortByDuration) metrics.sortedByDescending { it.metric.duration }
        else metrics.sortedByDescending { it.metric.count }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            FilledTonalIconButton(onClick = onBack, modifier = Modifier.padding(start = 20.dp, top = 8.dp)) {
                Symbol(DialerSymbol.Back, stringResource(R.string.expressive_back))
            }
            Text(
                stringResource(R.string.call_statistics_title),
                Modifier.padding(start = 24.dp, end = 20.dp, top = 12.dp, bottom = 16.dp),
                style = MaterialTheme.typography.headlineLargeEmphasized
            )
            if (!permissionGranted) {
                PermissionCard(onRequestPermission)
            } else LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    ChoiceRow(
                        values = DateRange.values().toList(),
                        selected = range,
                        label = { it.label() },
                        onSelected = onRangeSelected
                    )
                }
                item {
                    ChoiceRow(
                        values = CallType.values().toList(),
                        selected = type,
                        label = { it.label() },
                        onSelected = onTypeSelected
                    )
                }
                item {
                    SummaryCard(summary, range, type)
                }
                item {
                    MetricCards(details, type)
                }
                if (dailyActivity.isNotEmpty()) {
                    item(key = "weekly_activity") {
                        DailyActivityCard(dailyActivity, type)
                    }
                }
                item {
                    Text(
                        stringResource(R.string.call_statistics_top_contacts),
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                item(key = "stats_search") {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        textStyle = MaterialTheme.typography.bodyLarge,
                        placeholder = { Text(stringResource(R.string.expressive_search)) },
                        leadingIcon = { Symbol(DialerSymbol.Search) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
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
                if (loading) {
                    item { ExpressiveLoading(stringResource(R.string.expressive_loading)) }
                } else if (sortedMetrics.isEmpty()) {
                    item {
                        Text(
                            stringResource(if (searchQuery.isNotBlank()) R.string.expressive_no_results else R.string.call_statistics_no_calls),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                } else {
                    val visibleContacts = if (showAllContacts || searchQuery.isNotBlank()) sortedMetrics else sortedMetrics.take(8)
                    val maximum = visibleContacts.first().metric.let {
                        if (sortByDuration) it.duration.toFloat() else it.count.toFloat()
                    }.coerceAtLeast(1f)
                    item(key = "top_contacts_group") {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            visibleContacts.forEachIndexed { index, item ->
                                ContactMetricCard(
                                    item = item,
                                    maximum = maximum,
                                    sortByDuration = sortByDuration,
                                    shape = dialerGroupedShape(index == 0, index == visibleContacts.lastIndex),
                                    onContactSelected = onContactSelected
                                )
                            }
                        }
                    }
                    if (sortedMetrics.size > 8 && searchQuery.isBlank()) {
                        item(key = "toggle_all_contacts") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                FilledTonalButton(onClick = { showAllContacts = !showAllContacts }) {
                                    Text(
                                        if (showAllContacts) stringResource(R.string.call_statistics_show_less)
                                        else stringResource(R.string.call_statistics_show_all, sortedMetrics.size)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> ChoiceRow(
    values: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelected: (T) -> Unit
) {
    ExpressiveChoiceGroup(
        values = values,
        selected = selected,
        label = label,
        onSelected = onSelected,
        modifier = Modifier.fillMaxWidth(),
        scrollable = true
    )
}

@Composable
private fun PermissionCard(onRequestPermission: () -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.call_statistics_permission_body),
                    style = MaterialTheme.typography.bodyLarge)
                ExpressiveTile(
                    onClick = onRequestPermission,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Text(stringResource(R.string.call_statistics_permission_action),
                        style = MaterialTheme.typography.labelLargeEmphasized)
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(summary: CallMetric, range: DateRange, type: CallType) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Column(Modifier.padding(24.dp)) {
            Text(
                "${range.label().uppercase()} · ${type.label().uppercase()}",
                style = MaterialTheme.typography.labelLargeEmphasized
            )
            Text(
                formatDuration(summary.duration),
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.displaySmallEmphasized.copy(fontFeatureSettings = "tnum")
            )
            Text(
                stringResource(R.string.call_statistics_matching_calls, summary.count),
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.titleLarge
            )
        }
    }
}

@Composable
private fun MetricCards(details: List<CallStatsDetails>, selectedType: CallType) {
    val metrics = listOf(
        CallType.INCOMING to CallMetric(details.sumOf { it.incomingCount }, details.sumOf { it.inDuration }),
        CallType.OUTGOING to CallMetric(details.sumOf { it.outgoingCount }, details.sumOf { it.outDuration }),
        CallType.MISSED to CallMetric(details.sumOf { it.missedCount }, 0)
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        metrics.forEach { (kind, metric) ->
            val selected = kind == selectedType
            Surface(
                Modifier.weight(1f).heightIn(min = 112.dp),
                shape = RoundedCornerShape(24.dp),
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurface
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(kind.label(), style = MaterialTheme.typography.labelLargeEmphasized)
                    Text(
                        pluralStringResource(R.plurals.call, metric.count, metric.count),
                        style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (kind == CallType.MISSED) stringResource(R.string.call_statistics_unanswered)
                        else formatDuration(metric.duration),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ContactMetricCard(
    item: ContactMetric,
    maximum: Float,
    sortByDuration: Boolean,
    shape: Shape,
    onContactSelected: (ContactMetric) -> Unit
) {
    val value = if (sortByDuration) item.metric.duration.toFloat() else item.metric.count.toFloat()
    Surface(
        Modifier.fillMaxWidth().clickable { onContactSelected(item) }
            .semantics { role = Role.Button },
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ContactAvatar(item.name, Modifier.size(48.dp), number = item.number)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                if (item.number.isNotBlank() && item.name != item.number) {
                    Text(item.number, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    Box(Modifier.fillMaxWidth((value / maximum).coerceIn(0f, 1f)).height(8.dp)
                        .clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.primary))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    formatDuration(item.metric.duration),
                    style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum")
                )
                Text(
                    pluralStringResource(R.plurals.call, item.metric.count, item.metric.count),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DailyActivityCard(buckets: List<DailyActivityBucket>, type: CallType) {
    val useDuration = type != CallType.MISSED
    val metrics = remember(buckets, type) { buckets.map { it.metricFor(type) } }
    val values = metrics.map { if (useDuration) it.duration.toFloat() else it.count.toFloat() }
    val peakIndex = values.indices.maxByOrNull { values[it] } ?: buckets.lastIndex
    var selectedIndex by remember(buckets, type) { mutableIntStateOf(peakIndex) }
    val maxVal = (values.maxOrNull() ?: 0f).coerceAtLeast(1f)
    val chosen = metrics.getOrElse(selectedIndex) { CallMetric(0, 0) }
    val chosenDay = buckets.getOrNull(selectedIndex)?.label.orEmpty()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.call_statistics_weekly_activity),
                    style = MaterialTheme.typography.titleMediumEmphasized
                )
                Text(
                    "$chosenDay · " + if (useDuration && chosen.duration > 0) formatDuration(chosen.duration)
                    else pluralStringResource(R.plurals.call, chosen.count, chosen.count),
                    style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(
                Modifier.fillMaxWidth().height(92.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                buckets.forEachIndexed { idx, bucket ->
                    val fraction = (values[idx] / maxVal).coerceIn(0f, 1f)
                    val active = idx == selectedIndex
                    Column(
                        Modifier.weight(1f).clickable { selectedIndex = idx },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            Modifier.fillMaxWidth().height(64.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            val barHeight = (64f * fraction).coerceAtLeast(if (values[idx] > 0f) 8f else 4f).dp
                            Box(
                                Modifier.fillMaxWidth(0.72f)
                                    .height(barHeight)
                                    .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                                    .background(
                                        when {
                                            values[idx] <= 0f -> MaterialTheme.colorScheme.surfaceContainerHighest
                                            active -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.primaryContainer
                                        }
                                    )
                            )
                        }
                        Text(
                            bucket.label,
                            style = if (active) MaterialTheme.typography.labelSmallEmphasized
                            else MaterialTheme.typography.labelSmall,
                            color = if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallStatsContactDetailSheet(
    contact: ContactMetric,
    total: CallStatsDetails?,
    onDismiss: () -> Unit,
    onCall: () -> Unit,
    onMessage: () -> Unit
) {
    val context = LocalContext.current
    val item = contact.details
    val totalCalls = item.getTotalCount().coerceAtLeast(1)
    val answeredCalls = (item.incomingCount + item.outgoingCount).coerceAtLeast(1)
    val avgDuration = item.getFullDuration() / answeredCalls
    val sharePercent = total?.getTotalCount()?.takeIf { it > 0 }?.let {
        ((item.getTotalCount() * 100) / it).coerceIn(0, 100)
    } ?: 0
    var timeBuckets by remember(contact.number) { mutableStateOf(intArrayOf(0, 0, 0, 0)) }
    LaunchedEffect(contact.number) {
        if (contact.number.isBlank() || !PermissionsUtil.hasPermission(context, Manifest.permission.READ_CALL_LOG)) return@LaunchedEffect
        timeBuckets = withContext(Dispatchers.IO) {
            val buckets = intArrayOf(0, 0, 0, 0)
            runCatching {
                context.contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE),
                    null, null, null
                )?.use { cursor ->
                    val cal = Calendar.getInstance()
                    while (cursor.moveToNext()) {
                        val num = cursor.getString(0).orEmpty()
                        if (!PhoneNumberUtils.compare(num, contact.number)) continue
                        cal.timeInMillis = cursor.getLong(1)
                        val hour = cal.get(Calendar.HOUR_OF_DAY)
                        val idx = when (hour) {
                            in 6..11 -> 0
                            in 12..16 -> 1
                            in 17..21 -> 2
                            else -> 3
                        }
                        buckets[idx]++
                    }
                }
            }
            buckets
        }
    }

    DialerModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ContactAvatar(contact.name, Modifier.size(72.dp), number = contact.number)
                Text(
                    contact.name,
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (contact.number.isNotBlank() && contact.number != contact.name) {
                    Text(
                        contact.number,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (contact.number.isNotBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = onCall,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Symbol(DialerSymbol.Phone, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.expressive_call))
                        }
                        FilledTonalButton(onClick = onMessage) {
                            Symbol(DialerSymbol.Message, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.expressive_message))
                        }
                    }
                }
            }

            // Ratio bar
            Row(
                Modifier.fillMaxWidth().height(12.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (item.incomingCount > 0) {
                    Box(Modifier.weight(item.incomingCount.toFloat()).fillMaxSize().background(MaterialTheme.colorScheme.primary))
                }
                if (item.outgoingCount > 0) {
                    Box(Modifier.weight(item.outgoingCount.toFloat()).fillMaxSize().background(MaterialTheme.colorScheme.tertiary))
                }
                if (item.missedCount > 0) {
                    Box(Modifier.weight(item.missedCount.toFloat()).fillMaxSize().background(MaterialTheme.colorScheme.error))
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.call_statistics_avg_duration), style = MaterialTheme.typography.labelMedium)
                        Text(formatDuration(avgDuration), style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFeatureSettings = "tnum"))
                    }
                }
                Surface(
                    Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.call_statistics_share_of_total), style = MaterialTheme.typography.labelMedium)
                        Text("$sharePercent%", style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFeatureSettings = "tnum"))
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val breakdown = listOf(
                    Triple(stringResource(R.string.call_statistics_incoming), item.incomingCount, formatDuration(item.inDuration)),
                    Triple(stringResource(R.string.call_statistics_outgoing), item.outgoingCount, formatDuration(item.outDuration)),
                    Triple(stringResource(R.string.call_statistics_missed), item.missedCount, stringResource(R.string.call_statistics_unanswered))
                )
                breakdown.forEachIndexed { idx, (label, count, detail) ->
                    Surface(
                        shape = dialerGroupedShape(idx == 0, idx == breakdown.lastIndex),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${pluralStringResource(R.plurals.call, count, count)} · $detail",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (timeBuckets.sum() > 0) {
                val maxBucket = timeBuckets.max().coerceAtLeast(1)
                val labels = listOf(
                    stringResource(R.string.call_statistics_morning),
                    stringResource(R.string.call_statistics_afternoon),
                    stringResource(R.string.call_statistics_evening),
                    stringResource(R.string.call_statistics_night)
                )
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.call_statistics_time_of_day), style = MaterialTheme.typography.titleSmallEmphasized)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            labels.forEachIndexed { idx, label ->
                                val count = timeBuckets[idx]
                                val peak = count == maxBucket && count > 0
                                Surface(
                                    Modifier.weight(1f),
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (peak) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = if (peak) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                ) {
                                    Column(
                                        Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(count.toString(), style = MaterialTheme.typography.titleMediumEmphasized)
                                        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

@Composable
private fun DateRange.label(): String = stringResource(when (this) {
    DateRange.ALL_TIME -> R.string.call_statistics_all_time
    DateRange.TODAY -> R.string.call_statistics_today
    DateRange.SEVEN_DAYS -> R.string.call_statistics_seven_days
    DateRange.THIRTY_DAYS -> R.string.call_statistics_thirty_days
})

@Composable
private fun CallType.label(): String = stringResource(when (this) {
    CallType.ALL -> R.string.call_statistics_all
    CallType.INCOMING -> R.string.call_statistics_incoming
    CallType.OUTGOING -> R.string.call_statistics_outgoing
    CallType.MISSED -> R.string.call_statistics_missed
})

private fun formatDuration(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val remainingSeconds = seconds % 60
    return when {
        hours > 0 -> "${hours}h ${minutes}m"
        minutes > 0 -> "${minutes}m"
        else -> "${remainingSeconds}s"
    }
}
