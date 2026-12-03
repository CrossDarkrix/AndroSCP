package com.crossdarkrix.androscp

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Dual-pane browser. Each open connection is a tab with its own session,
 * history and pane state; the UI binds to the active tab.
 */
class BrowserActivity : Activity() {

    class TNode(val name: String, val path: String, var isDir: Boolean, val depth: Int) {
        var expanded = false
        var loaded = false
        var size = 0L
        var mtime = 0L
        var perm = ""
        val children = mutableListOf<TNode>()
    }

    class TabState(val session: Session, val sessionIndex: Int) {
        var fs: RemoteFs? = null
        var connected = false
        var connecting = false
        var autoReconnUsed = false
        var rootFallbackUsed = false
        var listInFlight = false
        var remotePath: String = session.basePath.ifBlank { "/" }
        var remoteEntries: List<REntry> = emptyList()
        val remoteSel = linkedSetOf<String>()
        var localPath: File = Environment.getExternalStorageDirectory()
        var localFiles: List<File> = emptyList()
        val localSel = linkedSetOf<String>()
        var lastPane = "remote"
        val remoteBack = ArrayDeque<String>()
        val remoteFwd = ArrayDeque<String>()
        val localBack = ArrayDeque<File>()
        val localFwd = ArrayDeque<File>()
        var remoteTreeMode = false
        var localTreeMode = false
        var remoteRoot: TNode? = null
        var localRoot: TNode? = null
        var remoteVisible: List<TNode> = emptyList()
        var localVisible: List<TNode> = emptyList()
        var remoteTreeSelPath = ""
        var localTreeSelPath = ""
    }

    private val tabs = mutableListOf<TabState>()
    private var activeIndex = 0
    private fun tab(): TabState = tabs[activeIndex]

    private lateinit var tabStrip: LinearLayout
    private lateinit var remotePanel: LinearLayout
    private lateinit var localPanel: LinearLayout
    private lateinit var remoteList: ListView
    private lateinit var localList: ListView
    private lateinit var remoteAddr: TextView
    private lateinit var localAddr: TextView
    private lateinit var remoteAddrScroll: HorizontalScrollView
    private lateinit var localAddrScroll: HorizontalScrollView
    private lateinit var remoteBackBtn: Button
    private lateinit var remoteFwdBtn: Button
    private lateinit var localBackBtn: Button
    private lateinit var localFwdBtn: Button
    private lateinit var remoteTreeBtn: ImageButton
    private lateinit var localTreeBtn: ImageButton
    private lateinit var statusTv: TextView
    private lateinit var progress: ProgressBar
    private lateinit var sshBtn: ImageButton

    private val io = Executors.newSingleThreadExecutor()

