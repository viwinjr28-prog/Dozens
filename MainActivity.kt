package com.example.oneuilauncher

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*

class AppItem(val pkg: String, val label: String, val icon: Drawable)

class MainActivity : Activity() {
    private lateinit var p: SharedPreferences
    private lateinit var home: LinearLayout
    private lateinit var dock: LinearLayout
    private lateinit var freq: LinearLayout
    private lateinit var drawer: LinearLayout
    private lateinit var grid: GridView
    private lateinit var search: EditText
    private lateinit var date: TextClock
    private lateinit var info: TextView
    private lateinit var note: TextView
    private val admin by lazy { ComponentName(this, LockAdmin::class.java) }
    private var apps = listOf<AppItem>()
    private val shown = mutableListOf<AppItem>()
    private var torch = false
    private val ad = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, v: View?, g: ViewGroup?): View = cell(shown[i], true)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun lp(w: Int, h: Int, wt: Float) = LinearLayout.LayoutParams(w, h, wt)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        p = getSharedPreferences("launcher", MODE_PRIVATE)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        home = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(64), dp(20), dp(28))
        }
        val clock = TextClock(this).apply {
            format12Hour = "h:mm"; format24Hour = "H:mm"; textSize = 68f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        date = TextClock(this).apply {
            format12Hour = "EEEE, MMMM d"; format24Hour = "EEEE, MMMM d"; textSize = 16f
        }
        info = TextView(this).apply { textSize = 13f; setTextColor(Color.WHITE) }
        val torchBtn = TextView(this).apply {
            text = "🔦"; textSize = 22f; setPadding(dp(14), 0, 0, 0)
            setOnClickListener { toggleTorch() }
        }
        val infoRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(14))
            addView(info); addView(torchBtn)
        }
        note = TextView(this).apply {
            textSize = 14f; setTextColor(Color.WHITE); setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0x44000000) }
            setOnClickListener { editNote() }
        }
        freq = LinearLayout(this).apply { setPadding(0, 0, 0, dp(12)) }
        dock = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(30).toFloat(); setColor(0x55000000) }
        }
        home.addView(clock)
        home.addView(date)
        home.addView(infoRow)
        home.addView(note, lp(-1, -2, 0f).apply { bottomMargin = dp(12) })
        home.addView(View(this), lp(1, 0, 1f))
        home.addView(freq)
        home.addView(dock)

        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent?) = true
            override fun onDoubleTap(e: MotionEvent?): Boolean { lockScreen(); return true }
            override fun onFling(a: MotionEvent?, b: MotionEvent?, vx: Float, vy: Float): Boolean {
                if (vy < -800) openDrawer() else if (vy > 800) pullShade()
                return true
            }
            override fun onLongPress(e: MotionEvent?) { settings() }
        })
        home.setOnTouchListener { _, e -> gd.onTouchEvent(e) }

        drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#EE101018"))
            setPadding(dp(12), dp(56), dp(12), 0)
            visibility = View.GONE
        }
        search = EditText(this).apply {
            hint = "Search apps (Enter = web search)"; setSingleLine()
            setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#99FFFFFF"))
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, id, _ ->
                if (id == EditorInfo.IME_ACTION_SEARCH) {
                    val q = text.toString()
                    if (shown.size == 1) launch(shown[0])
                    else if (q.isNotBlank()) startActivity(Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))))
                    true
                } else false
            }
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { filter(s.toString()) }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        grid = GridView(this).apply {
            adapter = ad
            selector = ColorDrawable(0)
            setOnItemClickListener { _, _, i, _ -> launch(shown[i]) }
            setOnItemLongClickListener { _, _, i, _ -> menu(shown[i]); true }
        }
        drawer.addView(search)
        drawer.addView(grid, LinearLayout.LayoutParams(-1, -1))

        val root = FrameLayout(this)
        root.addView(home, FrameLayout.LayoutParams(-1, -1))
        root.addView(drawer, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); load(); applyStyle() }
    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); if (drawer.visibility == View.VISIBLE) closeDrawer() }
    override fun onBackPressed() { if (drawer.visibility == View.VISIBLE) closeDrawer() }

    // ---------- data ----------
    private fun hidden(): Set<String> = p.getStringSet("hidden", emptySet())!!.toSet()
    private fun locked(): Set<String> = p.getStringSet("locked", emptySet())!!.toSet()
    private fun uses(pkg: String) = p.getInt("c_$pkg", 0)
    private fun dockList(): List<String> =
        p.getString("dock", null)?.split(",")?.filter { it.isNotEmpty() } ?: apps.take(4).map { it.pkg }
    private fun setDock(l: List<String>) {
        p.edit().putString("dock", l.distinct().take(5).joinToString(",")).apply(); applyStyle()
    }

    private fun load() {
        val hid = hidden()
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list = packageManager.queryIntentActivities(q, 0)
            .filter { it.activityInfo.packageName != packageName && it.activityInfo.packageName !in hid }
            .distinctBy { it.activityInfo.packageName }
            .map {
                val k = it.activityInfo.packageName
                AppItem(k, p.getString("n_$k", null) ?: it.loadLabel(packageManager).toString(), it.loadIcon(packageManager))
            }
        apps = if (p.getInt("sort", 0) == 1)
            list.sortedWith(compareByDescending<AppItem> { uses(it.pkg) }.thenBy { it.label.lowercase() })
        else list.sortedBy { it.label.lowercase() }
        filter(search.text.toString())
    }

    private fun filter(q: String) {
        shown.clear(); shown.addAll(apps.filter { it.label.contains(q, true) }); ad.notifyDataSetChanged()
    }

    // ---------- UI ----------
    private fun applyStyle() {
        grid.numColumns = p.getInt("cols", 4)
        date.setTextColor(p.getInt("accent", Color.parseColor("#3E91FF")))
        home.setBackgroundColor(Color.argb(p.getInt("dim", 20) * 255 / 100, 0, 0, 0))
        note.text = p.getString("note", "")?.ifBlank { "📝 Tap to add a quick note" }
        dock.removeAllViews()
        dockList().mapNotNull { k -> apps.find { it.pkg == k } }.forEach { a ->
            dock.addView(tappable(cell(a, false), a), lp(0, -2, 1f))
        }
        freq.removeAllViews()
        apps.filter { uses(it.pkg) > 0 }.sortedByDescending { uses(it.pkg) }.take(4).forEach { a ->
            freq.addView(tappable(cell(a, true), a), lp(0, -2, 1f))
        }
        ad.notifyDataSetChanged()
        updateInfo()
    }

    private fun tappable(v: View, a: AppItem): View = v.apply {
        setOnClickListener { launch(a) }
        setOnLongClickListener { menu(a); true }
    }

    private fun updateInfo() {
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = b?.let { it.getIntExtra("level", 0) * 100 / it.getIntExtra("scale", 100).coerceAtLeast(1) } ?: 0
        val mi = ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        val gb = 1024.0 * 1024 * 1024
        info.text = "🔋 $lvl%%   RAM %.1f / %.1f GB".format((mi.totalMem - mi.availMem) / gb, mi.totalMem / gb)
    }

    private fun cell(a: AppItem, label: Boolean): View {
        val l = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        val s = dp(p.getInt("size", 52))
        val r = dp(p.getInt("radius", 16)).toFloat()
        l.addView(ImageView(this).apply {
            setImageDrawable(a.icon)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, minOf(r, v.width / 2f)) }
            }
            clipToOutline = true
        }, LinearLayout.LayoutParams(s, s))
        if (label && p.getBoolean("labels", true)) l.addView(TextView(this).apply {
            text = (if (a.pkg in locked()) "🔒 " else "") + a.label
            setTextColor(Color.WHITE); textSize = 11f; maxLines = 1
            ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        })
        return l
    }

    private fun openDrawer() {
        search.setText("")
        drawer.visibility = View.VISIBLE
        drawer.translationY = home.height.toFloat()
        drawer.animate().translationY(0f).setDuration(220).start()
    }

    private fun closeDrawer() {
        drawer.animate().translationY(home.height.toFloat()).setDuration(200)
            .withEndAction { drawer.visibility = View.GONE }.start()
    }

    // ---------- actions ----------
    private fun launch(a: AppItem) {
        fun go() {
            p.edit().putInt("c_" + a.pkg, uses(a.pkg) + 1).apply()
            packageManager.getLaunchIntentForPackage(a.pkg)?.let { startActivity(it) }
            if (drawer.visibility == View.VISIBLE) closeDrawer()
        }
        if (a.pkg in locked()) askPin("PIN for " + a.label) {
            if (it == p.getString("pin", null)) go() else toast("Wrong PIN")
        } else go()
    }

    private fun askPin(t: String, ok: (String) -> Unit) {
        val e = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        AlertDialog.Builder(this).setTitle(t).setView(e).setPositiveButton("OK") { _, _ -> ok(e.text.toString()) }.show()
    }

    private fun toggleLock(a: AppItem) {
        val l = locked(); val pin = p.getString("pin", null)
        if (a.pkg in l) askPin("PIN to unlock") {
            if (it == pin) { p.edit().putStringSet("locked", l - a.pkg).apply(); applyStyle() } else toast("Wrong PIN")
        } else if (pin == null) askPin("Choose a PIN (4+ digits)") {
            if (it.length >= 4) { p.edit().putString("pin", it).putStringSet("locked", l + a.pkg).apply(); applyStyle() }
            else toast("Too short")
        } else { p.edit().putStringSet("locked", l + a.pkg).apply(); applyStyle() }
    }

    private fun editNote() {
        val e = EditText(this).apply { setText(p.getString("note", "")); minLines = 3 }
        AlertDialog.Builder(this).setTitle("Quick note").setView(e).setPositiveButton("Save") { _, _ ->
            p.edit().putString("note", e.text.toString()).apply(); applyStyle()
        }.show()
    }

    private fun toggleTorch() {
        try {
            val cm = getSystemService(CameraManager::class.java)
            torch = !torch
            cm.setTorchMode(cm.cameraIdList[0], torch)
        } catch (e: Exception) { torch = !torch; toast("Torch not available") }
    }

    private fun requestAdmin() {
        startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin))
    }

    private fun lockScreen() {
        val dpm = getSystemService(DevicePolicyManager::class.java)
        if (dpm.isAdminActive(admin)) dpm.lockNow() else requestAdmin()
    }

    private fun pullShade() {
        try {
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel")
                .invoke(getSystemService("statusbar"))
        } catch (e: Exception) { toast("Pull-down not supported on this ROM") }
    }

    // ---------- menus ----------
    private fun pick(title: String, items: List<String>, f: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setItems(items.toTypedArray()) { _, i -> f(i) }.show()
    }

    private fun menu(a: AppItem) = pick(a.label, listOf("Rename", "Hide", "Add to dock", "Remove from dock",
        if (a.pkg in locked()) "Unlock app" else "Lock app (PIN)", "App info", "Uninstall")) {
        when (it) {
            0 -> {
                val e = EditText(this).apply { setText(a.label) }
                AlertDialog.Builder(this).setTitle("Rename").setView(e)
                    .setPositiveButton("Save") { _, _ ->
                        p.edit().putString("n_" + a.pkg, e.text.toString().ifBlank { a.label }).apply()
                        load(); applyStyle()
                    }.show()
            }
            1 -> { p.edit().putStringSet("hidden", hidden() + a.pkg).apply(); load(); applyStyle() }
            2 -> setDock(dockList() + a.pkg)
            3 -> setDock(dockList() - a.pkg)
            4 -> toggleLock(a)
            5 -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg)))
            6 -> startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg)))
        }
    }

    private fun quick() {
        val l = listOf("Wi-Fi" to Settings.ACTION_WIFI_SETTINGS, "Bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS,
            "Display" to Settings.ACTION_DISPLAY_SETTINGS, "Sound" to Settings.ACTION_SOUND_SETTINGS,
            "Battery saver" to Settings.ACTION_BATTERY_SAVER_SETTINGS, "Storage" to Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
            "All apps" to Settings.ACTION_APPLICATION_SETTINGS, "Date & time" to Settings.ACTION_DATE_SETTINGS,
            "Developer options" to Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, "System settings" to Settings.ACTION_SETTINGS)
        pick("Quick settings", l.map { it.first }) { try { startActivity(Intent(l[it].second)) } catch (e: Exception) { toast("Not available") } }
    }

    private fun num(t: String, k: String, v: List<Int>) =
        pick(t, v.map { "$it" }) { p.edit().putInt(k, v[it]).apply(); applyStyle() }

    private fun settings() = pick("Launcher settings", listOf("Grid columns", "Icon size", "Icon roundness",
        "Accent color", "Background dim", "Icon labels on/off", "Sort: A-Z / most used",
        "Enable double-tap lock", "Unhide all apps", "Set as default home", "Wallpaper", "Quick settings")) {
        when (it) {
            0 -> num("Columns", "cols", listOf(3, 4, 5, 6))
            1 -> num("Icon size (dp)", "size", listOf(40, 48, 56, 64))
            2 -> num("Roundness (dp)", "radius", listOf(0, 8, 16, 26, 100))
            3 -> {
                val c = listOf("Blue" to "#3E91FF", "Green" to "#4CD964", "Pink" to "#FF5C8A", "Orange" to "#FF9500")
                pick("Accent color", c.map { x -> x.first }) { j ->
                    p.edit().putInt("accent", Color.parseColor(c[j].second)).apply(); applyStyle()
                }
            }
            4 -> num("Background dim (%)", "dim", listOf(0, 20, 40, 60))
            5 -> { p.edit().putBoolean("labels", !p.getBoolean("labels", true)).apply(); applyStyle() }
            6 -> { p.edit().putInt("sort", 1 - p.getInt("sort", 0)).apply(); load(); applyStyle() }
            7 -> requestAdmin()
            8 -> { p.edit().remove("hidden").apply(); load(); applyStyle() }
            9 -> startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
            10 -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"))
            11 -> quick()
        }
    }
}
