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

import android.Manifest
import android.app.Activity
import android.content.*
import android.database.ContentObserver
import android.media.RingtoneManager
import android.net.Uri
import android.os.*
import android.provider.CallLog.Calls
import com.android.dialer.voip.VoipCalls
import com.android.dialer.voip.VoipNotificationListener
import com.android.dialer.voip.VoipCallHistory
import com.android.dialer.voip.VoipContacts
import kotlinx.coroutines.flow.collect
import android.provider.ContactsContract
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.android.dialer.R
import com.android.dialer.callrecord.CallRecordingPreferences
import com.android.dialer.callintent.CallInitiationType
import com.android.dialer.callintent.CallIntentBuilder
import com.android.dialer.location.GeoUtil
import com.android.dialer.main.MainActivityPeer
import com.android.dialer.main.impl.MainActivity
import com.android.dialer.precall.PreCall
import com.android.dialer.sip.SipAccounts
import com.android.dialer.sip.SipDialDialog
import com.android.dialer.dialpadview.SpecialCharSequenceMgr
import kotlinx.coroutines.*

class ExpressiveMainActivityPeer(private val activity: MainActivity) : MainActivityPeer {
    private val repository = DialerRepository(activity)
    private val speedDialStore = SpeedDialStore(activity)
    private var data by mutableStateOf(DialerData())
    private var loading by mutableStateOf(true)
    private var error by mutableStateOf(false)
    private var tab by mutableIntStateOf(0)
    private var query by mutableStateOf("")
    private var digits by mutableStateOf("")
    private var keypad by mutableStateOf(false)
    private var sipAvailable by mutableStateOf(false)
    private var sipTarget by mutableStateOf<String?>(null)
    private var compactFloatingBar by mutableStateOf(false)
    private var floatingBarBlur by mutableStateOf(false)
    private var hideKeyboardOnScroll by mutableStateOf(true)
    private var groupContactsByName by mutableStateOf(true)
    private var bottomDialpadBackspace by mutableStateOf(true)
    private var hiddenNavItems by mutableStateOf<Set<String>>(emptySet())
    private var speedDial by mutableStateOf<Map<Int, SpeedDialEntry>>(emptyMap())
    private var simOptions by mutableStateOf<List<SimOption>>(emptyList())
    private var postCallEvent by mutableStateOf<PostCallEvent?>(null)
    private var job: Job? = null
    private var observing = false
    private var photoNumber: String? = null
    private val photos = CallerPhotoStore(activity)
    private var pendingWrite: (suspend () -> Unit)? = null
    private var pendingWriteResult: ((Boolean) -> Unit)? = null
    private val writePermission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingWrite
        val completed = pendingWriteResult ?: {}
        pendingWrite = null
        pendingWriteResult = null
        if (granted && action != null) mutate(action, completed)
        else { if (!granted) fail(permissionDenied = true); completed(false) }
    }
    private val photoPicker = activity.registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val number = photoNumber
        photoNumber = null
        if (uri != null && number != null) activity.lifecycleScope.launch {
            try { photos.save(number, uri) }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { Toast.makeText(activity, R.string.expressive_photo_failed, Toast.LENGTH_LONG).show() }
        }
    }
    private var backgroundNumber: String? = null
    private var ringtoneContactId: Long? = null
    private val contactBackgroundStore by lazy { ContactBackgroundStore(activity) }
    private val ringtonePicker = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val contactId = ringtoneContactId
        ringtoneContactId = null
        if (result.resultCode == Activity.RESULT_OK && contactId != null) {
            val picked = result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            write(Manifest.permission.WRITE_CONTACTS) {
                withContext(Dispatchers.IO) {
                    val values = ContentValues().apply {
                        put(ContactsContract.Contacts.CUSTOM_RINGTONE, picked?.toString())
                    }
                    activity.contentResolver.update(
                        ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId),
                        values,
                        null,
                        null
                    )
                }
                Toast.makeText(activity, R.string.expressive_contact_ringtone_saved, Toast.LENGTH_SHORT).show()
            }
        }
    }
    private val backgroundPicker = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val number = backgroundNumber
        backgroundNumber = null
        if (uri != null && number != null) activity.lifecycleScope.launch {
            try {
                val mimeType = activity.contentResolver.getType(uri)
                contactBackgroundStore.save(number, uri, mimeType)
                Toast.makeText(activity, R.string.expressive_contact_background_set_success, Toast.LENGTH_SHORT).show()
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) { Toast.makeText(activity, R.string.expressive_contact_background_set_failed, Toast.LENGTH_LONG).show() }
        }
    }
    private var voipHistoryJob: Job? = null
    private var incomingVoipJob: Job? = null
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { refresh() }
    }
    private val permissions = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }
    override fun onActivityCreate(saveInstanceState: Bundle?) {
        activity.supportActionBar?.hide()
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        activity.window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        floatingBarBlur = PreferenceManager.getDefaultSharedPreferences(activity)
            .getBoolean("floating_bar_blur", false)
        compactFloatingBar = PreferenceManager.getDefaultSharedPreferences(activity)
            .getBoolean("compact_floating_bar", false)
        hiddenNavItems = PreferenceManager.getDefaultSharedPreferences(activity)
            .getStringSet("hidden_nav_items", emptySet()) ?: emptySet()
        if (saveInstanceState != null) {
            photoNumber = saveInstanceState.getString("expressive.photo_number")
            backgroundNumber = saveInstanceState.getString("expressive.background_number")
            tab = saveInstanceState.getInt("expressive.tab").coerceIn(0, 4)
            query = saveInstanceState.getString("expressive.query", "")
            digits = saveInstanceState.getString("expressive.digits", "")
            keypad = saveInstanceState.getBoolean("expressive.keypad")
            sipTarget = saveInstanceState.getString("expressive.sip_target")
        } else onNewIntent(activity.intent)
        if (isTabHidden(tab)) tab = defaultTab()
        speedDial = speedDialStore.load()
        activity.setContentView(ComposeView(activity).apply {
            id = R.id.expressive_main
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                DialerExpressiveTheme {
                    DialerHome(data, loading, error, tab, query, digits, keypad,
                        compactFloatingBar = compactFloatingBar,
                        hideKeyboardOnScroll = hideKeyboardOnScroll,
                        groupContactsByName = groupContactsByName,
                        bottomDialpadBackspace = bottomDialpadBackspace,
                        hiddenNavItems = hiddenNavItems,
                        floatingBarBlur = floatingBarBlur,
                        onTab = { tab = it; query = "" }, onQuery = { query = it },
                        onDigits = { updateDigits(it) }, onKeypad = { keypad = it },
                        onSipCall = if (sipAvailable) ({ target -> sipTarget = target }) else null,
                        simOptions = simOptions,
                        onCallWithSim = { number, handle -> call(number, accountHandle = handle) },
                        postCallEvent = postCallEvent,
                        onDismissPostCall = { postCallEvent = null },
                        onCall = { call(it) }, onVideo = { call(it, true) }, onVoicemail = { voicemail() },
                        onPermissions = { permissions.launch(arrayOf(Manifest.permission.READ_CONTACTS,
                            Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_PHONE_STATE,
                            Manifest.permission.CALL_PHONE, Manifest.permission.POST_NOTIFICATIONS)) },
                        onRetry = { refresh() }, onStar = { person -> write(Manifest.permission.WRITE_CONTACTS) { repository.setStarred(person) } },
                        speedDial = speedDial,
                        onAssignSpeedDial = { key, entry ->
                            speedDialStore.assign(key, entry)
                            speedDial = speedDialStore.load()
                        },
                        onRemoveSpeedDial = { key ->
                            speedDialStore.remove(key)
                            speedDial = speedDialStore.load()
                        },
                        onSpeedDial = { key ->
                            val entry = speedDial[key]
                            if (entry == null) {
                                Toast.makeText(
                                    activity,
                                    activity.getString(R.string.expressive_speed_dial_unassigned_key, key),
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                call(entry.number)
                            }
                        },
                        onDelete = { calls, completed ->
                            if (calls.all { it.voipPackage != null }) mutate({ repository.deleteCalls(calls) }, completed)
                            else write(Manifest.permission.WRITE_CALL_LOG, completed) { repository.deleteCalls(calls) }
                        },
                        onAddContact = { number -> launch(Intent(Intent.ACTION_INSERT_OR_EDIT).apply {
                            type = ContactsContract.Contacts.CONTENT_ITEM_TYPE
                            putExtra(ContactsContract.Intents.Insert.PHONE, number)
                        }) },
                        onMessage = { number -> launch(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))) },
                        onWhatsApp = { number -> openWhatsApp(number) },
                        onWhatsAppCall = { number, video -> VoipContacts.callWhatsApp(activity, number, video) },
                        onCopy = { number -> activity.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.expressive_phone), number)) },
                        onShare = { number -> launch(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, number)
                        }, activity.getString(R.string.expressive_share_number))) },
                        onEditContact = { person -> launch(Intent(Intent.ACTION_EDIT, person.uri)) },
                        onPhoto = { number -> photoNumber = number; photoPicker.launch("image/*") },
                        onRemovePhoto = { number -> mutate(action = { photos.remove(number) }) },
                        onBackground = { number -> backgroundNumber = number; backgroundPicker.launch(arrayOf("image/*", "video/*")) },
                        onRemoveBackground = { number -> activity.lifecycleScope.launch {
                            contactBackgroundStore.remove(number)
                            Toast.makeText(activity, R.string.expressive_contact_background_removed, Toast.LENGTH_SHORT).show()
                        } },
                        onRingtone = { person -> openRingtonePicker(person) },
                        onAutoRecording = { number, enabled, completed ->
                            val action: suspend () -> Unit = {
                                withContext(Dispatchers.IO) {
                                    CallRecordingPreferences.setEnabled(activity, number, enabled)
                                }
                            }
                            if (enabled) write(Manifest.permission.RECORD_AUDIO, completed, action)
                            else mutate(action, completed)
                        },
                        onSettings = { launch(Intent(activity, ExpressiveSettingsActivity::class.java)) })
                    sipTarget?.let { target ->
                        key(target) { SipDialDialog(target) { sipTarget = null } }
                    }
                }
            }
        })
    }
    private fun updateDigits(value: String): String {
        digits = sanitizeDialpadNumber(value)
        if (!SipAccounts.isAddress(digits) && (digits.endsWith('#') || digits.endsWith('*')) &&
            SpecialCharSequenceMgr.handleChars(activity, digits, null)) digits = ""
        return digits
    }
    private fun call(number: String, video: Boolean = false, accountHandle: PhoneAccountHandle? = null) {
        if (number.isBlank()) return
        if (SipAccounts.isAddress(number.trim())) {
            sipTarget = number.trim()
            return
        }
        val preferred = accountHandle ?: PreferredSimStore.getPreferredSim(activity, number)
        PreCall.start(
            activity,
            CallIntentBuilder(number, CallInitiationType.Type.DIALPAD)
                .setIsVideoCall(video)
                .setPhoneAccountHandle(preferred)
        )
    }
    private fun voicemail() {
        PreCall.start(activity, CallIntentBuilder.forVoicemail(CallInitiationType.Type.VOICEMAIL_LOG))
    }
    private fun openRingtonePicker(person: Person) {
        ringtoneContactId = person.id
        activity.lifecycleScope.launch {
            val existing = withContext(Dispatchers.IO) {
                runCatching {
                    activity.contentResolver.query(
                        ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, person.id),
                        arrayOf(ContactsContract.Contacts.CUSTOM_RINGTONE),
                        null, null, null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() }?.let(Uri::parse)
                        else null
                    }
                }.getOrNull()
            }
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, person.name)
            }
            try { ringtonePicker.launch(intent) }
            catch (_: ActivityNotFoundException) { ringtoneContactId = null; fail() }
        }
    }

    private fun launch(intent: Intent) {
        try { activity.startActivity(intent) }
        catch (_: ActivityNotFoundException) { fail() }
        catch (_: SecurityException) { fail(permissionDenied = true) }
    }
    private fun openWhatsApp(number: String) {
        val e164 = if (PhoneNumberUtils.isUriNumber(number)) null else PhoneNumberUtils.formatNumberToE164(
            PhoneNumberUtils.normalizeNumber(PhoneNumberUtils.extractNetworkPortion(number)),
            GeoUtil.getCurrentCountryIso(activity))
        if (e164 == null) {
            Toast.makeText(activity, R.string.expressive_whatsapp_invalid_number, Toast.LENGTH_LONG).show()
            return
        }
        val uri = Uri.Builder().scheme("whatsapp").authority("send")
            .appendQueryParameter("phone", e164.removePrefix("+")).build()
        for (packageName in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(packageName))
                return
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                fail(permissionDenied = true)
                return
            }
        }
        Toast.makeText(activity, R.string.expressive_whatsapp_unavailable, Toast.LENGTH_LONG).show()
    }
    private fun fail(permissionDenied: Boolean = false) = Toast.makeText(activity,
        if (permissionDenied) R.string.expressive_permission_denied else R.string.expressive_action_failed,
        Toast.LENGTH_LONG).show()
    private fun write(permission: String, completed: (Boolean) -> Unit = {}, action: suspend () -> Unit) {
        if (repository.has(permission)) mutate(action, completed)
        else { pendingWrite = action; pendingWriteResult = completed; writePermission.launch(permission) }
    }
    private fun mutate(action: suspend () -> Unit, completed: (Boolean) -> Unit = {}) {
        activity.lifecycleScope.launch {
            try { action(); refresh(); completed(true) }
            catch (e: CancellationException) { throw e }
            catch (_: SecurityException) { fail(permissionDenied = true); refresh(); completed(false) }
            catch (_: Exception) { fail(); refresh(); completed(false) }
        }
    }
    private fun refresh() {
        job?.cancel()
        job = activity.lifecycleScope.launch {
            try { data = repository.load(); error = false } catch (e: CancellationException) { throw e } catch (_: Exception) { error = true }
            finally { loading = false }
        }
    }
    override fun onActivityResume() {
        sipAvailable = runCatching { SipAccounts.load(activity).accounts.any { it.enabled } }.getOrDefault(false)
        simOptions = PreferredSimStore.loadSimOptions(activity)
        PostCallSummaryStore.consumePending(activity)?.let { postCallEvent = it }
        speedDial = speedDialStore.load()
        compactFloatingBar = PreferenceManager.getDefaultSharedPreferences(activity)
            .getBoolean("compact_floating_bar", false)
        floatingBarBlur = PreferenceManager.getDefaultSharedPreferences(activity)
            .getBoolean("floating_bar_blur", false)
        hiddenNavItems = PreferenceManager.getDefaultSharedPreferences(activity)
            .getStringSet("hidden_nav_items", emptySet()) ?: emptySet()
        if (isTabHidden(tab)) tab = defaultTab()
        hideKeyboardOnScroll = PreferenceManager.getDefaultSharedPreferences(activity)
            .getBoolean("hide_keyboard_on_scroll", true)
        groupContactsByName = PreferenceManager.getDefaultSharedPreferences(activity)
            .getBoolean("group_contacts_by_name", true)
        bottomDialpadBackspace = PreferenceManager.getDefaultSharedPreferences(activity)
            .getBoolean("bottom_dialpad_backspace", true)
        voipHistoryJob?.cancel()
        voipHistoryJob = activity.lifecycleScope.launch {
            VoipCallHistory.revision.collect { refresh() }
        }
        incomingVoipJob?.cancel()
        var ringing = VoipCalls.calls.value.filter { it.incoming }.map { it.token }.toSet()
        incomingVoipJob = activity.lifecycleScope.launch {
            VoipCalls.calls.collect { calls ->
                val incoming = calls.filter { it.incoming }.map { it.token }.toSet()
                (incoming - ringing).firstOrNull()?.let { VoipNotificationListener.openScreen(activity, it) }
                ringing = incoming
            }
        }
        if (!observing) {
            activity.contentResolver.registerContentObserver(Calls.CONTENT_URI, true, observer)
            activity.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
            observing = true
        }
    }
    override fun onActivityPause() {
        incomingVoipJob?.cancel()
        incomingVoipJob = null
        voipHistoryJob?.cancel()
        voipHistoryJob = null
        if (observing) activity.contentResolver.unregisterContentObserver(observer)
        observing = false
    }
    override fun onActivityStop() { job?.cancel() }
    override fun onUserLeaveHint() {}
    override fun onNewIntent(intent: Intent) {
        if (intent.type == Calls.CONTENT_TYPE) tab = if (intent.getIntExtra(Calls.EXTRA_CALL_TYPE_FILTER, 0) == Calls.VOICEMAIL_TYPE) 4 else 0
        if (intent.hasExtra("EXTRA_SHOW_TAB")) tab = when (intent.getIntExtra("EXTRA_SHOW_TAB", 0)) {
            0 -> 1; 1 -> 0; 2 -> 3; 3 -> 4; else -> 0
        }
        if (intent.data?.scheme == "voicemail") { tab = 4; return }
        val address = intent.data
        if (address?.scheme == "sip" || address?.scheme == "sips") {
            if (intent.action == Intent.ACTION_DIAL || intent.action == Intent.ACTION_VIEW) {
                val target = address.schemeSpecificPart.orEmpty()
                sipTarget = if (address.scheme == "sips") "sips:$target" else target
                keypad = true
            }
            return
        }
        if (intent.action == Intent.ACTION_DIAL || intent.data?.scheme == "tel" || intent.getBooleanExtra("add_call_mode", false)) {
            keypad = true
            activity.lifecycleScope.launch {
                val incoming = withContext(Dispatchers.IO) {
                    try { PhoneNumberUtils.getNumberFromIntent(intent, activity).orEmpty() }
                    catch (_: Exception) { "" }
                }
                digits = sanitizeDialpadNumber(incoming)
            }
        }
        if (intent.getBooleanExtra(com.android.dialer.app.MainComponent.EXTRA_CLEAR_NEW_VOICEMAILS, false)) {
            com.android.dialer.app.calllog.CallLogNotificationsService.markAllNewVoicemailsAsOld(activity)
        }
    }
    override fun onSaveInstanceState(bundle: Bundle) {
        bundle.putString("expressive.photo_number", photoNumber)
        bundle.putString("expressive.background_number", backgroundNumber)
        bundle.putInt("expressive.tab", tab); bundle.putString("expressive.query", query)
        bundle.putString("expressive.digits", digits); bundle.putBoolean("expressive.keypad", keypad)
        bundle.putString("expressive.sip_target", sipTarget)
    }
    private fun isTabHidden(index: Int): Boolean {
        val key = when (index) {
            0 -> "recents"
            1 -> "speed_dial"
            2 -> "favorites"
            3 -> "contacts"
            4 -> "voicemail"
            else -> ""
        }
        return key in hiddenNavItems || index.toString() in hiddenNavItems
    }
    private fun defaultTab(): Int {
        for (i in 0..4) {
            if (!isTabHidden(i)) return i
        }
        return 0
    }
    override fun onBackPressed(): Boolean = when {
        keypad -> { keypad = false; true }
        query.isNotEmpty() -> { query = ""; true }
        tab != defaultTab() -> { tab = defaultTab(); true }
        else -> false
    }
}