    /** Submit background work. Once the activity is being destroyed
     *  the executor is shut down and execute() throws
     *  RejectedExecutionException; left uncaught, that exception
     *  killed the whole process in the field (diagnostics,
     *  2026-12-03). Drop late tasks silently instead. */
    private fun ioExec(task: () -> Unit) {
        try {
            io.execute { task() }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            Diag.log("io task dropped: executor shut down")
        }
    }
    private val dateFmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.JAPAN)
    private var seenThemeVersion = 0
    private var seenLangVersion = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        L.init(this)
        seenThemeVersion = Ui.themeVersion
        seenLangVersion = L.version
        Thumbs.enabled = ThemeStore.thumbs(this)
        val idx = intent.getIntExtra("sessionIndex", -1)
        val all = SessionStore.load(this)
        if (idx < 0 || idx >= all.size) {
            finish()
            return
        }
        title = "AndroSCP"
        tabs.add(TabState(all[idx], idx))
        buildUi()
        bindTab()
        connect(tab())
    }

    override fun onResume() {
        super.onResume()
        if (Ui.themeVersion != seenThemeVersion || L.version != seenLangVersion) {
            recreate()
            return
        }
        if (tabs.isEmpty()) return
        val t = tab()
        if (t.connected) refreshRemote()
        if (::localList.isInitialized) refreshLocal()
    }

    override fun onBackPressed() {
        if (tabs.isEmpty()) {
            super.onBackPressed()
            return
        }
        val t = tab()
        if (t.lastPane == "remote" && t.remoteBack.isNotEmpty()) {
            navRemoteBack()
        } else if (t.lastPane == "local" && t.localBack.isNotEmpty()) {
            navLocalBack()
        } else {
            super.onBackPressed()
        }
    }

    // ---- UI construction -----------------------------------------------------

    private fun buildUi() {
        val landscape = resources.configuration.orientation ==
            Configuration.ORIENTATION_LANDSCAPE
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.windowBackground(this@BrowserActivity)
            setPadding(Ui.dp(this@BrowserActivity, 10), Ui.dp(this@BrowserActivity, 8),
                Ui.dp(this@BrowserActivity, 10), Ui.dp(this@BrowserActivity, 8))
        }
        Ui.applyInsets(root)

        // Tab strip: one chip per open connection, + to add, i for settings.
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabStrip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabStrip)
        }
        tabRow.addView(tabScroll, LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val addTabBtn = Ui.toolButton(this, "＋", L.s("add_connection")) { pickSessionToOpen() }
        tabRow.addView(addTabBtn, LinearLayout.LayoutParams(
            Ui.dp(this, 44), Ui.dp(this, 38)).apply {
            marginStart = Ui.dp(this@BrowserActivity, 6)
        })
        val infoBtn = Ui.toolButton(this, "ⓘ", L.s("settings")) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        tabRow.addView(infoBtn, LinearLayout.LayoutParams(
            Ui.dp(this, 44), Ui.dp(this, 38)).apply {
            marginStart = Ui.dp(this@BrowserActivity, 6)
        })
        root.addView(tabRow)

        // Panes
        val panes = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        }
        remotePanel = buildPane(L.s("pane_remote"), true)
        localPanel = buildPane(L.s("pane_local"), false)
        val lp = if (landscape) {
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        } else {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        if (landscape) lp.marginEnd = Ui.dp(this, 8) else lp.bottomMargin = Ui.dp(this, 8)
        panes.addView(remotePanel, lp)
        panes.addView(localPanel, LinearLayout.LayoutParams(
            if (landscape) 0 else LinearLayout.LayoutParams.MATCH_PARENT,
            if (landscape) LinearLayout.LayoutParams.MATCH_PARENT else 0, 1f))
        root.addView(panes, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = Ui.dp(this@BrowserActivity, 8)
            bottomMargin = Ui.dp(this@BrowserActivity, 8)
        })

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = View.GONE
        }
        root.addView(progress)
        statusTv = TextView(this).apply {
            textSize = 13f
            setTextColor(Ui.TEXT_SUB)
        }
        root.addView(statusTv)

        // Command bar: one flat bar with the unified button style, at the bottom.
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.panel(this@BrowserActivity)
            setPadding(Ui.dp(this@BrowserActivity, 6), Ui.dp(this@BrowserActivity, 6),
                Ui.dp(this@BrowserActivity, 2), Ui.dp(this@BrowserActivity, 6))
        }
        fun iconBtn(icon: String, tip: String, fn: () -> Unit): ImageButton {
            val b = Ui.iconButton(this, icon, tip, fn)
            bar.addView(b, LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = Ui.dp(this@BrowserActivity, 4)
            })
            return b
        }
        iconBtn("download", L.s("menu_download")) { downloadSelected() }
        iconBtn("upload", L.s("menu_upload")) { uploadSelected() }
        iconBtn("edit", L.s("menu_edit")) { openEditor() }
        iconBtn("new", L.s("tip_new")) { mkdir() }
        iconBtn("rename", L.s("menu_rename")) { rename() }
        iconBtn("delete", L.s("menu_delete")) { deleteSelected() }
        iconBtn("refresh", L.s("tip_refresh")) { refreshRemote(); refreshLocal() }
        sshBtn = iconBtn("ssh", "SSH") { openTerminal() }
        sshBtn.visibility = View.GONE
        root.addView(bar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@BrowserActivity, 6)
        })
        setContentView(root)
    }

    private fun buildPane(titleText: String, isRemote: Boolean): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@BrowserActivity, 8), Ui.dp(this@BrowserActivity, 6),
                Ui.dp(this@BrowserActivity, 8), Ui.dp(this@BrowserActivity, 6))
        }
        // Row 1: pane name, tree toggle, up
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(TextView(this).apply {
            text = titleText
            textSize = 14f
            setTextColor(if (isRemote) Ui.ACCENT else Color.rgb(120, 190, 255))
            setPadding(0, 0, Ui.dp(this@BrowserActivity, 8), 0)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val treeBtn = Ui.iconButton(this, "tree", L.s("tree")) {
            if (isRemote) setRemoteTreeMode(!tab().remoteTreeMode)
            else setLocalTreeMode(!tab().localTreeMode)
        }
        if (isRemote) remoteTreeBtn = treeBtn else localTreeBtn = treeBtn
        head.addView(treeBtn, LinearLayout.LayoutParams(
            Ui.dp(this, 44), Ui.dp(this, 38)).apply {
            marginStart = Ui.dp(this@BrowserActivity, 6)
        })
        val upBtn = Ui.toolButton(this, "↑", L.s("up_dir")) {
            val t = tab()
            if (isRemote) {
                if (t.remotePath != "/") navRemote(parentPath(t.remotePath))
            } else {
                val parent = t.localPath.parentFile
                if (parent != null) navLocal(parent)
            }
        }
        head.addView(upBtn, LinearLayout.LayoutParams(
            Ui.dp(this, 44), Ui.dp(this, 38)).apply {
            marginStart = Ui.dp(this@BrowserActivity, 6)
        })
        panel.addView(head)

        // Row 2: back / forward / address bar (full path as text, tap to edit)
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, Ui.dp(this@BrowserActivity, 6), 0, 0)
        }
        val backBtn = Ui.toolButton(this, "◀", L.s("nav_back")) {
            if (isRemote) navRemoteBack() else navLocalBack()
        }
        navRow.addView(backBtn, LinearLayout.LayoutParams(
            Ui.dp(this, 40), Ui.dp(this, 36)))
        val fwdBtn = Ui.toolButton(this, "▶", L.s("nav_fwd")) {
            if (isRemote) navRemoteFwd() else navLocalFwd()
        }
        navRow.addView(fwdBtn, LinearLayout.LayoutParams(
            Ui.dp(this, 40), Ui.dp(this, 36)).apply {
            marginStart = Ui.dp(this@BrowserActivity, 4)
        })
        val addr = TextView(this).apply {
            textSize = 12.5f
            setTextColor(Ui.TEXT)
            setSingleLine(true)
            setPadding(Ui.dp(this@BrowserActivity, 10), Ui.dp(this@BrowserActivity, 8),
                Ui.dp(this@BrowserActivity, 10), Ui.dp(this@BrowserActivity, 8))
            background = Ui.panel(this@BrowserActivity)
            setOnClickListener { editAddress(isRemote) }
        }
        val addrScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(addr)
        }
        navRow.addView(addrScroll, LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = Ui.dp(this@BrowserActivity, 6)
        })
        if (isRemote) {
            remoteBackBtn = backBtn
            remoteFwdBtn = fwdBtn
            remoteAddr = addr
            remoteAddrScroll = addrScroll
        } else {
            localBackBtn = backBtn
            localFwdBtn = fwdBtn
            localAddr = addr
            localAddrScroll = addrScroll
        }
        panel.addView(navRow)

        val list = ListView(this).apply {
            divider = null
            setPadding(0, Ui.dp(this@BrowserActivity, 4), 0, 0)
        }
        if (isRemote) {
            remoteList = list
            list.setOnItemClickListener { _, _, pos, _ ->
                val t = tab()
                t.lastPane = "remote"
                markActivePane()
                if (t.remoteTreeMode) {
                    remoteTreeClick(pos)
                    return@setOnItemClickListener
                }
                val e = t.remoteEntries[pos]
                if (e.isDir) {
                    navRemote(joinPath(t.remotePath, e.name))
                } else {
                    toggle(t.remoteSel, e.name)
                    (remoteList.adapter as BaseAdapter).notifyDataSetChanged()
                    updateSelStatus()
                }
            }
            list.setOnItemLongClickListener { _, _, pos, _ ->
                tab().lastPane = "remote"
                markActivePane()
                if (tab().remoteTreeMode) remoteTreeLongClick(pos) else showRemoteMenu(pos)
                true
            }
        } else {
            localList = list
            list.setOnItemClickListener { _, _, pos, _ ->
                val t = tab()
                t.lastPane = "local"
                markActivePane()
                if (t.localTreeMode) {
                    localTreeClick(pos)
                    return@setOnItemClickListener
                }
                val f = t.localFiles[pos]
                if (f.isDirectory) {
                    navLocal(f)
                } else {
                    toggle(t.localSel, f.name)
                    (localList.adapter as BaseAdapter).notifyDataSetChanged()
                    updateSelStatus()
                }
            }
            list.setOnItemLongClickListener { _, _, pos, _ ->
                tab().lastPane = "local"
                markActivePane()
                if (tab().localTreeMode) localTreeLongClick(pos) else showLocalMenu(pos)
                true
            }
        }
        panel.addView(list, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return panel
    }

    private fun markActivePane() {
        if (!::remotePanel.isInitialized || tabs.isEmpty()) return
        val t = tab()
        remotePanel.background = Ui.panel(this, t.lastPane == "remote")
        localPanel.background = Ui.panel(this, t.lastPane == "local")
    }

    private fun toggle(set: MutableSet<String>, name: String) {
        if (!set.add(name)) set.remove(name)
    }

    private fun updateSelStatus() {
        val t = tab()
        val n = if (t.lastPane == "remote") t.remoteSel.size else t.localSel.size
        if (n > 0) statusTv.text = L.selCount(n)
    }

    // ---- tabs ------------------------------------------------------------------

    private fun renderTabs() {
        tabStrip.removeAllViews()
        for ((i, t) in tabs.withIndex()) {
            val chip = Ui.chip(this, t.session.name)
            if (i == activeIndex) {
                chip.background = Ui.panel(this, active = true)
            }
            chip.setOnClickListener { if (i != activeIndex) switchTab(i) }
            chip.setOnLongClickListener {
                confirmCloseTab(i)
                true
            }
            tabStrip.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = Ui.dp(this@BrowserActivity, 6)
            })
        }
    }

    private fun switchTab(i: Int) {
        activeIndex = i
        bindTab()
        val t = tab()
        if (!t.connected && !t.connecting) connect(t)
    }

    /** The tree/list toggle shows the icon of the mode it switches TO. */
    private fun updateTreeBtn(btn: ImageButton, treeMode: Boolean) {
        btn.setImageBitmap(Icons.get(this, if (treeMode) "list" else "tree", Ui.TEXT))
        val tip = if (treeMode) L.s("list") else L.s("tree")
        btn.tooltipText = tip
        btn.contentDescription = tip
    }

    /** Point every view at the active tab's state. */
    private fun bindTab() {
        val t = tab()
        renderTabs()
        updateTreeBtn(remoteTreeBtn, t.remoteTreeMode)
        updateTreeBtn(localTreeBtn, t.localTreeMode)
        remoteList.adapter =
            if (t.remoteTreeMode) RemoteTreeAdapter() else RemoteAdapter()
        localList.adapter =
            if (t.localTreeMode) LocalTreeAdapter() else LocalAdapter()
        sshBtn.visibility =
            if (t.connected && t.fs is SshExec) View.VISIBLE else View.GONE
        markActivePane()
        updateAddrBars()
        updateNavButtons()
        refreshLocal()
        if (t.connected) refreshRemote()
    }

    private fun pickSessionToOpen() {
        val all = SessionStore.load(this)
        val labels = listOf(L.s("new_connection")) + all.map { it.name }
        AlertDialog.Builder(this)
            .setTitle(L.s("open_tab_title"))
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == 0) {
                    val mutable = all.toMutableList()
                    SessionEditor.show(this, mutable, -1) { newIdx ->
                        tabs.add(TabState(mutable[newIdx], newIdx))
                        switchTab(tabs.size - 1)
                    }
                } else {
                    val idx = which - 1
                    val existing = tabs.indexOfFirst { it.sessionIndex == idx }
                    if (existing >= 0) {
                        switchTab(existing)
                    } else {
                        tabs.add(TabState(all[idx], idx))
                        switchTab(tabs.size - 1)
                    }
                }
            }
            .show()
    }

    private fun confirmCloseTab(i: Int) {
        val t = tabs[i]
        AlertDialog.Builder(this)
            .setTitle(t.session.name)
            .setMessage(L.s("close_tab_msg"))
            .setPositiveButton(L.s("close")) { _, _ ->
                ioExec {
                    try {
                        t.fs?.close()
                    } catch (e: Exception) {
                    }
                }
                tabs.removeAt(i)
                if (tabs.isEmpty()) {
                    finish()
                    return@setPositiveButton
                }
                if (activeIndex >= tabs.size) activeIndex = tabs.size - 1
                bindTab()
            }
            .setNegativeButton(L.s("cancel"), null)
            .show()
    }

    // ---- address bar & history -------------------------------------------------

    private fun updateAddrBars() {
        if (!::remoteAddr.isInitialized || tabs.isEmpty()) return
        val t = tab()
        remoteAddr.text = t.remotePath
        localAddr.text = t.localPath.absolutePath
        remoteAddrScroll.post { remoteAddrScroll.fullScroll(View.FOCUS_RIGHT) }
        localAddrScroll.post { localAddrScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun updateNavButtons() {
        if (!::remoteBackBtn.isInitialized || tabs.isEmpty()) return
        val t = tab()
        remoteBackBtn.isEnabled = t.remoteBack.isNotEmpty()
        remoteBackBtn.alpha = if (t.remoteBack.isNotEmpty()) 1f else 0.35f
        remoteFwdBtn.isEnabled = t.remoteFwd.isNotEmpty()
        remoteFwdBtn.alpha = if (t.remoteFwd.isNotEmpty()) 1f else 0.35f
        localBackBtn.isEnabled = t.localBack.isNotEmpty()
        localBackBtn.alpha = if (t.localBack.isNotEmpty()) 1f else 0.35f
        localFwdBtn.isEnabled = t.localFwd.isNotEmpty()
        localFwdBtn.alpha = if (t.localFwd.isNotEmpty()) 1f else 0.35f
    }

    private fun editAddress(isRemote: Boolean) {
        val t = tab()
        val et = EditText(this).apply {
            setText(if (isRemote) t.remotePath else t.localPath.absolutePath)
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle(L.s("addr_title"))
            .setView(et)
            .setPositiveButton(L.s("addr_go")) { _, _ ->
                val p = et.text.toString().trim()
                if (p.isEmpty()) return@setPositiveButton
                if (isRemote) {
                    var rp = p
                    if (!rp.startsWith("/")) rp = "/$rp"
                    if (rp.length > 1) rp = rp.trimEnd('/')
                    navRemote(rp)
                } else {
                    val f = File(p)
                    if (f.isDirectory) navLocal(f) else toast("${L.s("addr_notfound")}: $p")
                }
            }
            .setNegativeButton(L.s("cancel"), null)
            .show()
    }

    private fun navRemote(newPath: String) {
        val t = tab()
        if (newPath != t.remotePath) {
            t.remoteBack.addLast(t.remotePath)
            t.remoteFwd.clear()
        }
        t.remotePath = newPath
        t.remoteSel.clear()
        refreshRemote()
        updateNavButtons()
    }

    private fun navRemoteBack() {
        val t = tab()
        if (t.remoteBack.isEmpty()) return
        t.remoteFwd.addLast(t.remotePath)
        t.remotePath = t.remoteBack.removeLast()
        t.remoteSel.clear()
        refreshRemote()
        updateNavButtons()
    }

    private fun navRemoteFwd() {
        val t = tab()
        if (t.remoteFwd.isEmpty()) return
        t.remoteBack.addLast(t.remotePath)
        t.remotePath = t.remoteFwd.removeLast()
        t.remoteSel.clear()
        refreshRemote()
        updateNavButtons()
    }

    private fun navLocal(newPath: File) {
        val t = tab()
        if (newPath.absolutePath != t.localPath.absolutePath) {
            t.localBack.addLast(t.localPath)
            t.localFwd.clear()
        }
        t.localPath = newPath
        t.localSel.clear()
        refreshLocal()
        updateNavButtons()
    }

    private fun navLocalBack() {
        val t = tab()
        if (t.localBack.isEmpty()) return
        t.localFwd.addLast(t.localPath)
        t.localPath = t.localBack.removeLast()
        t.localSel.clear()
        refreshLocal()
        updateNavButtons()
    }

    private fun navLocalFwd() {
        val t = tab()
        if (t.localFwd.isEmpty()) return
        t.localBack.addLast(t.localPath)
        t.localPath = t.localFwd.removeLast()
        t.localSel.clear()
        refreshLocal()
        updateNavButtons()
    }

    // ---- connection & refresh ----------------------------------------------------

    private fun setStatus(msg: String) {
        runOnUiThread { statusTv.text = msg }
    }

    private fun connect(t: TabState) {
        t.connecting = true
        Diag.log("connect ${t.session.proto.label} ${t.session.host}:${t.session.port} base=${t.session.basePath}")
        setStatus("${L.s("connecting")} ${t.session.proto.label} ${t.session.host}:${t.session.port}")
        ioExec {
            try {
                t.fs = createFs(t.session)
                t.connected = true
                t.connecting = false
                if (t === tab()) {
                    setStatus("${L.s("connected")}: ${t.session.name}")
                    runOnUiThread {
                        if (t.fs is SshExec) sshBtn.visibility = View.VISIBLE
                    }
                    refreshRemote()
                }
            } catch (e: Exception) {
                t.connecting = false
                Diag.log("connect FAILED: ${e.javaClass.simpleName}: ${e.message}")
                if (t === tab()) setStatus("${L.s("conn_error")}: ${e.message}")
            }
        }
    }

    /** Entries as shown in the panes: dot-prefixed (hidden) names are
     *  filtered out unless the user turned them on in settings. */
    private fun visibleEntries(list: List<REntry>): List<REntry> =
        if (ThemeStore.showHidden(this)) list
        else list.filter { !it.name.startsWith(".") }

    private fun refreshRemote() {
        val t = tab()
        val f = t.fs
        if (f == null || !t.connected) return
        // One list at a time per tab: while the server is unreachable,
        // resume events and reconnects otherwise pile up duplicate
        // lists that all fail together (seen in the diagnostics log).
        if (t.listInFlight) {
            Diag.log("list ${t.remotePath} skipped: already in flight")
            return
        }
        t.listInFlight = true
        ioExec {
            try {
                val list = f.list(t.remotePath)
                Diag.log("list ${t.remotePath} -> ${list.size} entries")
                runOnUiThread {
                    if (t === tab()) {
                        t.remoteEntries = visibleEntries(list)
                        t.autoReconnUsed = false
                        t.rootFallbackUsed = false
                        updateAddrBars()
                        (remoteList.adapter as BaseAdapter).notifyDataSetChanged()
                        if (t.remoteTreeMode) {
                            expandRemoteToPath(t, t.remotePath, select = false)
                        }
                    } else {
                        t.remoteEntries = visibleEntries(list)
                    }
                }
            } catch (e: Exception) {
                Diag.log("list ${t.remotePath} FAILED: ${e.javaClass.simpleName}: ${e.message}")
                if (t === tab() && t.connected && !t.autoReconnUsed) {
                    // The connection dropped (idle timeout, network blink):
                    // rebuild it once, silently, instead of showing an error.
                    t.autoReconnUsed = true
                    Diag.log("auto-reconnecting")
                    setStatus(L.s("reconnecting"))
                    ioExec {
                        try {
                            t.fs?.close()
                        } catch (ex: Exception) {
                        }
                        t.connected = false
                        connect(t)
                    }
                } else if (t === tab() && t.remotePath != "/" && !t.rootFallbackUsed) {
                    // The current folder itself is gone (deleted or
                    // renamed elsewhere): retrying it only fails again,
                    // so fall back to the top level and reload there.
                    Diag.log("root fallback from ${t.remotePath}")
                    t.rootFallbackUsed = true
                    t.remotePath = "/"
                    t.remoteSel.clear()
                    if (t.remoteTreeMode) {
                        t.remoteRoot = TNode("/", "/", true, 0)
                        t.remoteTreeSelPath = "/"
                    }
                    setStatus(L.s("folder_gone_home"))
                    refreshRemote()
                } else if (t === tab()) {
                    setStatus("${L.s("list_error_remote")}: ${e.message}")
                }
            } finally {
                t.listInFlight = false
            }
        }
    }

    private fun refreshLocal() {
        val t = tab()
        val files = t.localPath.listFiles()?.toList() ?: emptyList()
        val sorted = files.sortedWith(
            compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
        t.localFiles = if (ThemeStore.showHidden(this)) sorted
            else sorted.filter { !it.name.startsWith(".") }
        updateAddrBars()
        (localList.adapter as BaseAdapter).notifyDataSetChanged()
        if (t.localTreeMode) {
            expandLocalToPath(t, t.localPath, select = false)
        }
    }

    // ---- long-press context menus --------------------------------------------

    private fun showRemoteMenu(pos: Int) {
        val t = tab()
        val e = t.remoteEntries[pos]
        t.remoteSel.clear()
        t.remoteSel.add(e.name)
        (remoteList.adapter as BaseAdapter).notifyDataSetChanged()
        val items = mutableListOf<String>()
        if (e.isDir) items.add(L.s("menu_open")) else items.add(L.s("menu_edit"))
        if (!e.isDir) items.add(L.s("menu_open_with"))
        items.add(L.s("menu_download"))
        items.add(L.s("menu_rename"))
        items.add(L.s("menu_delete"))
        items.add(L.s("menu_details"))
        items.add(L.s("menu_select_all"))
        items.add(L.s("menu_clear_sel"))
        AlertDialog.Builder(this)
            .setTitle(e.name)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    L.s("menu_open") -> navRemote(joinPath(t.remotePath, e.name))
                    L.s("menu_edit") -> openEditor()
                    L.s("menu_open_with") ->
                        openWithRemotePath(t, joinPath(t.remotePath, e.name), e.name)
                    L.s("menu_download") -> downloadSelected()
                    L.s("menu_rename") -> rename()
                    L.s("menu_delete") -> deleteSelected()
                    L.s("menu_select_all") -> {
                        t.remoteSel.clear()
                        for (en in t.remoteEntries) t.remoteSel.add(en.name)
                        (remoteList.adapter as BaseAdapter).notifyDataSetChanged()
                        updateSelStatus()
                    }
                    L.s("menu_clear_sel") -> {
                        t.remoteSel.clear()
                        (remoteList.adapter as BaseAdapter).notifyDataSetChanged()
                    }
                    L.s("menu_details") -> {
                        val kind = if (e.isDir) L.s("kind_folder") else L.s("kind_file")
                        AlertDialog.Builder(this)
                            .setTitle(e.name)
                            .setMessage(
                                "${L.s("d_kind")}: $kind\n" +
                                    "${L.s("d_path")}: ${joinPath(t.remotePath, e.name)}\n" +
                                    "${L.s("d_size")}: ${fmtSize(e.size)} (${e.size} ${L.s("bytes_word")})\n" +
                                    "${L.s("d_modified")}: ${fmtDate(e.mtime)}\n" +
                                    "${L.s("d_perm")}: ${e.perm}")
                            .setPositiveButton(L.s("ok"), null)
                            .show()
                    }
                }
            }
            .show()
    }

    private fun showLocalMenu(pos: Int) {
        val t = tab()
        val f = t.localFiles[pos]
        t.localSel.clear()
        t.localSel.add(f.name)
        (localList.adapter as BaseAdapter).notifyDataSetChanged()
        val items = mutableListOf<String>()
        if (f.isDirectory) items.add(L.s("menu_open")) else items.add(L.s("menu_edit"))
        if (!f.isDirectory) items.add(L.s("menu_open_with"))
        items.add(L.s("menu_upload"))
        items.add(L.s("menu_rename"))
        items.add(L.s("menu_delete"))
        items.add(L.s("menu_details"))
        items.add(L.s("menu_select_all"))
        items.add(L.s("menu_clear_sel"))
        AlertDialog.Builder(this)
            .setTitle(f.name)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    L.s("menu_open") -> navLocal(f)
                    L.s("menu_edit") -> openEditor()
                    L.s("menu_open_with") -> openWithLocalFile(f)
                    L.s("menu_upload") -> uploadSelected()
                    L.s("menu_rename") -> rename()
                    L.s("menu_delete") -> deleteSelected()
                    L.s("menu_select_all") -> {
                        t.localSel.clear()
                        for (lf in t.localFiles) t.localSel.add(lf.name)
                        (localList.adapter as BaseAdapter).notifyDataSetChanged()
                        updateSelStatus()
                    }
                    L.s("menu_clear_sel") -> {
                        t.localSel.clear()
                        (localList.adapter as BaseAdapter).notifyDataSetChanged()
                    }
                    L.s("menu_details") -> {
                        val kind = if (f.isDirectory) L.s("kind_folder") else L.s("kind_file")
                        AlertDialog.Builder(this)
                            .setTitle(f.name)
                            .setMessage(
                                "${L.s("d_kind")}: $kind\n" +
                                    "${L.s("d_path")}: ${f.absolutePath}\n" +
                                    "${L.s("d_size")}: ${fmtSize(f.length())} (${f.length()} ${L.s("bytes_word")})\n" +
                                    "${L.s("d_modified")}: ${fmtDate(f.lastModified())}")
                            .setPositiveButton(L.s("ok"), null)
                            .show()
                    }
                }
            }
            .show()
    }

    // ---- editor & terminal -----------------------------------------------------

    private fun openEditor() {
        val t = tab()
        if (t.lastPane == "local") {
            if (t.localSel.size != 1) {
                toast(L.s("edit_one"))
                return
            }
            val f = File(t.localPath, t.localSel.first())
            if (!f.isFile) return
            val i = Intent(this, EditorActivity::class.java)
            i.putExtra("mode", "local")
            i.putExtra("path", f.absolutePath)
            i.putExtra("name", f.name)
            startActivity(i)
        } else {
            if (t.remoteSel.size != 1) {
                toast(L.s("edit_one"))
                return
            }
            val name = t.remoteSel.first()
            val i = Intent(this, EditorActivity::class.java)
            i.putExtra("mode", "remote")
            i.putExtra("sessionIndex", t.sessionIndex)
            i.putExtra("path", joinPath(t.remotePath, name))
            i.putExtra("name", name)
            startActivity(i)
        }
    }

    private fun openTerminal() {
        val t = tab()
        val i = Intent(this, TerminalActivity::class.java)
        i.putExtra("sessionIndex", t.sessionIndex)
        startActivity(i)
    }

    // ---- open with another app ---------------------------------------------------

    private fun launchOpenWith(file: File, name: String) {
        val uri = ShareProvider.register(this, file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, ShareProvider.mimeOf(name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, L.s("open_with_title")))
        } catch (e: Exception) {
            toast(L.s("open_with_no_app"))
        }
    }

    private fun openWithLocalFile(file: File) {
        if (!file.isFile) return
        launchOpenWith(file, file.name)
    }

    private fun openWithRemotePath(t: TabState, path: String, name: String) {
        val f = t.fs ?: return
        setStatus(L.s("open_with_preparing"))
        ioExec {
            try {
                val dir = File(cacheDir, "shared").apply { mkdirs() }
                val tmp = File(dir, name)
                FileOutputStream(tmp).use { out -> f.download(path, out) {} }
                runOnUiThread {
                    setStatus("")
                    launchOpenWith(tmp, name)
                }
            } catch (e: Exception) {
                setStatus("${L.s("open_with_error")}: ${e.message}")
            }
        }
    }

    // ---- transfers -----------------------------------------------------------

    private fun beginProgress(label: String, total: Long) {
        runOnUiThread {
            progress.visibility = View.VISIBLE
            progress.max = if (total > Int.MAX_VALUE) Int.MAX_VALUE else total.toInt()
            progress.progress = 0
            statusTv.text = label
        }
    }

    private fun updateProgress(done: Long, total: Long) {
        runOnUiThread {
            progress.progress =
                if (total > Int.MAX_VALUE) (done / (total / Int.MAX_VALUE + 1)).toInt()
                else done.toInt()
        }
    }

    private fun endProgress(msg: String) {
        runOnUiThread {
            progress.visibility = View.GONE
            statusTv.text = msg
        }
    }

    private fun downloadSelected() {
        val t = tab()
        val f = t.fs ?: return
        if (t.remoteSel.isEmpty()) {
            toast(L.s("dl_none"))
            return
        }
        val names = t.remoteSel.toList()
        val srcDir = t.remotePath
        val dstDir = t.localPath
        val entries = t.remoteEntries
        t.remoteSel.clear()
        (remoteList.adapter as BaseAdapter).notifyDataSetChanged()
        ioExec {
            try {
                for (name in names) {
                    val e = entries.firstOrNull { it.name == name } ?: continue
                    downloadOne(f, joinPath(srcDir, name), e, File(dstDir, name))
                }
                endProgress(L.doneMsg("dl_done", names.size))
            } catch (ex: Exception) {
                endProgress("${L.s("dl_error")}: ${ex.message}")
            }
            runOnUiThread { refreshLocal() }
        }
    }

    private fun downloadOne(f: RemoteFs, path: String, e: REntry, dst: File) {
        if (e.isDir) {
            dst.mkdirs()
            for (child in f.list(path)) {
                downloadOne(f, joinPath(path, child.name), child, File(dst, child.name))
            }
        } else {
            beginProgress("${L.s("downloading")}: ${e.name}", e.size)
            FileOutputStream(dst).use { out ->
                f.download(path, out) { done -> updateProgress(done, e.size) }
            }
            dst.setLastModified(if (e.mtime > 0) e.mtime else System.currentTimeMillis())
        }
    }

    private fun uploadSelected() {
        val t = tab()
        val f = t.fs ?: return
        if (t.localSel.isEmpty()) {
            toast(L.s("ul_none"))
            return
        }
        val names = t.localSel.toList()
        val srcDir = t.localPath
        val dstDir = t.remotePath
        t.localSel.clear()
        (localList.adapter as BaseAdapter).notifyDataSetChanged()
        ioExec {
            try {
                for (name in names) {
                    uploadOne(f, File(srcDir, name), joinPath(dstDir, name))
                }
                endProgress(L.doneMsg("ul_done", names.size))
            } catch (ex: Exception) {
                endProgress("${L.s("ul_error")}: ${ex.message}")
            }
            if (t === tab()) refreshRemote()
        }
    }

    private fun uploadOne(f: RemoteFs, src: File, dstPath: String) {
        if (src.isDirectory) {
            try {
                f.mkdir(dstPath)
            } catch (e: Exception) {
                // already exists: keep going
            }
            for (child in src.listFiles() ?: emptyArray()) {
                uploadOne(f, child, joinPath(dstPath, child.name))
            }
        } else {
            val size = src.length()
            beginProgress("${L.s("uploading")}: ${src.name}", size)
            FileInputStream(src).use { inp ->
                f.upload(dstPath, inp, size) { done -> updateProgress(done, size) }
            }
        }
    }

    // ---- operations ----------------------------------------------------------

    private fun mkdir() {
        val t = tab()
        val et = EditText(this).apply { hint = L.s("folder_name") }
        AlertDialog.Builder(this)
            .setTitle(if (t.lastPane == "local") L.s("mkdir_local") else L.s("mkdir_remote"))
            .setView(et)
            .setPositiveButton(L.s("create")) { _, _ ->
                val name = et.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                if (t.lastPane == "local") {
                    File(t.localPath, name).mkdirs()
                    refreshLocal()
                } else {
                    val f = t.fs ?: return@setPositiveButton
                    val path = joinPath(t.remotePath, name)
                    ioExec {
                        try {
                            f.mkdir(path)
                            setStatus("${L.s("created")}: $name")
                        } catch (e: Exception) {
                            setStatus("${L.s("create_error")}: ${e.message}")
                        }
                        if (t === tab()) refreshRemote()
                    }
                }
            }
            .setNegativeButton(L.s("cancel"), null)
            .show()
    }

    private fun rename() {
        val t = tab()
        val isLocal = t.lastPane == "local"
        val sel = if (isLocal) t.localSel else t.remoteSel
        if (sel.size != 1) {
            toast(L.s("rename_one"))
            return
        }
        val old = sel.first()
        val et = EditText(this).apply { setText(old) }
        AlertDialog.Builder(this)
            .setTitle(L.s("rename_title"))
            .setView(et)
            .setPositiveButton(L.s("btn_rename")) { _, _ ->
                val newName = et.text.toString().trim()
                if (newName.isEmpty() || newName == old) return@setPositiveButton
                if (isLocal) {
                    File(t.localPath, old).renameTo(File(t.localPath, newName))
                    t.localSel.clear()
                    refreshLocal()
                } else {
                    val f = t.fs ?: return@setPositiveButton
                    ioExec {
                        try {
                            f.rename(
                                joinPath(t.remotePath, old),
                                joinPath(t.remotePath, newName))
                            setStatus("${L.s("renamed")}: $old → $newName")
                        } catch (e: Exception) {
                            setStatus("${L.s("rename_error")}: ${e.message}")
                        }
                        runOnUiThread { t.remoteSel.clear() }
                        if (t === tab()) refreshRemote()
                    }
                }
            }
            .setNegativeButton(L.s("cancel"), null)
            .show()
    }

    private fun deleteSelected() {
        val t = tab()
        val isLocal = t.lastPane == "local"
        val sel = (if (isLocal) t.localSel else t.remoteSel).toList()
        if (sel.isEmpty()) {
            toast(L.s("delete_none"))
            return
        }
        AlertDialog.Builder(this)
            .setTitle(L.s("delete_title"))
            .setMessage(L.deleteMsg(sel.size, sel.joinToString(", ")))
            .setPositiveButton(L.s("menu_delete")) { _, _ ->
                if (isLocal) {
                    for (name in sel) deleteLocalRecursive(File(t.localPath, name))
                    t.localSel.clear()
                    refreshLocal()
                } else {
                    val f = t.fs ?: return@setPositiveButton
                    val dir = t.remotePath
                    val entries = t.remoteEntries
                    ioExec {
                        try {
                            for (name in sel) {
                                val e = entries.firstOrNull { it.name == name }
                                deleteRemoteRecursive(
                                    f, joinPath(dir, name), e?.isDir == true)
                            }
                            setStatus(L.countMsg("deleted", sel.size))
                        } catch (e: Exception) {
                            setStatus("${L.s("delete_error")}: ${e.message}")
                        }
                        runOnUiThread { t.remoteSel.clear() }
                        if (t === tab()) refreshRemote()
                    }
                }
            }
            .setNegativeButton(L.s("cancel"), null)
            .show()
    }

    private fun deleteLocalRecursive(f: File) {
        if (f.isDirectory) {
            for (c in f.listFiles() ?: emptyArray()) deleteLocalRecursive(c)
        }
        f.delete()
    }

    private fun deleteRemoteRecursive(f: RemoteFs, path: String, isDir: Boolean) {
        if (isDir) {
            for (child in f.list(path)) {
                deleteRemoteRecursive(f, joinPath(path, child.name), child.isDir)
            }
        }
        f.delete(path, isDir)
    }

    // ---- tree view -------------------------------------------------------------

    private fun flattenInto(node: TNode, out: MutableList<TNode>) {
        out.add(node)
        if (node.expanded) {
            for (c in node.children) flattenInto(c, out)
        }
    }

    private fun rebuildRemoteVisible(t: TabState) {
        val root = t.remoteRoot ?: return
        val out = mutableListOf<TNode>()
        flattenInto(root, out)
        t.remoteVisible = out
    }

    private fun rebuildLocalVisible(t: TabState) {
        val root = t.localRoot ?: return
        val out = mutableListOf<TNode>()
        flattenInto(root, out)
        t.localVisible = out
    }

    private fun setRemoteTreeMode(on: Boolean) {
        val t = tab()
        t.remoteTreeMode = on
        updateTreeBtn(remoteTreeBtn, on)
        if (on) {
            if (t.remoteRoot == null) {
                t.remoteRoot = TNode("/", "/", true, 0)
            }
            rebuildRemoteVisible(t)
            remoteList.adapter = RemoteTreeAdapter()
            expandRemoteToPath(t, t.remotePath, select = true)
        } else {
            remoteList.adapter = RemoteAdapter()
            refreshRemote()
        }
    }

    private fun setLocalTreeMode(on: Boolean) {
        val t = tab()
        t.localTreeMode = on
        updateTreeBtn(localTreeBtn, on)
        if (on) {
            if (t.localRoot == null) {
                t.localRoot = TNode("/", "/", true, 0)
            }
            rebuildLocalVisible(t)
            localList.adapter = LocalTreeAdapter()
            expandLocalToPath(t, t.localPath, select = true)
        } else {
            localList.adapter = LocalAdapter()
            refreshLocal()
        }
    }

    /** Load a tree node's children. Runs on the io thread. A node whose
     *  listing succeeds counts as a folder even if it was not flagged as
     *  one (symlinks to folders arrive unflagged on some protocols). */
    private fun loadRemoteChildren(t: TabState, node: TNode): Boolean {
        if (node.loaded) return true
        val f = t.fs ?: return false
        return try {
            val list = f.list(node.path)
            node.children.clear()
            val sorted = list.sortedWith(
                compareByDescending<REntry> { it.isDir }.thenBy { it.name.lowercase() })
            val showHid = ThemeStore.showHidden(this)
            for (e in sorted) {
                if (!showHid && e.name.startsWith(".")) continue
                val cn = TNode(e.name, joinPath(node.path, e.name), e.isDir, node.depth + 1)
                cn.size = e.size
                cn.mtime = e.mtime
                cn.perm = e.perm
                node.children.add(cn)
            }
            node.loaded = true
            node.isDir = true
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun loadLocalChildren(node: TNode): Boolean {
        if (node.loaded) return true
        val files = File(node.path).listFiles()?.toList() ?: return false
        node.children.clear()
        val sorted = files.sortedWith(
            compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
        val showHid = ThemeStore.showHidden(this)
        for (f in sorted) {
            if (!showHid && f.name.startsWith(".")) continue
            val cn = TNode(f.name, f.absolutePath, f.isDirectory, node.depth + 1)
            cn.size = f.length()
            cn.mtime = f.lastModified()
            node.children.add(cn)
        }
        node.loaded = true
        node.isDir = true
        return true
    }

    private fun expandRemoteNode(t: TabState, node: TNode) {
        if (!node.isDir) return
        if (node.loaded) {
            node.expanded = !node.expanded
            rebuildRemoteVisible(t)
            (remoteList.adapter as BaseAdapter).notifyDataSetChanged()
            return
        }
        if (t.fs == null || !t.connected) {
            toast(L.s("not_connected"))
            return
        }
        ioExec {
            if (loadRemoteChildren(t, node)) {
                node.expanded = true
                runOnUiThread {
                    if (t === tab()) {
                        rebuildRemoteVisible(t)
                        (remoteList.adapter as BaseAdapter).notifyDataSetChanged()
                    }
                }
            } else {
                setStatus("${L.s("tree_error")}: ${node.path}")
            }
        }
    }

    private fun expandLocalNode(t: TabState, node: TNode) {
        if (!node.isDir) return
        if (node.loaded) {
            node.expanded = !node.expanded
            rebuildLocalVisible(t)
            (localList.adapter as BaseAdapter).notifyDataSetChanged()
            return
        }
        if (loadLocalChildren(node)) {
            node.expanded = true
            rebuildLocalVisible(t)
            (localList.adapter as BaseAdapter).notifyDataSetChanged()
        }
    }

    /** Expand the remote tree from the root down to [target] (the pane's
     *  current folder), so the tree opens at the specified place instead
     *  of staying at the top level. Path components are followed by name;
     *  a component that lists successfully is treated as a folder even
     *  when it is a symlink. */
    private fun expandRemoteToPath(t: TabState, target: String, select: Boolean) {
        val root = t.remoteRoot ?: return
        ioExec {
            if (!loadRemoteChildren(t, root)) return@ioExec
            root.expanded = true
            var node = root
            val comps = target.split('/').filter { it.isNotEmpty() }
            for (comp in comps) {
                val child = node.children.firstOrNull { it.name == comp } ?: break
                if (!loadRemoteChildren(t, child)) break
                child.expanded = true
                node = child
            }
            val dest = node
            runOnUiThread {
                if (t === tab() && t.remoteTreeMode) {
                    rebuildRemoteVisible(t)
                    (remoteList.adapter as BaseAdapter).notifyDataSetChanged()
                    if (select) {
                        t.remoteTreeSelPath = dest.path
                        (remoteList.adapter as BaseAdapter).notifyDataSetChanged()
                        val idx = t.remoteVisible.indexOf(dest)
                        if (idx >= 0) remoteList.setSelection(idx)
                    }
                }
            }
        }
    }

    /** Local counterpart of expandRemoteToPath. */
    private fun expandLocalToPath(t: TabState, target: File, select: Boolean) {
        val root = t.localRoot ?: return
        if (!loadLocalChildren(root)) return
        root.expanded = true
        var node = root
        val comps = target.absolutePath.split('/').filter { it.isNotEmpty() }
        for (comp in comps) {
            val child = node.children.firstOrNull { it.name == comp } ?: break
            if (!loadLocalChildren(child)) break
            child.expanded = true
            node = child
        }
        rebuildLocalVisible(t)
        (localList.adapter as BaseAdapter).notifyDataSetChanged()
        if (select) {
            t.localTreeSelPath = node.path
            (localList.adapter as BaseAdapter).notifyDataSetChanged()
            val idx = t.localVisible.indexOf(node)
            if (idx >= 0) localList.setSelection(idx)
        }
    }

    private fun remoteTreeClick(pos: Int) {
        val t = tab()
        val node = t.remoteVisible.getOrNull(pos) ?: return
        if (node.isDir) {
            expandRemoteNode(t, node)
        } else {
            t.remoteTreeSelPath = node.path
            t.remotePath = parentPath(node.path)
            t.remoteSel.clear()
            t.remoteSel.add(node.name)
            refreshRemote()
            (remoteList.adapter as BaseAdapter).notifyDataSetChanged()
        }
    }

    private fun localTreeClick(pos: Int) {
        val t = tab()
        val node = t.localVisible.getOrNull(pos) ?: return
        if (node.isDir) {
            expandLocalNode(t, node)
        } else {
            t.localTreeSelPath = node.path
            t.localPath = File(node.path).parentFile ?: File("/")
            t.localSel.clear()
            t.localSel.add(node.name)
            refreshLocal()
            (localList.adapter as BaseAdapter).notifyDataSetChanged()
        }
    }

    private fun remoteTreeLongClick(pos: Int) {
        val t = tab()
        val node = t.remoteVisible.getOrNull(pos) ?: return
        t.remoteTreeSelPath = node.path
        t.remotePath = parentPath(node.path)
        t.remoteSel.clear()
        t.remoteSel.add(node.name)
        refreshRemote()
        val items = mutableListOf<String>()
        if (node.isDir) items.add(L.s("menu_open")) else items.add(L.s("menu_edit"))
        if (!node.isDir) items.add(L.s("menu_open_with"))
        if (!node.isDir) items.add(L.s("menu_download"))
        items.add(L.s("menu_rename"))
        items.add(L.s("menu_delete"))
        items.add(L.s("menu_details"))
        AlertDialog.Builder(this)
            .setTitle(node.name)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    L.s("menu_open") -> {
                        t.remoteSel.clear()
                        setRemoteTreeMode(false)
                        navRemote(node.path)
                    }
                    L.s("menu_edit") -> openEditor()
                    L.s("menu_open_with") -> openWithRemotePath(t, node.path, node.name)
                    L.s("menu_download") -> downloadSelected()
                    L.s("menu_rename") -> rename()
                    L.s("menu_delete") -> deleteSelected()
                    L.s("menu_details") -> {
                        val kind = if (node.isDir) L.s("kind_folder") else L.s("kind_file")
                        AlertDialog.Builder(this)
                            .setTitle(node.name)
                            .setMessage(
                                "${L.s("d_kind")}: $kind\n" +
                                    "${L.s("d_path")}: ${node.path}\n" +
                                    "${L.s("d_size")}: ${fmtSize(node.size)} (${node.size} ${L.s("bytes_word")})\n" +
                                    "${L.s("d_modified")}: ${fmtDate(node.mtime)}\n" +
                                    "${L.s("d_perm")}: ${node.perm}")
                            .setPositiveButton(L.s("ok"), null)
                            .show()
                    }
                }
            }
            .show()
    }

    private fun localTreeLongClick(pos: Int) {
        val t = tab()
        val node = t.localVisible.getOrNull(pos) ?: return
        t.localTreeSelPath = node.path
        t.localPath = File(node.path).parentFile ?: File("/")
        t.localSel.clear()
        t.localSel.add(node.name)
        refreshLocal()
        val items = mutableListOf<String>()
        if (node.isDir) items.add(L.s("menu_open")) else items.add(L.s("menu_edit"))
        if (!node.isDir) items.add(L.s("menu_open_with"))
        if (!node.isDir) items.add(L.s("menu_upload"))
        items.add(L.s("menu_rename"))
        items.add(L.s("menu_delete"))
        items.add(L.s("menu_details"))
        AlertDialog.Builder(this)
            .setTitle(node.name)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    L.s("menu_open") -> {
                        t.localSel.clear()
                        setLocalTreeMode(false)
                        navLocal(File(node.path))
                    }
                    L.s("menu_edit") -> openEditor()
                    L.s("menu_open_with") -> openWithLocalFile(File(node.path))
                    L.s("menu_upload") -> uploadSelected()
                    L.s("menu_rename") -> rename()
                    L.s("menu_delete") -> deleteSelected()
                    L.s("menu_details") -> {
                        val kind = if (node.isDir) L.s("kind_folder") else L.s("kind_file")
                        AlertDialog.Builder(this)
                            .setTitle(node.name)
                            .setMessage(
                                "${L.s("d_kind")}: $kind\n" +
                                    "${L.s("d_path")}: ${node.path}\n" +
                                    "${L.s("d_size")}: ${fmtSize(node.size)} (${node.size} ${L.s("bytes_word")})\n" +
                                    "${L.s("d_modified")}: ${fmtDate(node.mtime)}")
                            .setPositiveButton(L.s("ok"), null)
                            .show()
                    }
                }
            }
            .show()
    }

    // ---- adapters --------------------------------------------------------------

    private fun fmtSize(size: Long): String = when {
        size < 1024 -> "$size B"
        size < 1024 * 1024 -> "%.1f KB".format(size / 1024.0)
        size < 1024 * 1024 * 1024 -> "%.1f MB".format(size / (1024.0 * 1024))
        else -> "%.2f GB".format(size / (1024.0 * 1024 * 1024))
    }

    private fun fmtDate(mtime: Long): String =
        if (mtime > 0) dateFmt.format(Date(mtime)) else ""

    inner class RemoteAdapter : BaseAdapter() {
        override fun getCount() = tab().remoteEntries.size
        override fun getItem(pos: Int) = tab().remoteEntries[pos]
        override fun getItemId(pos: Int) = pos.toLong()
        override fun getView(pos: Int, convert: View?, parent: ViewGroup?): View {
            val t = tab()
            val e = t.remoteEntries[pos]
            val row = (convert as? FileRow) ?: FileRow(this@BrowserActivity)
            val detail = if (e.isDir) L.s("kind_folder") else fmtSize(e.size)
            row.bind(
                FileIcon.get(this@BrowserActivity, e.name, e.isDir),
                e.name,
                "$detail  ${fmtDate(e.mtime)}  ${e.perm}",
                t.remoteSel.contains(e.name))
            if (Thumbs.enabled && !e.isDir && Thumbs.isImage(e.name)) {
                val f = t.fs
                if (f != null) {
                    Thumbs.loadRemote(
                        this@BrowserActivity, f,
                        "${t.session.proto.name}:${t.session.host}:${t.session.port}",
                        t.remotePath, e, row.thumbView)
                }
            }
            return row
        }
    }

    inner class LocalAdapter : BaseAdapter() {
        override fun getCount() = tab().localFiles.size
        override fun getItem(pos: Int) = tab().localFiles[pos]
        override fun getItemId(pos: Int) = pos.toLong()
        override fun getView(pos: Int, convert: View?, parent: ViewGroup?): View {
            val t = tab()
            val f = t.localFiles[pos]
            val row = (convert as? FileRow) ?: FileRow(this@BrowserActivity)
            val detail = if (f.isDirectory) L.s("kind_folder") else fmtSize(f.length())
            row.bind(
                FileIcon.get(this@BrowserActivity, f.name, f.isDirectory),
                f.name,
                "$detail  ${fmtDate(f.lastModified())}",
                t.localSel.contains(f.name))
            if (Thumbs.enabled && !f.isDirectory && Thumbs.isImage(f.name)) {
                Thumbs.loadLocal(this@BrowserActivity, f, row.thumbView)
            }
            return row
        }
    }

    inner class RemoteTreeAdapter : BaseAdapter() {
        override fun getCount() = tab().remoteVisible.size
        override fun getItem(pos: Int) = tab().remoteVisible[pos]
        override fun getItemId(pos: Int) = pos.toLong()
        override fun getView(pos: Int, convert: View?, parent: ViewGroup?): View {
            val t = tab()
            val node = t.remoteVisible[pos]
            val row = (convert as? TreeRow) ?: TreeRow(this@BrowserActivity)
            val twisty = if (node.isDir) (if (node.expanded) "▼" else "▶") else ""
            val detail = if (node.isDir) "" else
                "${fmtSize(node.size)}  ${fmtDate(node.mtime)}"
            row.bind(
                twisty,
                FileIcon.get(this@BrowserActivity, node.name, node.isDir),
                node.name, detail,
                t.remoteTreeSelPath == node.path, node.depth, this@BrowserActivity)
            if (Thumbs.enabled && !node.isDir && Thumbs.isImage(node.name)) {
                val f = t.fs
                if (f != null) {
                    Thumbs.loadRemote(
                        this@BrowserActivity, f,
                        "${t.session.proto.name}:${t.session.host}:${t.session.port}",
                        parentPath(node.path),
                        REntry(node.name, false, node.size, node.mtime, node.perm),
                        row.thumbView)
                }
            }
            return row
        }
    }

    inner class LocalTreeAdapter : BaseAdapter() {
        override fun getCount() = tab().localVisible.size
        override fun getItem(pos: Int) = tab().localVisible[pos]
        override fun getItemId(pos: Int) = pos.toLong()
        override fun getView(pos: Int, convert: View?, parent: ViewGroup?): View {
            val t = tab()
            val node = t.localVisible[pos]
            val row = (convert as? TreeRow) ?: TreeRow(this@BrowserActivity)
            val twisty = if (node.isDir) (if (node.expanded) "▼" else "▶") else ""
            val detail = if (node.isDir) "" else
                "${fmtSize(node.size)}  ${fmtDate(node.mtime)}"
            row.bind(
                twisty,
                FileIcon.get(this@BrowserActivity, node.name, node.isDir),
                node.name, detail,
                t.localTreeSelPath == node.path, node.depth, this@BrowserActivity)
            if (Thumbs.enabled && !node.isDir && Thumbs.isImage(node.name)) {
                Thumbs.loadLocal(this@BrowserActivity, File(node.path), row.thumbView)
            }
            return row
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        val all = tabs.toList()
        ioExec {
            for (t in all) {
                try {
                    t.fs?.close()
                } catch (e: Exception) {
                }
            }
        }
        io.shutdown()
    }
}
