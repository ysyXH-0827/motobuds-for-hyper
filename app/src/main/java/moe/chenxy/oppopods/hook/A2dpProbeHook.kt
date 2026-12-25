package moe.chenxy.oppopods.hook

import android.bluetooth.BluetoothDevice
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock

object A2dpProbeHook : HookContext() {
    private const val TAG = "MotoBuds-A2dpProbe"
    private const val LHDC_V5 = 19
    private const val RATE_96K = 8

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
    }

    private var worker: Handler? = null
    private var service: Any? = null
    private val sessions = mutableMapOf<String, Session>()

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
            if (curType != LHDC_V5) {
                // Codec away (AAC/SBC after Hi-Res toggle etc.) ends the
                // session; coming back to LHDC re-applies the preference.
                clearSession(address, "codec-away type=$curType")
                settled = true
                return@runCatching
            }
            if (curRate == RATE_96K) {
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
            val builderClass = Class.forName("android.bluetooth.BluetoothCodecConfig\$Builder")
            val builder = builderClass.getDeclaredConstructor().newInstance()
            callMethod(builder, "setCodecType", LHDC_V5)
            callMethod(builder, "setCodecPriority", 1000000)
            callMethod(builder, "setSampleRate", RATE_96K)
            callMethod(builder, "setBitsPerSample", callMethod(cur, "getBitsPerSample"))
            callMethod(builder, "setChannelMode", callMethod(cur, "getChannelMode"))
            for (i in 1..4) runCatching { callMethod(builder, "setCodecSpecific$i", callMethod(cur, "getCodecSpecific$i")) }
            val pref = callMethod(builder, "build")
            val prefMethod = svc.javaClass.declaredMethods.firstOrNull { it.name == "setCodecConfigPreference" && it.parameterCount == 2 }
            prefMethod?.isAccessible = true
            val ok = runCatching { prefMethod?.invoke(svc, session.device, pref) }
                .onFailure { Log.w(TAG, "invoke failed", it) }.isSuccess
            Log.i(TAG, "set 96kHz preference ok=$ok reason=scheduled-check attempt=$attempt/$MAX_ATTEMPTS_PER_SESSION rate=$curRate device=$address method=${prefMethod?.parameterTypes?.map { it.name }}")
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
                    curType != LHDC_V5 -> clearSession(address, "codec-away type=$curType")
                    !session.gaveUpLogged -> {
                        session.gaveUpLogged = true
                        Log.i(TAG, "96kHz gave-up attempts=${session.attempts} rate=$curRate device=$address")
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
