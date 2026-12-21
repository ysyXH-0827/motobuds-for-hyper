package moe.chenxy.oppopods.hook

import android.bluetooth.BluetoothDevice

object A2dpProbeHook : HookContext() {
    private const val TAG = "MotoBuds-A2dpProbe"
    override fun onHook() {
        Log.i(TAG, "probe onHook pkg=$packageName")
        runCatching {
            val cls = findClass("com.android.bluetooth.a2dp.A2dpService")
            cls.declaredMethods.filter { it.name in setOf("codecConfigUpdated","handleConnectionStateChanged","setActiveDevice") }.forEach { m ->
                m.isAccessible = true
                hookAfter(m) {
                    val device = args.filterIsInstance<BluetoothDevice>().firstOrNull() ?: return@hookAfter
                    val status = runCatching { callMethod(instance, "getCodecStatus", device) }.getOrNull()
                        ?: return@hookAfter
                    val cur = runCatching { callMethod(status, "getCodecConfig") }.getOrNull()
                    val raw = runCatching { callMethod(status, "getCodecsSelectableCapabilities") }.getOrNull()
                    val configs: List<Any> = when (raw) {
                        is Array<*> -> raw.filterIsInstance<Any>()
                        is Iterable<*> -> raw.filterIsInstance<Any>()
                        else -> emptyList()
                    }
                    fun fmt(c: Any?) = if (c == null) "null" else
                        "type=${callMethod(c, "getCodecType")} rate=${callMethod(c, "getSampleRate")} bits=${callMethod(c, "getBitsPerSample")} ch=${callMethod(c, "getChannelMode")} cs1=${runCatching { callMethod(c, "getCodecSpecific1") }.getOrNull()}"
                    Log.i(TAG, "device=${device.address} current=[${fmt(cur)}] selectable=${configs.map { fmt(it) }}")
                }
            }
            Log.i(TAG, "probe hooked")
        }.onFailure { Log.w(TAG, "probe failed", it) }
    }
}
