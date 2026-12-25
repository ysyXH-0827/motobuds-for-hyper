package moe.chenxy.oppopods.hook

import android.bluetooth.BluetoothDevice

object A2dpProbeHook : HookContext() {
    private const val TAG = "MotoBuds-A2dpProbe"
    private const val LHDC_V5 = 19
    private const val RATE_96K = 8

    // 96kHz preference state, per device. Renegotiations default to 48kHz and
    // the preference only takes effect on the next A2DP reconfigure, so it must
    // be re-applied once per LHDC session (log 2026-12-25: rate fell back to
    // 48k after Hi-Res/codec toggles because the old once-per-process gate
    // never re-applied). Anti-loop bounds, learned from the 192kHz forcing
    // incident: max attempts per session, a cooldown before any retry, and a
    // minimum interval between applications even across session resets, since
    // setCodecConfigPreference itself triggers codec callbacks.
    private const val MAX_ATTEMPTS_PER_SESSION = 3
    private const val RETRY_COOLDOWN_MS = 30_000L
    private const val MIN_APPLY_INTERVAL_MS = 10_000L
    private val stateLock = Any()
    private val attemptsInSession = mutableMapOf<String, Int>()
    private val lastAppliedAtMs = mutableMapOf<String, Long>()

    private fun resetSession(address: String, reason: String) {
        val hadState = synchronized(stateLock) {
            (attemptsInSession.remove(address) ?: 0) > 0
        }
        if (hadState) {
            Log.i(TAG, "96kHz preference state reset reason=$reason device=$address")
        }
    }

    override fun onHook() {
        Log.i(TAG, "probe onHook pkg=$packageName")
        runCatching {
            val cls = findClass("com.android.bluetooth.a2dp.A2dpService")
            cls.declaredMethods.filter { it.name in setOf("codecConfigUpdated","handleConnectionStateChanged","setActiveDevice") }.forEach { m ->
                m.isAccessible = true
                hookAfter(m) {
                    val device = args.filterIsInstance<BluetoothDevice>().firstOrNull() ?: return@hookAfter
                    // Disconnect ends the LHDC session: the next connection
                    // renegotiates from 48kHz and needs the preference again.
                    // BluetoothProfile states: DISCONNECTED=0, DISCONNECTING=3;
                    // the last Int arg is the new state.
                    if (m.name == "handleConnectionStateChanged") {
                        val newState = args.filterIsInstance<Int>().lastOrNull()
                        if (newState == 0 || newState == 3) {
                            resetSession(device.address, "disconnect state=$newState")
                            return@hookAfter
                        }
                    }
                    val status = runCatching { callMethod(instance, "getCodecStatus", device) }.getOrNull()
                        ?: return@hookAfter
                    val cur = runCatching { callMethod(status, "getCodecConfig") }.getOrNull()
                    fun listOf(name: String): List<Any> {
                        val raw = runCatching { callMethod(status, name) }.getOrNull()
                        return when (raw) {
                            is Array<*> -> raw.filterIsInstance<Any>()
                            is Iterable<*> -> raw.filterIsInstance<Any>()
                            else -> emptyList()
                        }
                    }
                    val configs = listOf("getCodecsSelectableCapabilities")
                    val local = listOf("getCodecsLocalCapabilities")
                    fun fmt(c: Any?) = if (c == null) "null" else
                        "type=${callMethod(c, "getCodecType")} rate=${callMethod(c, "getSampleRate")} bits=${callMethod(c, "getBitsPerSample")} ch=${callMethod(c, "getChannelMode")} cs1=${runCatching { callMethod(c, "getCodecSpecific1") }.getOrNull()}"
                    Log.i(TAG, "device=${device.address} current=[${fmt(cur)}] selectable=${configs.map { fmt(it) }} local=${local.map { fmt(it) }}")
                    if (cur == null) return@hookAfter
                    val curType = (callMethod(cur, "getCodecType") as? Number)?.toInt()
                    val curRate = (callMethod(cur, "getSampleRate") as? Number)?.toInt()
                    if (curType != LHDC_V5) {
                        // Codec away (AAC/SBC after Hi-Res toggle etc.) ends the
                        // session; coming back to LHDC re-applies the preference.
                        resetSession(device.address, "codec-away type=$curType")
                        return@hookAfter
                    }
                    if (curRate == RATE_96K) return@hookAfter
                    // Decide and mark before invoking, so a callback re-entering
                    // from setCodecConfigPreference cannot double-apply.
                    val now = System.currentTimeMillis()
                    val decision = synchronized(stateLock) {
                        val attempts = attemptsInSession[device.address] ?: 0
                        val last = lastAppliedAtMs[device.address]
                        val reason = when {
                            attempts >= MAX_ATTEMPTS_PER_SESSION -> null
                            last != null && now - last < MIN_APPLY_INTERVAL_MS -> null
                            attempts == 0 -> "new-session"
                            last != null && now - last > RETRY_COOLDOWN_MS -> "cooldown-retry"
                            else -> null
                        }
                        if (reason == null) {
                            null
                        } else {
                            attemptsInSession[device.address] = attempts + 1
                            lastAppliedAtMs[device.address] = now
                            reason to (attempts + 1)
                        }
                    } ?: return@hookAfter
                    val (reason, attempt) = decision
                    // 尝试下发 96kHz 偏好（上限即 96kHz，不强制 192kHz）
                    runCatching {
                        val builderClass = Class.forName("android.bluetooth.BluetoothCodecConfig\$Builder")
                        val builder = builderClass.getDeclaredConstructor().newInstance()
                        callMethod(builder, "setCodecType", LHDC_V5)
                        callMethod(builder, "setCodecPriority", 1000000)
                        callMethod(builder, "setSampleRate", RATE_96K)
                        callMethod(builder, "setBitsPerSample", callMethod(cur, "getBitsPerSample"))
                        callMethod(builder, "setChannelMode", callMethod(cur, "getChannelMode"))
                        for (i in 1..4) runCatching { callMethod(builder, "setCodecSpecific$i", callMethod(cur, "getCodecSpecific$i")) }
                        val pref = callMethod(builder, "build")
                        val svc = instance ?: return@runCatching
                        val prefMethod = svc.javaClass.declaredMethods.firstOrNull { it.name == "setCodecConfigPreference" && it.parameterCount == 2 }
                        prefMethod?.isAccessible = true
                        val ok = runCatching { prefMethod?.invoke(svc, device, pref) }
                            .onFailure { Log.w(TAG, "invoke failed", it) }.isSuccess
                        Log.i(TAG, "set 96kHz preference ok=$ok reason=$reason attempt=$attempt/$MAX_ATTEMPTS_PER_SESSION rate=$curRate device=${device.address} method=${prefMethod?.parameterTypes?.map { it.name }}")
                    }.onFailure { Log.w(TAG, "set 96kHz failed", it) }
                }
            }
            Log.i(TAG, "probe hooked")
        }.onFailure { Log.w(TAG, "probe failed", it) }
    }
}
