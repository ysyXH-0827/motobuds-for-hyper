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
            val stream = HeadsetImageHook::class.java.classLoader
                ?.getResourceAsStream("res/drawable-nodpi/img_box.png")
            val bitmap = if (stream != null) {
                BitmapFactory.decodeStream(stream)
            } else {
                val moduleContext = context.createPackageContext(MODULE_PACKAGE, 0)
                val resId = moduleContext.resources.getIdentifier("img_box", "drawable", MODULE_PACKAGE)
                if (resId == 0) return null
                BitmapFactory.decodeResource(moduleContext.resources, resId)
            } ?: return null
            BitmapDrawable(context.resources, bitmap).also { pinkDrawable = it }
        }.onFailure { Log.w(TAG, "load pink image failed", it) }.getOrNull()
    }
}
