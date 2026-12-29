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

package com.android.dialer.expressive

import android.content.ComponentName
import android.content.Context
import android.telecom.PhoneAccountHandle
import com.android.dialer.R
import com.android.dialer.location.GeoUtil
import com.android.dialer.telecom.TelecomUtil

data class SimOption(
    val handle: PhoneAccountHandle,
    val label: String,
    val shortLabel: String,
    val slotNumber: Int?
)

internal object PreferredSimStore {
    private const val PREFS = "expressive_preferred_sim"
    private const val SEP = "|"

    fun loadSimOptions(context: Context): List<SimOption> {
        val handles = runCatching { TelecomUtil.getSubscriptionPhoneAccounts(context) }.getOrDefault(emptyList())
        return handles.mapIndexed { index, handle ->
            val account = runCatching { TelecomUtil.getPhoneAccount(context, handle) }.getOrNull()
            val subInfo = runCatching { TelecomUtil.getSubscriptionInfo(context, handle) }.getOrNull()
            val slot = subInfo?.orElse(null)?.simSlotIndex?.takeIf { it >= 0 }?.plus(1) ?: (index + 1)
            val simPrefix = context.getString(R.string.expressive_sim_number, slot)
            val carrier = account?.label?.toString()?.trim().orEmpty()
            val label = if (carrier.isNotBlank() && !carrier.equals(simPrefix, ignoreCase = true)) {
                "$simPrefix · $carrier"
            } else {
                simPrefix
            }
            SimOption(handle = handle, label = label, shortLabel = simPrefix, slotNumber = slot)
        }
    }

    fun getPreferredSim(context: Context, number: String): PhoneAccountHandle? {
        val key = keyFor(context, number) ?: return null
        val encoded = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key, null) ?: return null
        val saved = decode(encoded) ?: return null
        return loadSimOptions(context).firstOrNull { it.handle == saved }?.handle
    }

    fun setPreferredSim(context: Context, number: String, handle: PhoneAccountHandle?) {
        val key = keyFor(context, number) ?: return
        val editor = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (handle == null) editor.remove(key)
        else editor.putString(key, encode(handle))
        editor.apply()
    }

    private fun keyFor(context: Context, number: String): String? {
        if (number.isBlank()) return null
        val country = GeoUtil.getCurrentCountryIso(context).orEmpty()
        return recentNumberKey(number, country).ifBlank { number.trim() }.takeIf { it.isNotBlank() }
    }

    private fun encode(handle: PhoneAccountHandle): String =
        handle.componentName.flattenToString() + SEP + handle.id

    private fun decode(encoded: String): PhoneAccountHandle? {
        val idx = encoded.indexOf(SEP)
        if (idx <= 0 || idx >= encoded.lastIndex) return null
        val component = ComponentName.unflattenFromString(encoded.substring(0, idx)) ?: return null
        val id = encoded.substring(idx + 1)
        return PhoneAccountHandle(component, id)
    }
}
