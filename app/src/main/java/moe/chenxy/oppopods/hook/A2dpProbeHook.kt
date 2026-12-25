package moe.chenxy.oppopods.hook

import android.bluetooth.BluetoothDevice
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

object A2dpProbeHook : HookContext() {
    private const val TAG = "MotoBuds-A2dpProbe"
    private const val LHDC_V5 = 19
    private const val RATE_96K = 8
    // LHDC codec types: V5=19, V3=13, V2=12, V1=14.
    private val LHDC_TYPES = setOf(19, 13, 12, 14)

    // 96kHz preference scheduling, adapted from 1812z/OppoPods
    // A2dpSampleRateHook. Renegotiations default to 48kHz and the preference
    // only takes effect on the next A2DP reconfigure. v1.9.3 applied it once
    // per LHDC session inline in the codec callback and relied on further
    // callbacks for retries, but after a reconnect no further
    // codecConfigUpdated arrived for 8+ minutes (han's log 2026-12-25
    // 23:53:37), so the rate stayed at 48kHz. Now hook events only schedule
    // a delayed check on a worker Handler; check() re-reads codec status
    // itself and schedules a verify re-check after VERIFY_DELAY_MS whether
    // or not Bluetooth emits another codec update. Anti-loop bounds, learned
    // from the 192kHz forcing incident: max attempts per session, verify
    // spacing between applications, session reset only on codec-away,
    // disconnect or a new connection. 96kHz is the cap; never request 192.
    private const val MAX_ATTEMPTS_PER_SESSION = 5
    private const val VERIFY_DELAY_MS = 1_600L
    private const val CONNECTION_DELAY_MS = 800L
    private const val ACTIVE_DEVICE_DELAY_MS = 500L
    private const val CODEC_UPDATE_DELAY_MS = 350L

    // All session state is touched only on the worker thread.
    private class Session(val device: BluetoothDevice) {
        var attempts = 0
        var readinessChecks = 0
        var nextAttemptAtMs = 0L
        var pending: Runnable? = null
        var scheduledAtMs = Long.MAX_VALUE
        var gaveUpLogged = false
        var userOffSkipLogged = false
    }

    private var worker: Handler? = null
    private var service: Any? = null
    private val sessions = mutableMapOf<String, Session>()

    // User intent, v1.9.5: han cannot turn LHDC off in Settings, the
    // switch rebounds on. Our stored preference carries priority
    // 1,000,000, so when MIUI writes its own preference for LHDC-off the
    // stack keeps LHDC and the switch flips back. We therefore watch
    // every setCodecConfigPreference call: external calls (not marked
    // own) that disable LHDC or pick another codec mean the user turned
    // LHDC off — stop applying the 96kHz preference and clear our stored
    // preference once with a disabled (priority -1) LHDC config so the
    // stack can fall to AAC/SBC. An external LHDC preference (any
    // version) with priority >= 0 means LHDC is on — v1.9.5 wrongly
    // treated a system LHDC V3 (type=13) selection at 00:37:58 as
    // user-off, disabled our preference and stranded the buds on
    // V3/48kHz; the real Settings-off write is an LHDC type with
    // priority -1 (00:22:06). userLhdcOff is set
    // synchronously on the caller thread (hence concurrent) so a pending
    // check cannot slip an apply in before the worker processes the
    // event, and session resets (codec-away etc.) must not clear it.
    private val userLhdcOff: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val ownApply = ThreadLocal<Boolean>()

    private fun isMotoBuds2(device: BluetoothDevice): Boolean {
        val name = runCatching { device.name ?: device.alias }.getOrNull()
        val n = name?.lowercase()?.replace(" ", "")?.replace("-", "") ?: return false
        return n.contains("motobuds2") || n.contains("xt2623") || n.contains("xt2643")
    }

    // Invoke setCodecConfigPreference marked as our own, so the hook
    // below never mistakes it for user intent. Handles both the single
    // config and array parameter signatures.
    private fun invokePreference(svc: Any, device: BluetoothDevice, pref: Any): Boolean {
        val prefMethod = svc.javaClass.declaredMethods.firstOrNull {
            it.name == "setCodecConfigPreference" && it.parameterCount == 2 &&
                it.parameterTypes[0] == BluetoothDevice::class.java
        } ?: return false
        prefMethod.isAccessible = true
        val argument = if (prefMethod.parameterTypes[1].isArray) {
            java.lang.reflect.Array.newInstance(pref.javaClass, 1).also {
                java.lang.reflect.Array.set(it, 0, pref)
            }
        } else {
            pref
        }
        ownApply.set(true)
        return try {
            runCatching { prefMethod.invoke(svc, device, argument) }
                .onFailure { Log.w(TAG, "invoke failed", it) }.isSuccess
        } finally {
            ownApply.set(false)
        }
    }

