package moe.chenxy.oppopods.hook

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView

/**
 * Replaces the generic white earbuds illustration on the system headset
 * detail page with the pink moto buds 2 render bundled in the module.
 * Only large images are touched so icons and avatars stay intact.
 */
object HeadsetImageHook : HookContext() {
    private const val TAG = "MotoBuds-Image"
    private const val MODULE_PACKAGE = "com.xiuxiu391.motobuds"
    private const val PINK_B64 = "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAUDBAQEAwUEBAQFBQUGBwwIBwcHBw8LCwkMEQ8SEhEPERETFhwXExQaFRERGCEYGh0dHx8fExciJCIeJBweHx7/2wBDAQUFBQcGBw4ICA4eFBEUHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh7/wAARCAIAAgADASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD7LooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAoopJHWNGd2CqoJJPYUALRXFSfFj4bx43+M9HXPrPTT8W/hqBk+NdG/7/igDt6K+fPjr8dE0m20g/DnxFpGoSyySi8CoJ9igLs+nJavLV/aL+KeebrS8f9eAH9aVzSNKctkfatFfGUf7QnxSfpcaZ/4AA/yNS/8AC/8A4pnpcaaf+4f/APXpc6NVhKr2R9kVw958XPhvZ6xdaRc+LbCK/tJmhuICH3RupwynjqCK+cP+F9/FYji50v8A8AF/+KryzUotR1HxLqHiG4ZRf6hPJPOyhQu923MQuTjml7SJawNZ9D7df4y/DBGKt4y08EdRh/8A4mox8a/hYW2jxpp2fTD/APxNfD8mmXDuWaRck5yCKjGiyeYXEi5P+3/9aj2kSll1bsfcbfGz4VBtp8a6cD9H/wDiaP8Ahdvwq/6HXTfyf/4mvhptDZm3M65P+1/9ag6CccSLn6n/AApe1j3H/Z1U+5f+F2/Cr/oddN/J/wD4mgfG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BRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQB//2Q=="

    @Volatile
    private var pinkDrawable: Drawable? = null

    @Volatile
    private var replacing = false

