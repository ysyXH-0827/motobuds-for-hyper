package moe.chenxy.oppopods.hook

import android.bluetooth.BluetoothDevice

object A2dpProbeHook : HookContext() {
    private const val TAG = "MotoBuds-A2dpProbe"
    override fun onHook() {
        Log.i(TAG, "probe onHook pkg=$packageName")
        runCatching {
            // Hook 1: selectable 里把 LHDC V5 rate 扩到 43 (含192)
            runCatching {
                val statusCls = findClass("android.bluetooth.BluetoothCodecStatus")
                val m = statusCls.getDeclaredMethod("getCodecsSelectableCapabilities")
                m.isAccessible = true
                hookAfter(m) {
                    val list = result as? List<*> ?: return@hookAfter
                    val out = list.map { c ->
                        if (c != null && callMethod(c, "getCodecType") == 19) {
                            val builderClass = Class.forName("android.bluetooth.BluetoothCodecConfig\$Builder")
                            val b = builderClass.getDeclaredConstructor().newInstance()
                            callMethod(b, "setCodecType", 19)
                            callMethod(b, "setCodecPriority", callMethod(c, "getCodecPriority"))
                            callMethod(b, "setSampleRate", 43)
                            callMethod(b, "setBitsPerSample", callMethod(c, "getBitsPerSample"))
                            callMethod(b, "setChannelMode", callMethod(c, "getChannelMode"))
                            for (i in 1..4) runCatching { callMethod(b, "setCodecSpecific$i", callMethod(c, "getCodecSpecific$i")) }
                            callMethod(b, "build")
                        } else c
                    }
                    result = out
                }
                Log.i(TAG, "hook selectable rate43 ok")
            }.onFailure { Log.w(TAG, "hook selectable failed", it) }
            // Hook 2: isCodecConfigSelectable 对 192 放行
            runCatching {
                val statusCls = findClass("android.bluetooth.BluetoothCodecStatus")
                val cfgCls = findClass("android.bluetooth.BluetoothCodecConfig")
                val m = statusCls.getDeclaredMethod("isCodecConfigSelectable", cfgCls)
                m.isAccessible = true
                hookBefore(m) {
                    val c = args.firstOrNull()
                    if (c != null && callMethod(c, "getCodecType") == 19 && callMethod(c, "getSampleRate") == 32) {
                        result = true
                        Log.i(TAG, "hook isSelectable 192 -> true")
                    }
                }
                Log.i(TAG, "hook isSelectable ok")
            }.onFailure { Log.w(TAG, "hook isSelectable failed", it) }
            val cls = findClass("com.android.bluetooth.a2dp.A2dpService")
            cls.declaredMethods.filter { it.name in setOf("codecConfigUpdated","handleConnectionStateChanged","setActiveDevice") }.forEach { m ->
                m.isAccessible = true
                hookAfter(m) {
                    val device = args.filterIsInstance<BluetoothDevice>().firstOrNull() ?: return@hookAfter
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
                    // 尝试下发 192kHz 偏好
                    if (cur != null && callMethod(cur, "getCodecType") == 19 && callMethod(cur, "getSampleRate") != 32) {
                        runCatching {
                            val builderClass = Class.forName("android.bluetooth.BluetoothCodecConfig\$Builder")
                            val builder = builderClass.getDeclaredConstructor().newInstance()
                            callMethod(builder, "setCodecType", 19)
                            callMethod(builder, "setCodecPriority", 1000000)
                            callMethod(builder, "setSampleRate", 32)
                            callMethod(builder, "setBitsPerSample", callMethod(cur, "getBitsPerSample"))
                            callMethod(builder, "setChannelMode", callMethod(cur, "getChannelMode"))
                            for (i in 1..4) runCatching { callMethod(builder, "setCodecSpecific$i", callMethod(cur, "getCodecSpecific$i")) }
                            val pref = callMethod(builder, "build")
                            val svc = instance ?: return@runCatching
                            val m = svc.javaClass.declaredMethods.firstOrNull { it.name == "setCodecConfigPreference" && it.parameterCount == 2 }
                            m?.isAccessible = true
                            val ok = runCatching { m?.invoke(svc, device, pref) }
                                .onFailure { Log.w(TAG, "invoke failed", it) }.isSuccess
                            Log.i(TAG, "set 192kHz preference ok=$ok method=${m?.parameterTypes?.map { it.name }}")
                        }.onFailure { Log.w(TAG, "set 192kHz failed", it) }
                    }
                }
            }
            Log.i(TAG, "probe hooked")
        }.onFailure { Log.w(TAG, "probe failed", it) }
    }
}