    private fun buildConfig(
        codecType: Int,
        priority: Int,
        sampleRate: Any?,
        bits: Any?,
        channel: Any?,
        codecSpecificSource: Any?,
    ): Any {
        val builderClass = Class.forName("android.bluetooth.BluetoothCodecConfig\$Builder")
        val builder = builderClass.getDeclaredConstructor().newInstance()
        callMethod(builder, "setCodecType", codecType)
        callMethod(builder, "setCodecPriority", priority)
        callMethod(builder, "setSampleRate", sampleRate)
        callMethod(builder, "setBitsPerSample", bits)
        callMethod(builder, "setChannelMode", channel)
        if (codecSpecificSource != null) {
            for (i in 1..4) runCatching {
                callMethod(builder, "setCodecSpecific$i", callMethod(codecSpecificSource, "getCodecSpecific$i"))
            }
        }
        return callMethod(builder, "build")!!
    }

    // Clear our stored 1M-priority LHDC preference once, on the worker
    // thread, after the user's own preference call has gone through.
    private fun sendDisabledLhdcPreference(svc: Any, device: BluetoothDevice) {
        val cur = runCatching {
            val status = callMethod(svc, "getCodecStatus", device)
            callMethod(status, "getCodecConfig")
        }.getOrNull()
        val curType = (cur?.let { callMethod(it, "getCodecType") } as? Number)?.toInt()
        val pref = buildConfig(
            codecType = LHDC_V5,
            priority = -1,
            sampleRate = if (curType == LHDC_V5) callMethod(cur, "getSampleRate") else 0,
            bits = if (curType == LHDC_V5) callMethod(cur, "getBitsPerSample") else 0,
            channel = if (curType == LHDC_V5) callMethod(cur, "getChannelMode") else 0,
            codecSpecificSource = if (curType == LHDC_V5) cur else null,
        )
        val ok = invokePreference(svc, device, pref)
        Log.i(TAG, "sent disabled LHDC preference ok=$ok device=${device.address}")
    }

    private fun onExternalPreference(svc: Any, device: BluetoothDevice, configs: List<Any>) {
        val address = device.address
        // Only track intent for our buds: a known session, a device
        // already marked off, or a moto buds 2 by name.
        if (address !in sessions && address !in userLhdcOff && !isMotoBuds2(device)) return
        fun intOf(config: Any, getter: String) =
            (callMethod(config, getter) as? Number)?.toInt()
        val lhdcEntries = configs.filter { intOf(it, "getCodecType") in LHDC_TYPES }
        val enabledLhdc = lhdcEntries.firstOrNull { (intOf(it, "getCodecPriority") ?: 0) >= 0 }
        val disabledLhdc = lhdcEntries.firstOrNull { (intOf(it, "getCodecPriority") ?: 0) < 0 }
        val single = configs.singleOrNull()
        val userOff = enabledLhdc == null && when {
            disabledLhdc != null -> true // LHDC explicitly disabled
            single != null -> (intOf(single, "getCodecPriority") ?: 0) >= 0 &&
                intOf(single, "getCodecType") !in LHDC_TYPES // AAC/SBC picked
            else -> return // array without LHDC entry: ambiguous, log only
        }
        if (userOff) {
            val firstTransition = userLhdcOff.add(address)
            val shown = disabledLhdc ?: configs.first()
            Log.i(TAG, "user LHDC off detected type=${intOf(shown, "getCodecType")} priority=${intOf(shown, "getCodecPriority")} device=$address")
            worker?.post {
                clearSession(address, "user-lhdc-off")
                if (firstTransition) {
                    runCatching { sendDisabledLhdcPreference(svc, device) }
                        .onFailure { Log.w(TAG, "send disabled LHDC preference failed", it) }
                }
            }
        } else if (enabledLhdc != null) {
            // LHDC on, possibly a lower version (V3/V2/V1) picked by the
            // system: clear any off flag and let check() pull it back to
            // V5/96kHz.
            val wasOff = userLhdcOff.remove(address)
            val type = intOf(enabledLhdc, "getCodecType")
            if (wasOff || type != LHDC_V5) {
                Log.i(TAG, "user LHDC on detected type=$type priority=${intOf(enabledLhdc, "getCodecPriority")} device=$address")
            }
            worker?.post { schedule(address, device, CODEC_UPDATE_DELAY_MS) }
        }
    }

