package com.crossdarkrix.androscp

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var sessions: MutableList<Session>
    private lateinit var listView: ListView
    private lateinit var adapter: BaseAdapter
    private var seenThemeVersion = 0
    private var seenLangVersion = 0

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized && (Ui.themeVersion != seenThemeVersion || L.version != seenLangVersion)) {
            recreate()
            return
        }
        // Sessions may have been added or edited from the browser's
        // tab picker while this screen sat in the back stack. Reload
        // them, so a save from here can never overwrite newer entries
        // with this screen's stale in-memory copy.
        if (::sessions.isInitialized && ::adapter.isInitialized) {
            sessions = SessionStore.load(this)
            adapter.notifyDataSetChanged()
        }
    }

    // The settings (i) button lives in the action bar, so the subtitle
    // below it gets the full width and never clips.
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        val item = menu.add(0, MENU_SETTINGS, 0, "ⓘ")
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == MENU_SETTINGS) {
            startActivity(Intent(this, SettingsActivity::class.java))
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    companion object {
        private const val MENU_SETTINGS = 1
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        L.init(this)
        seenThemeVersion = Ui.themeVersion
        seenLangVersion = L.version
        sessions = SessionStore.load(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.windowBackground(this@MainActivity)
            setPadding(Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 12),
                Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 12))
        }
        Ui.applyInsets(root)

        val sub = TextView(this).apply {
            text = L.s("app_subtitle")
            textSize = 13f
            setTextColor(Ui.TEXT_SUB)
            setPadding(0, 0, 0, Ui.dp(this@MainActivity, 10))
        }
        root.addView(sub)

        if (!Environment.isExternalStorageManager()) {
            val permBtn = Ui.toolButton(this, L.s("perm_storage")) {
                try {
                    val i = Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:$packageName"))
                    startActivity(i)
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            }
            root.addView(permBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(this@MainActivity, 8)
            })
        }

        val addBtn = Ui.primaryButton(this, L.s("add_session")) { editSession(-1) }
        root.addView(addBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Ui.dp(this@MainActivity, 10)
        })

        listView = ListView(this).apply {
            background = Ui.panel(this@MainActivity)
            divider = null
            setPadding(Ui.dp(this@MainActivity, 6), Ui.dp(this@MainActivity, 6),
                Ui.dp(this@MainActivity, 6), Ui.dp(this@MainActivity, 6))
        }
        adapter = object : BaseAdapter() {
            override fun getCount() = sessions.size
            override fun getItem(pos: Int) = sessions[pos]
            override fun getItemId(pos: Int) = pos.toLong()
            override fun getView(pos: Int, convert: View?, parent: ViewGroup?): View {
                val s = sessions[pos]
                val tv = (convert as? TextView) ?: TextView(this@MainActivity).apply {
                    setPadding(Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 12),
                        Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 12))
                    textSize = 15f
                    setTextColor(Ui.TEXT)
                }
                tv.text = "🔑 ${s.name}\n${s.proto.label}  ${s.user}@${s.host}:${s.port}  ${s.basePath}"
                return tv
            }
        }
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, pos, _ ->
            val i = Intent(this, BrowserActivity::class.java)
            i.putExtra("sessionIndex", pos)
            startActivity(i)
        }
        listView.setOnItemLongClickListener { _, _, pos, _ ->
            AlertDialog.Builder(this)
                .setTitle(sessions[pos].name)
                .setItems(arrayOf(L.s("edit"), L.s("delete"))) { _, which ->
                    if (which == 0) {
                        editSession(pos)
                    } else {
                        sessions.removeAt(pos)
                        SessionStore.save(this, sessions)
                        adapter.notifyDataSetChanged()
                    }
                }
                .show()
            true
        }
        root.addView(listView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val foot = TextView(this).apply {
            text = "AndroSCP v0.7.3"
            textSize = 11f
            setTextColor(Ui.TEXT_SUB)
            setPadding(0, Ui.dp(this@MainActivity, 8), 0, 0)
        }
        root.addView(foot)
        setContentView(root)

        // If the previous run died while foregrounded (OOM kill or a
        // crash), offer the diagnostic log full-screen once.
        if (Diag.prevAbnormal && !Diag.abnormalShown) {
            Diag.abnormalShown = true
            Diag.log("showing diagnostics after abnormal exit")
            startActivity(Intent(this, DiagActivity::class.java)
                .putExtra("auto", true))
        }
    }

    private fun editSession(index: Int) {
        SessionEditor.show(this, sessions, index) {
            adapter.notifyDataSetChanged()
        }
    }
}