    override fun onHook() {
        Log.i(TAG, "image hook loaded in ${packageName}")
        // HyperOS Settings decodes the headset product image from an encrypted
        // raw resource through these two entry points (verified in a decompiled
        // Settings APK: HeadsetIDConstants.decodeImageResource and
        // EncryptionUtil.decodeImageResourceByKey, called from
        // MiuiHeadsetAnimation / MiuiHeadsetFindDeviceFragment). Hooking them
        // directly also logs the resource entry name, so a miss is diagnosable
        // instead of another blind layer.
        listOf(
            "com.android.settings.bluetooth.HeadsetIDConstants" to "decodeImageResource",
            "com.android.settings.utils.EncryptionUtil" to "decodeImageResourceByKey",
        ).forEach { (className, methodName) ->
            runCatching {
                findClass(className).declaredMethods
                    .filter { it.name == methodName }
                    .forEach { method ->
                        method.isAccessible = true
                        hookAfter(method) {
                            val bitmap = result as? android.graphics.Bitmap ?: return@hookAfter
                            val ctx = args.getOrNull(0) as? Context
                            val resId = args.getOrNull(1) as? Int ?: 0
                            val entry = ctx?.let {
                                runCatching { it.resources.getResourceEntryName(resId) }.getOrNull()
                            }
                            Log.i(
                                TAG,
                                "$methodName entry=$entry size=${bitmap.width}x${bitmap.height}",
                            )
                            if (bitmap.width < 300 || bitmap.height < 200) return@hookAfter
                            val pink = (ctx?.let { loadPink(it) } as? BitmapDrawable)
                                ?: return@hookAfter
                            result = pink.bitmap
                            Log.i(TAG, "replaced $methodName entry=$entry")
                        }
                    }
            }.onFailure { Log.w(TAG, "$className.$methodName hook failed", it) }
        }
        runCatching {
            val act = findClass("android.app.Activity")
            act.declaredMethods.filter { it.name == "onResume" }.forEach { method ->
                method.isAccessible = true
                hookAfter(method) {
                    val activity = instance as? android.app.Activity ?: return@hookAfter
                    Log.i(TAG, "activity resume ${activity.javaClass.name} pkg=$packageName")
                    val n = activity.javaClass.name
                    if (!n.contains("Headset") && !n.contains("Popup") && !n.contains("Earphone") && !n.contains("Device")) return@hookAfter
                    Log.i(TAG, "headset activity resume ${activity.javaClass.name}")
                    val root = activity.window?.decorView ?: return@hookAfter
                    root.postDelayed({
                        fun walk(v: android.view.View, depth: Int) {
                            Log.i(TAG, "view ${"  ".repeat(depth)}${v.javaClass.name} ${v.width}x${v.height}")
                            if (v is ImageView) {
                                Log.i(TAG, "imageview ${v.width}x${v.height} drawable=${v.drawable?.intrinsicWidth}x${v.drawable?.intrinsicHeight} ${v.drawable?.javaClass?.name}")
                            }
                            if (v is ImageView && v.width >= 100 && v.height >= 100) {
                                val pink = loadPink(v.context)
                                if (pink != null) {
                                    v.setImageDrawable(pink.constantState?.newDrawable()?.mutate() ?: pink)
                                    Log.i(TAG, "replaced activity ImageView ${v.width}x${v.height}")
                                }
                            }
                            if (v is android.view.ViewGroup) {
                                for (i in 0 until v.childCount) walk(v.getChildAt(i), depth + 1)
                            }
                        }
                        walk(root, 0)
                        runCatching {
                            val pink = loadPink(activity)
                            Log.i(TAG, "overlay pink=${pink != null} root=${root.javaClass.name} ${root.width}x${root.height}")
                            if (pink == null) return@runCatching
                            val overlay = ImageView(activity).apply {
                                setImageDrawable(pink.constantState?.newDrawable()?.mutate() ?: pink)
                                scaleType = ImageView.ScaleType.FIT_CENTER
                                tag = "motobuds-pink-overlay"
                            }
                            val decor = root as android.view.ViewGroup
                            if (decor.findViewWithTag<android.view.View>("motobuds-pink-overlay") == null) {
                                val w = (root.width * 0.55).toInt()
                                val lp = android.widget.FrameLayout.LayoutParams(w, w)
                                lp.gravity = android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL
                                lp.topMargin = (root.height * 0.16).toInt()
                                decor.addView(overlay, lp)
                                Log.i(TAG, "overlay added ${w}x$w top=${lp.topMargin}")
                            }
                        }.onFailure { Log.w(TAG, "overlay failed", it) }
                    }, 800)
                }
            }
        }.onFailure { Log.w(TAG, "MiuiHeadsetActivity hook failed", it) }
        runCatching {
            val cl = findClass("java.lang.ClassLoader")
            cl.declaredMethods.filter { it.name == "loadClass" && it.parameterTypes.size == 1 }.forEach { method ->
                method.isAccessible = true
                hookAfter(method) {
                    val name = args.getOrNull(0) as? String ?: return@hookAfter
                    if (name.contains("Headset") || name.contains("EncryptionUtil") || name.contains("compose") || name.contains("Compose")) {
                        Log.i(TAG, "loadClass $name")
                    }
                }
            }
        }.onFailure { Log.w(TAG, "loadClass probe failed", it) }
        runCatching {
            val cls = findClass("android.widget.ImageView")
            cls.declaredMethods.filter { it.name == "setImageDrawable" }.forEach { method ->
                method.isAccessible = true
                hookAfter(method) {
                    if (replacing) return@hookAfter
                    val view = instance as? ImageView ?: return@hookAfter
                    val drawable = args.getOrNull(0) as? Drawable ?: return@hookAfter
                    if (!isLarge(view, drawable)) return@hookAfter
                    val pink = loadPink(view.context) ?: return@hookAfter
                    replacing = true
                    runCatching { view.setImageDrawable(pink.constantState?.newDrawable()?.mutate() ?: pink) }
                    replacing = false
                    Log.i(TAG, "replaced headset image ${drawable.intrinsicWidth}x${drawable.intrinsicHeight}")
                }
            }
            cls.declaredMethods.filter { it.name == "setImageResource" }.forEach { method ->
                method.isAccessible = true
                hookAfter(method) {
                    if (replacing) return@hookAfter
                    val view = instance as? ImageView ?: return@hookAfter
                    val drawable = view.drawable ?: return@hookAfter
                    if (!isLarge(view, drawable)) return@hookAfter
                    val pink = loadPink(view.context) ?: return@hookAfter
                    replacing = true
                    runCatching { view.setImageDrawable(pink.constantState?.newDrawable()?.mutate() ?: pink) }
                    replacing = false
                    Log.i(TAG, "replaced headset image resource")
                }
            }
            cls.declaredMethods.filter { it.name == "setImageBitmap" }.forEach { method ->
                method.isAccessible = true
                hookAfter(method) {
                    if (replacing) return@hookAfter
                    val view = instance as? ImageView ?: return@hookAfter
                    val bitmap = args.getOrNull(0) as? android.graphics.Bitmap ?: return@hookAfter
                    if (bitmap.width < 400 || bitmap.height < 250) return@hookAfter
                    val pink = loadPink(view.context) ?: return@hookAfter
                    replacing = true
                    runCatching { view.setImageDrawable(pink.constantState?.newDrawable()?.mutate() ?: pink) }
                    replacing = false
                    Log.i(TAG, "replaced headset bitmap ${bitmap.width}x${bitmap.height}")
                }
            }
            // Compose/Coil paths decode bitmaps directly without ImageView.
            val bf = findClass("android.graphics.BitmapFactory")
            bf.declaredMethods.filter { it.name == "decodeResource" || it.name == "decodeStream" || it.name == "decodeByteArray" }.forEach { method ->
                method.isAccessible = true
                hookAfter(method) {
                    val bitmap = result as? android.graphics.Bitmap ?: return@hookAfter
                    if (bitmap.width < 400 || bitmap.height < 250) return@hookAfter
                    // Only swap near-square/wide product renders, not wallpapers.
                    if (bitmap.width > bitmap.height * 2) return@hookAfter
                    val ctx = currentContext() ?: return@hookAfter
                    val pink = loadPink(ctx) as? BitmapDrawable ?: return@hookAfter
                    result = pink.bitmap
                    Log.i(TAG, "replaced decoded bitmap ${bitmap.width}x${bitmap.height}")
                }
            }
            val res = findClass("android.content.res.Resources")
            res.declaredMethods.filter { it.name == "getDrawable" || it.name == "getDrawableForDensity" }.forEach { method ->
                method.isAccessible = true
                hookAfter(method) {
                    val drawable = result as? Drawable ?: return@hookAfter
                    if (drawable.intrinsicWidth < 400 || drawable.intrinsicHeight < 250) return@hookAfter
                    if (drawable.intrinsicWidth > drawable.intrinsicHeight * 2) return@hookAfter
                    val ctx = currentContext() ?: return@hookAfter
                    val pink = loadPink(ctx) ?: return@hookAfter
                    result = pink.constantState?.newDrawable()?.mutate() ?: pink
                    Log.i(TAG, "replaced resource drawable ${drawable.intrinsicWidth}x${drawable.intrinsicHeight}")
                }
            }
            val decoder = findClass("android.graphics.ImageDecoder")
            decoder.declaredMethods.filter { it.name == "decodeDrawable" || it.name == "decodeBitmap" }.forEach { method ->
                method.isAccessible = true
                hookAfter(method) {
                    val ctx = currentContext() ?: return@hookAfter
                    when (val r = result) {
                        is Drawable -> {
                            if (r.intrinsicWidth < 400 || r.intrinsicHeight < 250) return@hookAfter
                            val pink = loadPink(ctx) ?: return@hookAfter
                            result = pink.constantState?.newDrawable()?.mutate() ?: pink
                            Log.i(TAG, "replaced ImageDecoder drawable ${r.intrinsicWidth}x${r.intrinsicHeight}")
                        }
                        is android.graphics.Bitmap -> {
                            if (r.width < 400 || r.height < 250) return@hookAfter
                            val pink = loadPink(ctx) as? BitmapDrawable ?: return@hookAfter
                            result = pink.bitmap
                            Log.i(TAG, "replaced ImageDecoder bitmap ${r.width}x${r.height}")
                        }
                    }
                }
            }
        }.onFailure { Log.w(TAG, "headset image hook failed", it) }
    }

    private fun isLarge(view: ImageView, drawable: Drawable): Boolean {
        val w = maxOf(drawable.intrinsicWidth, view.width)
        val h = maxOf(drawable.intrinsicHeight, view.height)
        return w >= 400 && h >= 250
    }

    private fun currentContext(): Context? = runCatching {
        val at = Class.forName("android.app.ActivityThread")
        at.getMethod("currentApplication").invoke(null) as? Context
    }.getOrNull()

    private fun loadPink(context: Context): Drawable? {
        pinkDrawable?.let { return it }
        return runCatching {
            val bytes = android.util.Base64.decode(PINK_B64, android.util.Base64.DEFAULT)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            BitmapDrawable(context.resources, bitmap).also { pinkDrawable = it }
        }.onFailure { Log.w(TAG, "load pink image failed", it) }.getOrNull()
    }
}