    private fun clearSession(address: String, reason: String) {
        val session = sessions.remove(address) ?: return
        session.pending?.let { worker?.removeCallbacks(it) }
        if (session.attempts > 0) {
            Log.i(TAG, "96kHz preference state reset reason=$reason device=$address")
        }
    }

    private fun schedule(address: String, device: BluetoothDevice, delayMs: Long) {
        val handler = worker ?: return
        val session = sessions.getOrPut(address) { Session(device) }
        val whenToRun = maxOf(SystemClock.uptimeMillis() + delayMs, session.nextAttemptAtMs)
        if (session.scheduledAtMs <= whenToRun) return
        session.pending?.let { handler.removeCallbacks(it) }
        val task = Runnable {
            session.pending = null
            session.scheduledAtMs = Long.MAX_VALUE
            if (sessions[address] === session) check(address, session)
        }
        session.pending = task
        session.scheduledAtMs = whenToRun
        handler.postAtTime(task, whenToRun)
    }

    private fun check(address: String, session: Session) {
        val svc = service ?: return
        if (address in userLhdcOff) {
            // User turned LHDC off in Settings; never fight that.
            if (!session.userOffSkipLogged) {
                session.userOffSkipLogged = true
                Log.i(TAG, "96kHz preference skipped: user LHDC off device=$address")
            }
            return
        }
        if (session.attempts >= MAX_ATTEMPTS_PER_SESSION) return
        // True when this check is done and no verify re-check should follow.
        var settled = false
        runCatching {
            val status = callMethod(svc, "getCodecStatus", session.device)
            val cur = status?.let { callMethod(it, "getCodecConfig") }
            if (cur == null) {
                // Status not ready yet; the verify re-check below retries
                // without spending an attempt, bounded like the reference.
                if (++session.readinessChecks > MAX_ATTEMPTS_PER_SESSION) settled = true
                return@runCatching
            }
            session.readinessChecks = 0
            val curType = (callMethod(cur, "getCodecType") as? Number)?.toInt()
            val curRate = (callMethod(cur, "getSampleRate") as? Number)?.toInt()
            if (curType !in LHDC_TYPES) {
                // Codec away (AAC/SBC after Hi-Res toggle etc.) ends the
                // session; coming back to LHDC re-applies the preference.
                clearSession(address, "codec-away type=$curType")
                settled = true
                return@runCatching
            }
            if (curType == LHDC_V5 && curRate == RATE_96K) {
                if (session.attempts > 0) {
                    Log.i(TAG, "96kHz locked attempts=${session.attempts} device=$address")
                }
                session.attempts = 0
                session.gaveUpLogged = false
                settled = true
                return@runCatching
            }
            // 尝试下发 96kHz 偏好（上限即 96kHz，不强制 192kHz）
            session.attempts++
            val attempt = session.attempts
            val pref = buildConfig(
                codecType = LHDC_V5,
                priority = 1000000,
                sampleRate = RATE_96K,
                bits = callMethod(cur, "getBitsPerSample"),
                channel = callMethod(cur, "getChannelMode"),
                // Codec-specific fields are version-specific; only carry
                // them over from a V5 config.
                codecSpecificSource = if (curType == LHDC_V5) cur else null,
            )
            val ok = invokePreference(svc, session.device, pref)
            Log.i(TAG, "set 96kHz preference ok=$ok reason=scheduled-check attempt=$attempt/$MAX_ATTEMPTS_PER_SESSION type=$curType rate=$curRate device=$address")
        }.onFailure { Log.w(TAG, "set 96kHz failed", it) }
        if (settled || sessions[address] !== session) return
        session.nextAttemptAtMs = SystemClock.uptimeMillis() + VERIFY_DELAY_MS
        if (session.attempts >= MAX_ATTEMPTS_PER_SESSION) {
            // One last verify read so the log shows locked vs gave-up with
            // the final rate, even if no codec callback ever arrives.
            val handler = worker ?: return
            val task = Runnable {
                session.pending = null
                session.scheduledAtMs = Long.MAX_VALUE
                if (sessions[address] !== session) return@Runnable
                val cur = runCatching {
                    val status = callMethod(service, "getCodecStatus", session.device)
                    callMethod(status, "getCodecConfig")
                }.getOrNull()
                val curType = (cur?.let { callMethod(it, "getCodecType") } as? Number)?.toInt()
                val curRate = (cur?.let { callMethod(it, "getSampleRate") } as? Number)?.toInt()
                when {
                    curType == LHDC_V5 && curRate == RATE_96K -> {
                        Log.i(TAG, "96kHz locked attempts=${session.attempts} device=$address")
                        session.attempts = 0
                        session.gaveUpLogged = false
                    }
                    curType !in LHDC_TYPES -> clearSession(address, "codec-away type=$curType")
                    !session.gaveUpLogged -> {
                        session.gaveUpLogged = true
                        Log.i(TAG, "96kHz gave-up attempts=${session.attempts} type=$curType rate=$curRate device=$address")
                    }
                }
            }
            session.pending = task
            session.scheduledAtMs = session.nextAttemptAtMs
            handler.postAtTime(task, session.nextAttemptAtMs)
        } else {
            // Re-read even if Bluetooth does not emit a codec update after
            // the request.
            schedule(address, session.device, VERIFY_DELAY_MS)
        }
    }

