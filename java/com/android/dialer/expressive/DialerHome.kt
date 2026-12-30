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
import android.content.Intent
import android.telecom.PhoneAccountHandle
import android.view.HapticFeedbackConstants
import androidx.preference.PreferenceManager
import com.android.dialer.callbackreminder.CallbackReminderSheet
import com.android.dialer.callbackreminder.CallbackReminders
import com.android.dialer.voip.rememberVoipContactOpener
import com.android.dialer.voip.rememberVoipContactCaller
import com.android.dialer.voip.rememberVoipContactMessenger
import com.android.dialer.voip.VoipCalls
import com.android.dialer.voip.VoipNotificationListener
import com.android.dialer.voip.VoipRecordingsActivity
import android.telephony.PhoneNumberUtils
import android.text.format.DateUtils
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.android.dialer.R
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun DialerHome(
    data: DialerData, loading: Boolean, error: Boolean, tab: Int, query: String, digits: String,
    keypad: Boolean, compactFloatingBar: Boolean = false, hideKeyboardOnScroll: Boolean = true,
    groupContactsByName: Boolean = true, bottomDialpadBackspace: Boolean = true,
    hiddenNavItems: Set<String> = emptySet(),
    floatingBarBlur: Boolean = false,
    onTab: (Int) -> Unit, onQuery: (String) -> Unit, onDigits: (String) -> String,
    onKeypad: (Boolean) -> Unit, onCall: (String) -> Unit, onVideo: (String) -> Unit, onVoicemail: () -> Unit,
    onPermissions: () -> Unit, onRetry: () -> Unit, onStar: (Person) -> Unit,
    speedDial: Map<Int, SpeedDialEntry>, onAssignSpeedDial: (Int, SpeedDialEntry) -> Unit,
    onRemoveSpeedDial: (Int) -> Unit, onSpeedDial: (Int) -> Unit,
    onDelete: (List<RecentCall>, (Boolean) -> Unit) -> Unit,
    onAddContact: (String) -> Unit, onMessage: (String) -> Unit, onWhatsApp: (String) -> Unit,
    onWhatsAppCall: ((String, Boolean) -> Unit)? = null,
    onSettings: () -> Unit,
    onCopy: (String) -> Unit, onShare: (String) -> Unit, onEditContact: (Person) -> Unit,
    onPhoto: (String) -> Unit, onRemovePhoto: (String) -> Unit,
    onBackground: (String) -> Unit = {}, onRemoveBackground: (String) -> Unit = {},
    onRingtone: (Person) -> Unit = {},
    onAutoRecording: (String, Boolean, (Boolean) -> Unit) -> Unit,
    onSipCall: ((String) -> Unit)? = null,
    simOptions: List<SimOption> = emptyList(),
    onCallWithSim: ((String, PhoneAccountHandle?) -> Unit)? = null,
    postCallEvent: PostCallEvent? = null,
    onDismissPostCall: () -> Unit = {}
) {
    val context = LocalContext.current
    val glassStyle = remember(context) { com.android.dialer.util.DialerUiStyle.isGlass(context) }
    var glassSearch by rememberSaveable { mutableStateOf(false) }
    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(tab) { if (tab != 0) glassSearch = false }
    androidx.activity.compose.BackHandler(enabled = glassStyle && glassSearch && tab == 0) {
        glassSearch = false; onQuery("")
    }
    val openVoipContact = rememberVoipContactOpener()
    val callVoipContact = rememberVoipContactCaller()
    val messageVoipContact = rememberVoipContactMessenger()
    val labels = listOf(
        stringResource(R.string.expressive_recents),
        stringResource(R.string.expressive_speed_dial),
        stringResource(R.string.expressive_favorites),
        stringResource(R.string.expressive_contacts),
        stringResource(R.string.expressive_voicemail)
    )
    var person by remember { mutableStateOf<Person?>(null) }
    var recent by remember { mutableStateOf<RecentCallGroup?>(null) }
    var delete by remember { mutableStateOf<RecentCallGroup?>(null) }
    var history by remember { mutableStateOf<RecentCall?>(null) }
    var remind by remember { mutableStateOf<RecentCall?>(null) }
    var recordingNumber by rememberSaveable { mutableStateOf<String?>(null) }
    var recordingName by rememberSaveable { mutableStateOf("") }
    fun showRecordings(name: String, number: String) {
        person = null
        recent = null
        history = null
        recordingName = name
        recordingNumber = number
    }
    var expandedGroup by rememberSaveable { mutableStateOf<Long?>(null) }
    var recentsFilterName by rememberSaveable { mutableStateOf(RecentsFilter.ALL.name) }
    val recentsFilter = remember(recentsFilterName) {
        runCatching { RecentsFilter.valueOf(recentsFilterName) }.getOrDefault(RecentsFilter.ALL)
    }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedGroupIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    val availableRecentsFilters = remember(data.calls) {
        buildList {
            add(RecentsFilter.ALL)
            add(RecentsFilter.INCOMING)
            add(RecentsFilter.OUTGOING)
            add(RecentsFilter.MISSED)
            if (data.calls.any { it.voipPackage != null }) add(RecentsFilter.VOIP)
            if (data.calls.any { it.hasRecording }) add(RecentsFilter.RECORDED)
            val simNums = data.calls.mapNotNull { it.simNumber }.toSet()
            if (simNums.size > 1) {
                if (1 in simNums) add(RecentsFilter.SIM1)
                if (2 in simNums) add(RecentsFilter.SIM2)
            }
        }
    }
    val activeFilter = if (recentsFilter in availableRecentsFilters) recentsFilter else RecentsFilter.ALL
    LaunchedEffect(tab) {
        if (tab != 0) {
            selectionMode = false
            selectedGroupIds = emptySet()
        }
    }
    LaunchedEffect(activeFilter, query) {
        selectionMode = false
        selectedGroupIds = emptySet()
        expandedGroup = null
    }
    val groups = remember(data.calls, query, activeFilter) {
        filteredRecentGroups(data.calls, activeFilter) { call ->
            matches(call.name + " " + call.voipAppName.orEmpty(), call.number, query)
        }
    }
    val recentContactMatches = remember(data.people, data.contactsAllowed, query, activeFilter) {
        if (query.isBlank() || activeFilter != RecentsFilter.ALL || !data.contactsAllowed) emptyList()
        else searchPeople(data.people, query)
    }
    val pendingReminders = rememberPendingCallbackReminders()
    val glassBackdrop = rememberDialerGlassBackdrop()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    fun dismissSearchInput() {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
    }
    fun placeCall(number: String) {
        dismissSearchInput()
        onCall(number)
    }
    var quickSimNumber by remember { mutableStateOf<String?>(null) }
    fun openQuickSimFor(number: String) {
        if (simOptions.size > 1 && number.isNotBlank()) {
            dismissSearchInput()
            quickSimNumber = number
        }
    }
    Scaffold(containerColor = if (glassStyle) glassCallsBaseColor() else MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            if (glassStyle) {
                if (!imeVisible) GlassDialerDock(tab,
                    onRecents = { glassSearch = false; onTab(0) },
                    onContacts = { glassSearch = false; onTab(3) },
                    onKeypad = { onKeypad(true) },
                    onSearch = { if (tab != 0) onTab(0); glassSearch = true })
            } else AnimatedVisibility(
                visible = !imeVisible,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    slideInVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it / 2 },
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it / 2 }
            ) {
                Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), Alignment.Center) {
                    FloatingDialerBar(
                        selected = tab,
                        labels = labels,
                        onSelect = onTab,
                        compact = compactFloatingBar,
                        hiddenItems = hiddenNavItems,
                        glass = glassBackdrop.takeIf { floatingBarBlur }
                    )
                }
            }
        }, floatingActionButton = {
            AnimatedVisibility(
                visible = !glassStyle && !imeVisible,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    scaleIn(MaterialTheme.motionScheme.fastSpatialSpec(), initialScale = 0.85f),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    scaleOut(MaterialTheme.motionScheme.fastSpatialSpec(), targetScale = 0.85f)
            ) {
                ExpressiveTile(onClick = { onKeypad(true) }, modifier = Modifier.size(64.dp),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary) {
                    Symbol(DialerSymbol.Keypad, stringResource(R.string.expressive_keypad), Modifier.size(28.dp))
                }
            }
        }) { padding ->
        val direction = LocalLayoutDirection.current
        val contentInsets = PaddingValues(start = padding.calculateStartPadding(direction),
            top = padding.calculateTopPadding(), end = padding.calculateEndPadding(direction))
        val bottomClearance = padding.calculateBottomPadding()
        val lifecycleOwner = LocalView.current.findViewTreeLifecycleOwner()
        DisposableEffect(lifecycleOwner, focusManager, keyboard) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                    focusManager.clearFocus(force = true)
                    keyboard?.hide()
                }
            }
            lifecycleOwner?.lifecycle?.addObserver(observer)
            onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
        }
        val keyboardScrollConnection = remember(hideKeyboardOnScroll, keyboard, focusManager) {
            if (!hideKeyboardOnScroll) null else object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput && available.y != 0f) {
                        focusManager.clearFocus(force = true)
                        keyboard?.hide()
                    }
                    return Offset.Zero
                }
            }
        }
        Column(
            Modifier
                .padding(contentInsets)
                .consumeWindowInsets(padding)
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .then(if (glassStyle) Modifier.glassCallsBackground() else Modifier)
                .then(
                    if (floatingBarBlur && !glassStyle) {
                        Modifier
                            .dialerGlassSource(glassBackdrop)
                            .background(MaterialTheme.colorScheme.surface)
                    } else {
                        Modifier
                    }
                )
        ) {
            val liveCalls by VoipCalls.calls.collectAsState()
            liveCalls.forEach { call ->
                FilledTonalButton(
                    onClick = { VoipNotificationListener.openScreen(context, call.token) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(call.caller, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(if (call.incoming) R.string.voip_incoming_app
                            else R.string.voip_call_app, call.appName))
                    }
                }
            }
            if (glassStyle && tab == 0) {
                val menu = availableRecentsFilters.map { filter ->
                    GlassMenuAction(glassFilterLabel(filter), activeFilter == filter) { recentsFilterName = filter.name }
                } + listOf(
                    GlassMenuAction(stringResource(if (selectionMode) R.string.expressive_cancel else R.string.expressive_select_calls)) {
                        selectionMode = !selectionMode
                        selectedGroupIds = emptySet()
                    },
                    GlassMenuAction(stringResource(R.string.expressive_speed_dial)) { onTab(1) },
                    GlassMenuAction(stringResource(R.string.expressive_favorites)) { onTab(2) },
                    GlassMenuAction(stringResource(R.string.expressive_voicemail)) { onTab(4) },
                    GlassMenuAction(stringResource(R.string.expressive_settings)) { onSettings() }
                )
                GlassRecentsHeader(activeFilter == RecentsFilter.ALL, activeFilter == RecentsFilter.MISSED,
                    onAll = { recentsFilterName = RecentsFilter.ALL.name },
                    onMissed = { recentsFilterName = RecentsFilter.MISSED.name },
                    actions = menu, activeLabel = glassFilterLabel(activeFilter))
            } else {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.expressive_phone), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val titleEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                    AnimatedContent(labels.getOrElse(tab) { "" }, label = "page title",
                        transitionSpec = { fadeIn(titleEffects) togetherWith fadeOut(titleEffects) }) {
                        Text(it, Modifier.semantics { heading() },
                            style = MaterialTheme.typography.displaySmallEmphasized,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
                FilledTonalIconButton(onClick = onSettings) { Symbol(DialerSymbol.Settings, stringResource(R.string.expressive_settings)) }
            }
            }
            AnimatedVisibility(
                visible = tab != 1 && tab != 4 && (!glassStyle || tab != 0 || glassSearch),
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec())
            ) {
                LaunchedEffect(glassStyle, glassSearch, tab) {
                    if (glassStyle && glassSearch && tab == 0) searchFocus.requestFocus()
                }
                TextField(query, onQuery, Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 4.dp).heightIn(min = 56.dp)
                    .then(if (glassStyle) Modifier.focusRequester(searchFocus) else Modifier),
                    textStyle = MaterialTheme.typography.bodyLarge,
                    placeholder = { Text(stringResource(R.string.expressive_search)) },
                    leadingIcon = { Symbol(DialerSymbol.Search) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) {
                        Symbol(DialerSymbol.Close, stringResource(R.string.expressive_clear))
                    } }, singleLine = true, shape = CircleShape,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { dismissSearchInput() }),
                    colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            }
            val pageEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            val pageSpatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
            AnimatedContent(tab, Modifier.weight(1f), transitionSpec = {
                (fadeIn(pageEffects) + slideInHorizontally(pageSpatial) { if (targetState > initialState) it / 8 else -it / 8 }) togetherWith
                    (fadeOut(pageEffects) + slideOutHorizontally(pageSpatial) { if (targetState > initialState) -it / 8 else it / 8 })
            }, label = "page") { page ->
                val contacts = remember(data.people, query, page) {
                    searchPeople(if (page == 2) data.people.filter { it.starred } else data.people, query)
                }
                val displayedContacts = if (page == 2) contacts.distinctBy { it.id } else contacts
                val contactNameGroups = remember(contacts, page, groupContactsByName) {
                    if (page == 3 && groupContactsByName) groupContactsByDisplayName(contacts) else emptyList()
                }
                val dialableQuery = remember(query) {
                    query.trim().takeIf { isDialableSearchQuery(it) }
                }
                when {
                    loading -> ExpressiveLoading(stringResource(R.string.expressive_loading))
                    error -> EmptyDialerState(DialerSymbol.History, stringResource(R.string.expressive_load_failed),
                        stringResource(R.string.expressive_try_again), stringResource(R.string.expressive_retry), onRetry)
                    page == 4 -> VoicemailScreen(onVoicemail, onSettings, onCall = ::placeCall, bottomInset = bottomClearance)
                    page == 0 && !data.callsAllowed && data.calls.none { it.voipPackage != null } ||
                        page in 2..3 && !data.contactsAllowed ->
                        EmptyDialerState(DialerSymbol.People, stringResource(R.string.expressive_permission_title),
                            stringResource(R.string.expressive_permission_body), stringResource(R.string.expressive_continue), onPermissions)
                    page == 1 -> SpeedDialScreen(
                        entries = speedDial,
                        people = data.people,
                        contactsAllowed = data.contactsAllowed,
                        onAssign = onAssignSpeedDial,
                        onRemove = onRemoveSpeedDial,
                        onCall = onCall,
                        bottomInset = bottomClearance
                    )
                    else -> {
                        val listState = rememberLazyListState()
                        val scope = rememberCoroutineScope()
                        val showContactSections = page == 3 && query.isBlank() && displayedContacts.isNotEmpty()
                        val contactSectionIndexMap = remember(contactNameGroups, contacts, groupContactsByName, showContactSections) {
                            if (!showContactSections) emptyMap()
                            else linkedMapOf<String, Int>().apply {
                                var cursor = 2 // create_contact + photo_hint
                                var prev: String? = null
                                if (groupContactsByName) {
                                    contactNameGroups.forEach { group ->
                                        val letter = contactSectionLetter(group.name)
                                        if (letter != prev) {
                                            putIfAbsent(letter, cursor)
                                            cursor++
                                            prev = letter
                                        }
                                        cursor++
                                    }
                                } else {
                                    contacts.forEach { contact ->
                                        val letter = contactSectionLetter(contact.name)
                                        if (letter != prev) {
                                            putIfAbsent(letter, cursor)
                                            cursor++
                                            prev = letter
                                        }
                                        cursor++
                                    }
                                }
                            }
                        }
                        val sectionLetters = remember(contactSectionIndexMap) { contactSectionIndexMap.keys.toList() }
                        val showAlphabetRail = showContactSections && sectionLetters.size >= 3
                        val activeSectionLetter by remember(contactSectionIndexMap) {
                            derivedStateOf {
                                if (contactSectionIndexMap.isEmpty()) null
                                else {
                                    val visible = listState.firstVisibleItemIndex
                                    contactSectionIndexMap.entries.lastOrNull { it.value <= visible }?.key
                                        ?: contactSectionIndexMap.keys.firstOrNull()
                                }
                            }
                        }
                        Box(Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().then(
                                keyboardScrollConnection?.let { Modifier.nestedScroll(it) } ?: Modifier
                            ),
                            contentPadding = PaddingValues(
                                start = 20.dp,
                                end = if (showAlphabetRail) 34.dp else 20.dp,
                                top = 12.dp,
                                bottom = 24.dp + bottomClearance
                            ),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                        if (page == 0) {
                            if (!glassStyle) item(key = "recents_filters") {
                                Row(
                                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ExpressiveChoiceGroup(
                                        values = availableRecentsFilters,
                                        selected = activeFilter,
                                        label = { filter ->
                                            when (filter) {
                                                RecentsFilter.ALL -> stringResource(R.string.expressive_all)
                                                RecentsFilter.INCOMING -> stringResource(R.string.expressive_incoming)
                                                RecentsFilter.OUTGOING -> stringResource(R.string.expressive_outgoing)
                                                RecentsFilter.MISSED -> stringResource(R.string.expressive_missed)
                                                RecentsFilter.VOIP -> stringResource(R.string.expressive_filter_voip)
                                                RecentsFilter.RECORDED -> stringResource(R.string.expressive_filter_recorded)
                                                RecentsFilter.SIM1 -> stringResource(R.string.expressive_sim_number, 1)
                                                RecentsFilter.SIM2 -> stringResource(R.string.expressive_sim_number, 2)
                                            }
                                        },
                                        onSelected = { recentsFilterName = it.name },
                                        scrollable = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (groups.isNotEmpty()) {
                                        FilledTonalIconButton(
                                            onClick = {
                                                selectionMode = !selectionMode
                                                if (!selectionMode) selectedGroupIds = emptySet()
                                            },
                                            modifier = Modifier.size(40.dp),
                                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                                containerColor = if (selectionMode) MaterialTheme.colorScheme.primaryContainer
                                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                contentColor = if (selectionMode) MaterialTheme.colorScheme.onPrimaryContainer
                                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        ) {
                                            Symbol(
                                                if (selectionMode) DialerSymbol.Close else DialerSymbol.Delete,
                                                stringResource(if (selectionMode) R.string.expressive_cancel else R.string.expressive_select_calls),
                                                Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            if (selectionMode && groups.isNotEmpty()) {
                                item(key = "recents_batch_bar") {
                                    val visibleIds = groups.map { it.id }.toSet()
                                    val activeSelected = selectedGroupIds.intersect(visibleIds)
                                    val allSelected = activeSelected.size == visibleIds.size && visibleIds.isNotEmpty()
                                    Surface(
                                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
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
                                                selectedGroupIds = if (allSelected) emptySet() else visibleIds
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
                            if (dialableQuery != null) {
                                item(key = "direct_number_action") {
                                    DirectNumberSearchCard(
                                        number = dialableQuery,
                                        onCall = { placeCall(dialableQuery) },
                                        onMessage = { dismissSearchInput(); onMessage(dialableQuery) },
                                        onWhatsApp = { dismissSearchInput(); onWhatsApp(dialableQuery) },
                                        onSave = { dismissSearchInput(); onAddContact(dialableQuery) }
                                    )
                                }
                            }
                            if (query.isBlank() && activeFilter == RecentsFilter.ALL && pendingReminders.isNotEmpty()) {
                                item(key = "callback_reminders_banner") {
                                    CallbackRemindersBanner(
                                        reminders = pendingReminders,
                                        onCall = { reminder ->
                                            CallbackReminders.cancel(context, reminder)
                                            placeCall(reminder.number)
                                        },
                                        onSnooze = { reminder ->
                                            CallbackReminders.showConfirmation(
                                                context,
                                                CallbackReminders.snooze(context, reminder)
                                            )
                                        },
                                        onCancel = { reminder ->
                                            CallbackReminders.cancel(context, reminder)
                                        }
                                    )
                                }
                            }
                            if (groups.isEmpty() && recentContactMatches.isEmpty() && dialableQuery == null) item {
                                EmptyDialerState(DialerSymbol.History, stringResource(R.string.expressive_no_calls),
                                    stringResource(if (query.isBlank()) R.string.expressive_no_calls_body else R.string.expressive_no_results))
                            }
                            val now = System.currentTimeMillis()
                            val days = groups.map { group ->
                                DateUtils.getRelativeTimeSpanString(group.latest.date, now, DateUtils.DAY_IN_MILLIS).toString()
                            }
                            groups.forEachIndexed { index, group ->
                                val call = group.latest
                                val first = index == 0 || days[index - 1] != days[index]
                                val last = index == groups.lastIndex || days[index + 1] != days[index]
                                if (first) {
                                    item(key = "day_${call.id}") { SectionLabel(days[index]) }
                                }
                                item(key = group.id) {
                                    RecentCallCard(group, expanded = expandedGroup == group.id,
                                        onExpand = { expandedGroup = if (expandedGroup == group.id) null else group.id },
                                        onActions = { recent = group }, onHistory = { history = call },
                                        onRecordings = {
                                            if (call.voipPackage != null) context.startActivity(
                                                Intent(context, VoipRecordingsActivity::class.java))
                                            else showRecordings(call.name.ifBlank { call.number }, call.number)
                                        },
                                        onCall = {
                                            dismissSearchInput()
                                            if (call.voipPackage != null) callVoipContact(call, false)
                                            else onCall(call.number)
                                        },
                                        onWhatsAppCall = { targetCall, video ->
                                            dismissSearchInput()
                                            callVoipContact(targetCall, video)
                                        },
                                        onWhatsAppMessage = { targetCall ->
                                            dismissSearchInput()
                                            messageVoipContact(targetCall)
                                        },
                                        onRequestDelete = { delete = group },
                                        onDelete = { completed -> onDelete(group.calls, completed) },
                                        onCallLongClick = if (simOptions.size > 1 && call.callable) ({ openQuickSimFor(call.number) }) else null,
                                        selectionMode = selectionMode,
                                        selected = group.id in selectedGroupIds,
                                        onToggleSelect = {
                                            selectedGroupIds = if (group.id in selectedGroupIds) {
                                                selectedGroupIds - group.id
                                            } else {
                                                selectedGroupIds + group.id
                                            }
                                        },
                                        first = first, last = last, glassStyle = glassStyle,
                                        modifier = Modifier.animateItem(placementSpec = null))
                                }
                            }
                            if (recentContactMatches.isNotEmpty()) {
                                item(key = "search_contacts_label") { SectionLabel(stringResource(R.string.expressive_contacts)) }
                                itemsIndexed(recentContactMatches, key = { _, it -> "search_contact_${it.id}:${it.number}" }) { index, contact ->
                                    ContactRow(contact, onClick = { dismissSearchInput(); person = contact },
                                        onCall = { placeCall(contact.number) },
                                        onCallLongClick = if (simOptions.size > 1) ({ openQuickSimFor(contact.number) }) else null,
                                        query = query,
                                        shape = dialerGroupedShape(index == 0, index == recentContactMatches.lastIndex),
                                        modifier = Modifier.animateItem(placementSpec = null))
                                }
                            }
                        } else {
                            if (page == 3 && dialableQuery != null) {
                                item(key = "contacts_direct_number_action") {
                                    DirectNumberSearchCard(
                                        number = dialableQuery,
                                        onCall = { placeCall(dialableQuery) },
                                        onMessage = { dismissSearchInput(); onMessage(dialableQuery) },
                                        onWhatsApp = { dismissSearchInput(); onWhatsApp(dialableQuery) },
                                        onSave = { dismissSearchInput(); onAddContact(dialableQuery) }
                                    )
                                }
                            }
                            if (page == 3) item {
                                TextButton(onClick = { onAddContact("") }) {
                                    Symbol(DialerSymbol.Add); Text(stringResource(R.string.expressive_create_contact), Modifier.padding(start = 12.dp))
                                }
                            }
                            if (page == 3 && query.isBlank()) item {
                                Text(stringResource(R.string.expressive_photo_hint), Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (displayedContacts.isEmpty() && dialableQuery == null) item {
                                EmptyDialerState(if (page == 2) DialerSymbol.Star else DialerSymbol.People,
                                    stringResource(if (page == 2) R.string.expressive_no_favorites else R.string.expressive_no_contacts),
                                    stringResource(if (query.isNotBlank()) R.string.expressive_no_results else if (page == 2) R.string.expressive_favorites_body else R.string.expressive_contacts_body))
                            }
                            if (page == 2) {
                                items(displayedContacts.chunked(2), key = { row -> "favorite_${row.first().id}" }) { row ->
                                    Row(Modifier.fillMaxWidth().animateItem().padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        row.forEach { contact ->
                                            Surface(Modifier.weight(1f), shape = RoundedCornerShape(24.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                contentColor = MaterialTheme.colorScheme.onSurface) {
                                                Column(Modifier.fillMaxWidth().combinedClickable(
                                                    onClick = { person = contact }, onLongClick = { person = contact }).padding(16.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                    ContactAvatar(contact.name, Modifier.size(64.dp), number = contact.number)
                                                    Text(contact.name, style = MaterialTheme.typography.titleMediumEmphasized,
                                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                    FilledTonalIconButton(onClick = { placeCall(contact.number) }) {
                                                        Symbol(DialerSymbol.Phone, stringResource(R.string.expressive_call_person, contact.name))
                                                    }
                                                }
                                            }
                                        }
                                        if (row.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            } else if (page == 3 && groupContactsByName) {
                                val letters = if (showContactSections) {
                                    contactNameGroups.map { contactSectionLetter(it.name) }
                                } else emptyList()
                                contactNameGroups.forEachIndexed { index, group ->
                                    val first = if (showContactSections) index == 0 || letters[index - 1] != letters[index] else index == 0
                                    val last = if (showContactSections) index == contactNameGroups.lastIndex || letters[index + 1] != letters[index] else index == contactNameGroups.lastIndex
                                    if (showContactSections && first) {
                                        val letter = letters[index]
                                        item(key = "contact_section_${letter}_$index") { SectionLabel(letter) }
                                    }
                                    val itemKey = if (group.name.isNotBlank()) "contact_name:${group.name}" else "unnamed_contact:$index"
                                    item(key = itemKey) {
                                    val shape = dialerGroupedShape(first, last)
                                    if (group.people.size == 1) {
                                        val contact = group.people.first()
                                        ContactRow(contact, onClick = { dismissSearchInput(); person = contact },
                                            onCall = { placeCall(contact.number) },
                                            onCallLongClick = if (simOptions.size > 1) ({ openQuickSimFor(contact.number) }) else null,
                                            query = query,
                                            shape = shape,
                                            modifier = Modifier.animateItem(placementSpec = null))
                                    } else {
                                        val highlight = MaterialTheme.colorScheme.primary
                                        Surface(modifier = Modifier.animateItem(placementSpec = null),
                                            shape = shape,
                                            color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                            Column(Modifier.fillMaxWidth()) {
                                                Row(Modifier.fillMaxWidth()
                                                    .combinedClickable(
                                                        onClick = { dismissSearchInput(); person = group.people.first() },
                                                        onLongClick = { dismissSearchInput(); person = group.people.first() }
                                                    )
                                                    .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically) {
                                                    ContactAvatar(group.name, number = group.people.first().number)
                                                    Text(highlightedSearchText(group.name, query, highlight), Modifier.weight(1f).padding(horizontal = 12.dp),
                                                        style = MaterialTheme.typography.titleMediumEmphasized,
                                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                group.people.forEach { contact ->
                                                    key(contact.id, contact.number) {
                                                        SwipeToCallContainer(
                                                            enabled = contact.number.isNotBlank(),
                                                            shape = RoundedCornerShape(16.dp),
                                                            onCall = { placeCall(contact.number) }
                                                        ) {
                                                            Row(Modifier.fillMaxWidth()
                                                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                                                .combinedClickable(
                                                                    onClick = { dismissSearchInput(); person = contact },
                                                                    onLongClick = { dismissSearchInput(); person = contact }
                                                                )
                                                                .padding(start = 14.dp, end = 14.dp),
                                                                verticalAlignment = Alignment.CenterVertically) {
                                                                Text(highlightedSearchText(contact.number, query, highlight), Modifier.weight(1f).padding(horizontal = 12.dp),
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                                CallIconActionButton(
                                                                    onClick = { placeCall(contact.number) },
                                                                    onLongClick = if (simOptions.size > 1) ({ openQuickSimFor(contact.number) }) else null,
                                                                    enabled = contact.number.isNotBlank(),
                                                                    contentDescription = stringResource(R.string.expressive_call_person, group.name)
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                Spacer(Modifier.height(8.dp))
                                            }
                                        }
                                    }
                                    }
                                }
                            } else {
                                val letters = if (showContactSections) {
                                    contacts.map { contactSectionLetter(it.name) }
                                } else emptyList()
                                contacts.forEachIndexed { index, contact ->
                                    val first = if (showContactSections) index == 0 || letters[index - 1] != letters[index] else index == 0
                                    val last = if (showContactSections) index == contacts.lastIndex || letters[index + 1] != letters[index] else index == contacts.lastIndex
                                    if (showContactSections && first) {
                                        val letter = letters[index]
                                        item(key = "contact_flat_section_${letter}_$index") { SectionLabel(letter) }
                                    }
                                    item(key = "${contact.id}:${contact.number}") {
                                        ContactRow(contact, onClick = { dismissSearchInput(); person = contact },
                                            onCall = { placeCall(contact.number) },
                                            onCallLongClick = if (simOptions.size > 1) ({ openQuickSimFor(contact.number) }) else null,
                                            query = query,
                                            shape = dialerGroupedShape(first, last),
                                            modifier = Modifier.animateItem(placementSpec = null))
                                    }
                                }
                            }
                        }
                        }
                        if (showAlphabetRail) {
                            ContactsAlphabetRail(
                                letters = sectionLetters,
                                activeLetter = activeSectionLetter,
                                onSelectLetter = { letter ->
                                    val target = contactSectionIndexMap[letter]
                                    if (target != null) {
                                        scope.launch { listState.scrollToItem(target) }
                                    }
                                },
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 4.dp, bottom = bottomClearance / 2)
                            )
                        }
                        }
                    }
                }
            }
        }
    }
    var selectedDialpadSim by remember { mutableStateOf<PhoneAccountHandle?>(null) }
    LaunchedEffect(simOptions) {
        if (selectedDialpadSim != null && simOptions.none { it.handle == selectedDialpadSim }) {
            selectedDialpadSim = null
        }
    }
    if (keypad) DialpadSheet(data.people, speedDial, digits, bottomDialpadBackspace,
        onDismiss = { onKeypad(false) }, onDigits = onDigits,
        onCall = { number, handle ->
            if (onCallWithSim != null) onCallWithSim(number, handle) else onCall(number)
        },
        onVoicemail = onVoicemail, onAddContact = onAddContact, onSpeedDial = onSpeedDial,
        onSipCall = onSipCall,
        simOptions = simOptions,
        selectedSim = selectedDialpadSim,
        onSelectSim = { selectedDialpadSim = it })
    person?.let { selected ->
        val updated = data.people.firstOrNull { it.id == selected.id && it.number == selected.number } ?: selected
        NumberActionsDialog(updated.name, updated.number, updated.starred, true,
            onDismiss = { person = null }, onCall = { person = null; onCall(updated.number) },
            onVideo = { person = null; onVideo(updated.number) }, onMessage = { person = null; onMessage(updated.number) },
            onWhatsApp = { person = null; onWhatsApp(updated.number) },
            onWhatsAppCall = { person = null; onWhatsAppCall?.invoke(updated.number, false) },
            onWhatsAppVideo = { person = null; onWhatsAppCall?.invoke(updated.number, true) },
            onFavorite = { onStar(updated) }, onCopy = { onCopy(updated.number); person = null },
            onShare = { person = null; onShare(updated.number) }, onEdit = { person = null; onEditContact(updated) },
            onPhoto = { onPhoto(updated.number) }, onRemovePhoto = { onRemovePhoto(updated.number) },
            onBackground = { onBackground(updated.number) }, onRemoveBackground = { onRemoveBackground(updated.number) },
            onRecordings = { showRecordings(updated.name, updated.number) },
            simOptions = simOptions,
            contactId = updated.id,
            onRingtone = { person = null; onRingtone(updated) })
    }
    history?.let { selected -> NumberCallHistory(selected, data.calls, onDismiss = { history = null },
        onRecordings = { showRecordings(selected.name.ifBlank { selected.number }, selected.number) }) }
    recordingNumber?.let { number -> key(number) {
        NumberCallRecordings(recordingName, number, onDismiss = { recordingNumber = null },
            onAutoRecording = { enabled, completed -> onAutoRecording(number, enabled, completed) })
    } }
    recent?.let { selectedGroup ->
        val selected = selectedGroup.latest
        val contact = data.people.firstOrNull { PhoneNumberUtils.compare(it.number, selected.number) }
        val resolvedNumber = if (selected.number.isNotBlank()) selected.number
            else (selected.voipContactUri?.takeIf { it.startsWith("tel:") }?.removePrefix("tel:").orEmpty())
        if (selected.callable) NumberActionsDialog(selected.displayName(), selected.number, contact?.starred == true, contact != null,
            onDismiss = { recent = null }, onCall = { recent = null; onCall(selected.number) },
            onVideo = { recent = null; onVideo(selected.number) }, onMessage = { recent = null; onMessage(selected.number) },
            onWhatsApp = { recent = null; onWhatsApp(selected.number) },
            onWhatsAppCall = { recent = null; onWhatsAppCall?.invoke(selected.number, false) },
            onWhatsAppVideo = { recent = null; onWhatsAppCall?.invoke(selected.number, true) },
            onFavorite = { if (contact != null) onStar(contact) else { recent = null; onAddContact(selected.number) } },
            onCopy = { onCopy(selected.number); recent = null }, onShare = { recent = null; onShare(selected.number) },
            onEdit = { recent = null; if (contact != null) onEditContact(contact) else onAddContact(selected.number) },
            onPhoto = { onPhoto(selected.number) }, onRemovePhoto = { onRemovePhoto(selected.number) },
            onBackground = { onBackground(selected.number) }, onRemoveBackground = { onRemoveBackground(selected.number) },
            onRemind = { recent = null; remind = selected },
            onRecordings = { showRecordings(selected.name.ifBlank { selected.number }, selected.number) },
            onDelete = { delete = selectedGroup; recent = null },
            simOptions = simOptions,
            contactId = contact?.id,
            onRingtone = contact?.let { c -> ({ recent = null; onRingtone(c) }) })
        else if (selected.voipPackage != null) NumberActionsDialog(selected.displayName(), resolvedNumber.ifBlank { selected.name }, contact?.starred == true, contact != null,
            onDismiss = { recent = null }, onCall = { recent = null; callVoipContact(selected, false) },
            onVideo = { recent = null; callVoipContact(selected, true) }, onMessage = { recent = null; messageVoipContact(selected) },
            onWhatsApp = { recent = null; messageVoipContact(selected) },
            onWhatsAppCall = { recent = null; callVoipContact(selected, false) },
            onWhatsAppVideo = { recent = null; callVoipContact(selected, true) },
            onFavorite = { if (contact != null) onStar(contact) else if (resolvedNumber.isNotBlank()) { recent = null; onAddContact(resolvedNumber) } },
            onCopy = { onCopy(resolvedNumber.ifBlank { selected.name }); recent = null }, onShare = { recent = null; onShare(resolvedNumber.ifBlank { selected.name }) },
            onEdit = { recent = null; if (contact != null) onEditContact(contact) else if (resolvedNumber.isNotBlank()) onAddContact(resolvedNumber) },
            onPhoto = { if (resolvedNumber.isNotBlank()) onPhoto(resolvedNumber) }, onRemovePhoto = { if (resolvedNumber.isNotBlank()) onRemovePhoto(resolvedNumber) },
            onRecordings = { showRecordings(selected.name.ifBlank { selected.number }, selected.number) },
            onDelete = { delete = selectedGroup; recent = null })
        else AlertDialog(onDismissRequest = { recent = null }, title = { Text(selected.displayName()) },
            text = { Text(selected.typeLabel()) }, confirmButton = {
                TextButton(onClick = { delete = selectedGroup; recent = null }) { Text(stringResource(R.string.expressive_delete_history)) }
            }, dismissButton = { TextButton(onClick = { recent = null }) { Text(stringResource(R.string.expressive_cancel)) } })
    }
    quickSimNumber?.let { targetNumber ->
        if (simOptions.size > 1) {
            DialerModalBottomSheet(onDismissRequest = { quickSimNumber = null }) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
                    Text(
                        stringResource(R.string.expressive_quick_sim_title),
                        Modifier.padding(bottom = 4.dp),
                        style = MaterialTheme.typography.headlineSmallEmphasized
                    )
                    Text(
                        targetNumber,
                        Modifier.padding(bottom = 16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        simOptions.forEachIndexed { index, option ->
                            Surface(
                                onClick = {
                                    quickSimNumber = null
                                    if (onCallWithSim != null) onCallWithSim(targetNumber, option.handle)
                                    else onCall(targetNumber)
                                },
                                shape = dialerGroupedShape(index == 0, index == simOptions.lastIndex),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                        .padding(horizontal = 18.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Symbol(DialerSymbol.Sim)
                                    Text(
                                        option.label,
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Symbol(DialerSymbol.Phone, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    postCallEvent?.let { event ->
        val matchedContact = remember(event.number, data.people) {
            data.people.firstOrNull { PhoneNumberUtils.compare(it.number, event.number) }
        }
        val displayName = matchedContact?.name?.takeIf { it.isNotBlank() } ?: event.number
        PostCallSummarySheet(
            event = event,
            contact = matchedContact,
            onDismiss = onDismissPostCall,
            onCall = { onDismissPostCall(); placeCall(event.number) },
            onMessage = { onDismissPostCall(); onMessage(event.number) },
            onWhatsApp = { onDismissPostCall(); onWhatsApp(event.number) },
            onSaveContact = { onDismissPostCall(); onAddContact(event.number) },
            onRemind = {
                onDismissPostCall()
                remind = RecentCall(
                    id = 0L,
                    name = displayName,
                    number = event.number,
                    date = event.disconnectTimeMillis,
                    duration = event.durationSeconds,
                    type = if (event.isIncoming) Calls.INCOMING_TYPE else Calls.OUTGOING_TYPE,
                    presentation = Calls.PRESENTATION_ALLOWED
                )
            },
            onRecordings = {
                onDismissPostCall()
                showRecordings(displayName, event.number)
            }
        )
    }
    remind?.let { selected ->
        val name = selected.displayName()
        CallbackReminderSheet(name,
            remember(selected) { CallbackReminders.findPending(context, selected.number) },
            onPick = { time ->
                CallbackReminders.showConfirmation(context,
                    CallbackReminders.schedule(context, selected.number, name, time))
                remind = null
            },
            onCancelReminder = { CallbackReminders.cancelForNumber(context, selected.number); remind = null },
            onDismiss = { remind = null })
    }
    delete?.let { selected -> AlertDialog(onDismissRequest = { delete = null },
        title = { Text(stringResource(R.string.expressive_delete_call)) },
        text = { Text(stringResource(R.string.expressive_delete_group_body)) },
        confirmButton = { TextButton(onClick = { onDelete(selected.calls) {}; delete = null }) { Text(stringResource(R.string.expressive_delete)) } },
        dismissButton = { TextButton(onClick = { delete = null }) { Text(stringResource(R.string.expressive_cancel)) } }) }
    if (confirmBatchDelete) {
        val targetGroups = groups.filter { it.id in selectedGroupIds }
        val targetCalls = targetGroups.flatMap { it.calls }
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            icon = { Symbol(DialerSymbol.Delete) },
            iconContentColor = MaterialTheme.colorScheme.error,
            title = { Text(stringResource(R.string.expressive_delete_selected_title)) },
            text = { Text(stringResource(R.string.expressive_delete_selected_body, targetCalls.size)) },
            confirmButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        confirmBatchDelete = false
                        if (targetCalls.isNotEmpty()) {
                            onDelete(targetCalls) { success ->
                                if (success) {
                                    selectionMode = false
                                    selectedGroupIds = emptySet()
                                }
                            }
                        } else {
                            selectionMode = false
                            selectedGroupIds = emptySet()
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

@Composable
private fun SwipeToCallContainer(
    enabled: Boolean,
    shape: Shape,
    onCall: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val swipe = rememberSpringSwipeState()
    val currentCall by rememberUpdatedState(onCall)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().clip(shape)) {
        val threshold = with(density) { (maxWidth * .3f).coerceIn(72.dp, 112.dp).toPx() }
        val direction = swipeDirection(swipe.distance, threshold, positiveEnabled = enabled, negativeEnabled = false)
        LaunchedEffect(direction) {
            if (swipe.dragging && direction != 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        val progress = (abs(swipe.offset) / threshold).coerceIn(0f, 1f)
        val actionScale by animateFloatAsState(if (direction != 0) 1.08f else .9f,
            MaterialTheme.motionScheme.fastSpatialSpec(), label = "contact swipe feedback")
        if (progress > 0f && swipe.offset > 0f && enabled) {
            Surface(
                Modifier.matchParentSize(),
                shape = shape,
                color = AnswerGreen,
                contentColor = Color.White
            ) {
                Box(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                    Column(
                        Modifier.align(AbsoluteAlignment.CenterLeft)
                            .graphicsLayer { alpha = progress; scaleX = actionScale; scaleY = actionScale }
                            .clearAndSetSemantics {},
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Symbol(DialerSymbol.Phone)
                        Text(stringResource(R.string.expressive_call), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        Box(
            Modifier.fillMaxWidth()
                .springSwipe(
                    swipe,
                    Orientation.Horizontal,
                    threshold,
                    enabled = enabled,
                    positiveEnabled = enabled,
                    negativeEnabled = false
                ) { action, velocity ->
                    swipe.settle(velocity = velocity)
                    if (action == 1) currentCall()
                }
                .graphicsLayer { translationX = swipe.offset }
        ) {
            content()
        }
    }
}

@Composable
private fun DirectNumberSearchCard(
    number: String,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onWhatsApp: () -> Unit,
    onSave: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    Modifier.size(44.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Symbol(DialerSymbol.Phone)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.expressive_search_call_number, number),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        stringResource(R.string.expressive_search_direct_actions),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onCall,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Symbol(DialerSymbol.Phone, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.expressive_call), maxLines = 1)
                }
                FilledTonalButton(onClick = onMessage) {
                    Symbol(DialerSymbol.Message, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.expressive_message), maxLines = 1)
                }
                FilledTonalButton(onClick = onWhatsApp) {
                    Text("WhatsApp", maxLines = 1)
                }
                FilledTonalIconButton(onClick = onSave, modifier = Modifier.size(40.dp)) {
                    Symbol(DialerSymbol.Add, stringResource(R.string.expressive_create_contact))
                }
            }
        }
    }
}

@Composable
internal fun CallIconActionButton(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    enabled: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .combinedClickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick?.let { longAction ->
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        longAction()
                    }
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Symbol(
            DialerSymbol.Phone,
            contentDescription,
            Modifier.size(24.dp)
        )
    }
}

@Composable
private fun ContactRow(
    contact: Person, onClick: () -> Unit, onCall: () -> Unit,
    onCallLongClick: (() -> Unit)? = null,
    query: String = "",
    shape: Shape = RoundedCornerShape(24.dp), modifier: Modifier = Modifier
) {
    val canCall = contact.number.isNotBlank()
    val highlight = MaterialTheme.colorScheme.primary
    SwipeToCallContainer(enabled = canCall, shape = shape, onCall = onCall, modifier = modifier) {
        Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Row(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onClick).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                ContactAvatar(contact.name, number = contact.number)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(highlightedSearchText(contact.name, query, highlight), style = MaterialTheme.typography.titleMediumEmphasized,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(highlightedSearchText(contact.number, query, highlight), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                CallIconActionButton(
                    onClick = onCall,
                    onLongClick = onCallLongClick,
                    enabled = canCall,
                    contentDescription = stringResource(R.string.expressive_call_person, contact.name)
                )
            }
        }
    }
}

@Composable
internal fun RecentCall.displayName(): String = when (presentation) {
    Calls.PRESENTATION_RESTRICTED -> stringResource(R.string.expressive_private_number)
    Calls.PRESENTATION_PAYPHONE -> stringResource(R.string.expressive_payphone)
    Calls.PRESENTATION_UNKNOWN, Calls.PRESENTATION_UNAVAILABLE -> stringResource(R.string.expressive_unknown)
    else -> name.ifBlank { number.ifBlank { stringResource(R.string.expressive_unknown) } }
}
@Composable
internal fun RecentCall.typeLabel(): String = stringResource(if (voipPackage != null) R.string.voip_app_call else when (type) {
    Calls.OUTGOING_TYPE -> R.string.expressive_outgoing
    Calls.MISSED_TYPE -> R.string.expressive_missed
    Calls.REJECTED_TYPE -> R.string.expressive_declined
    Calls.BLOCKED_TYPE -> R.string.expressive_blocked
    else -> R.string.expressive_incoming
})
@Composable
fun SectionLabel(text: String) = Text(text,
    Modifier.padding(start = 8.dp, top = 20.dp, bottom = 8.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary)
@Composable
fun EmptyDialerState(icon: DialerSymbol, title: String, body: String, action: String? = null, onClick: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DialerEmblem(icon, Modifier.size(88.dp))
        Text(title, style = MaterialTheme.typography.titleLargeEmphasized,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) FilledTonalButton(onClick) { Text(action) }
    }
}
@Composable
fun DetailHeader(name: String, number: String) {
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ContactAvatar(name, large = true, number = number)
        Text(name, style = MaterialTheme.typography.headlineLargeEmphasized, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (number.isNotBlank() && number != name) Text(number, style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
fun DetailAction(icon: DialerSymbol, title: String, modifier: Modifier, selected: Boolean = false, onClick: () -> Unit) {
    ExpressiveTile(onClick, modifier, selected) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Symbol(icon); Text(title, style = if (selected) MaterialTheme.typography.labelMediumEmphasized
                else MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
@Composable
fun DialerKeypad(
    onDigit: (String) -> Unit,
    onLongDigit: (String) -> Unit = onDigit,
    speedDialHints: Map<String, String> = emptyMap()
) {
    val context = LocalContext.current
    val view = LocalView.current
    val tones = rememberDialpadTones()
    val hapticStyle = remember(context) {
        PreferenceManager.getDefaultSharedPreferences(context)
            .getString("dialpad_haptic_style", "default") ?: "default"
    }
    fun triggerKeyHaptic() {
        when (hapticStyle) {
            "off" -> Unit
            "crisp" -> view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            "soft" -> view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            else -> view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }
    val keys = listOf("1" to "", "2" to "ABC", "3" to "DEF", "4" to "GHI", "5" to "JKL", "6" to "MNO",
        "7" to "PQRS", "8" to "TUV", "9" to "WXYZ", "*" to "", "0" to "+", "#" to "")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        keys.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (digit, letters) ->
                    val speedHint = speedDialHints[digit]?.takeIf { it.isNotBlank() }
                    ExpressiveTile(onClick = { triggerKeyHaptic(); tones.play(digit); onDigit(digit) },
                        onLongClick = { triggerKeyHaptic(); tones.play(digit); onLongDigit(digit) },
                        highlightOnPress = true,
                        performHaptic = false,
                        restingRadius = 52.dp,
                        pressedRadius = 18.dp,
                        modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(digit, style = MaterialTheme.typography.headlineLargeEmphasized)
                            if (speedHint != null) {
                                Text(
                                    speedHint,
                                    style = MaterialTheme.typography.labelSmallEmphasized,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    letters.ifBlank { " " },
                                    style = MaterialTheme.typography.labelSmall,
                                    letterSpacing = 1.5.sp,
                                    color = LocalContentColor.current.copy(alpha = .7f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