    override fun onHook() {
        Log.i(TAG, "probe onHook pkg=$packageName")
        runCatching {
            val cls = findClass("com.android.bluetooth.a2dp.A2dpService")
            worker = Handler(HandlerThread(TAG).apply { start() }.looper)
            // Watch every preference write so a user LHDC-off in Settings
            // is honoured instead of being overridden by our stored
            // 1M-priority preference (v1.9.5). Our own applies are marked
            // via ownApply and never treated as user intent.
            cls.declaredMethods.filter {
                it.name == "setCodecConfigPreference" && it.parameterCount == 2 &&
                    it.parameterTypes[0] == BluetoothDevice::class.java
            }.forEach { m ->
                m.isAccessible = true
                hookBefore(m) {
                    runCatching {
                        val device = args.filterIsInstance<BluetoothDevice>().firstOrNull()
                            ?: return@runCatching
                        val raw = args.getOrNull(1) ?: return@runCatching
                        val configs = when (raw) {
                            is Array<*> -> raw.filterIsInstance<Any>()
                            else -> listOf(raw)
                        }
                        val own = ownApply.get() == true
                        for (config in configs) {
                            Log.i(TAG, "setCodecConfigPreference device=${device.address} type=${callMethod(config, "getCodecType")} rate=${callMethod(config, "getSampleRate")} priority=${callMethod(config, "getCodecPriority")} own=$own")
                        }
                        if (!own) {
                            val svc = instance ?: return@runCatching
                            onExternalPreference(svc, device, configs)
                        }
                    }.onFailure { Log.w(TAG, "preference watch failed", it) }
                }
            }
            cls.declaredMethods.filter { it.name in setOf("codecConfigUpdated","handleConnectionStateChanged","setActiveDevice") }.forEach { m ->
                m.isAccessible = true
                hookAfter(m) {
                    val device = args.filterIsInstance<BluetoothDevice>().firstOrNull() ?: return@hookAfter
                    val svc = instance
                    // Inline probe log, unchanged from v1.9.3.
                    runCatching {
                        val status = callMethod(svc, "getCodecStatus", device)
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
                    }
                    // Events only schedule; all state changes and preference
                    // applications happen on the worker thread.
                    val eventArgs = args.toList()
                    worker?.post {
                        if (service !== svc) {
                            sessions.keys.toList().forEach { clearSession(it, "service-changed") }
                            service = svc
                        }
                        when (m.name) {
                            "handleConnectionStateChanged" -> {
                                // BluetoothProfile states: DISCONNECTED=0,
                                // CONNECTED=2, DISCONNECTING=3; the last Int
                                // arg is the new state.
                                when (val newState = eventArgs.filterIsInstance<Int>().lastOrNull()) {
                                    0, 3 -> clearSession(device.address, "disconnect state=$newState")
                                    2 -> {
                                        clearSession(device.address, "new-connection")
                                        schedule(device.address, device, CONNECTION_DELAY_MS)
                                    }
                                    else -> schedule(device.address, device, CONNECTION_DELAY_MS)
                                }
                            }
                            "setActiveDevice" -> schedule(device.address, device, ACTIVE_DEVICE_DELAY_MS)
                            else -> schedule(device.address, device, CODEC_UPDATE_DELAY_MS)
                        }
                    }
                }
            }
            Log.i(TAG, "probe hooked")
        }.onFailure { Log.w(TAG, "probe failed", it) }
    }
}
