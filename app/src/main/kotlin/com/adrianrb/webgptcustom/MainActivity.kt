package com.adrianrb.webgptcustom

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.TextUtils
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast

@Suppress("DEPRECATION")
class MainActivity : Activity(), TabManager.Ui {
    private lateinit var manager: TabManager
    private lateinit var root: LinearLayout
    private lateinit var host: FrameLayout
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var tabRow: LinearLayout
    private lateinit var plus: Button
    private lateinit var filterButton: ImageButton
    private lateinit var filterStorage: FilterStorage
    private var filter: ProjectFilter=ProjectFilter.Open
    private var approvedRoute: String?=null
    private var approvedTitle: String?=null
    private var verifiedProjects: List<ProjectRef> = emptyList()
    private var latestState: BrowserState?=null
    private var latestBusy=false
    private var latestAvailable=false
    private var switchingManager=false
    private var setupDialog: AlertDialog?=null
    private lateinit var back: ImageButton
    private lateinit var forward: ImageButton
    private lateinit var refresh: ImageButton
    private lateinit var home: ImageButton
    private lateinit var top: Button
    private lateinit var saved: Button
    private lateinit var bottom: Button
    private var requestSequence = 100
    private lateinit var diagnostics:DiscoveryDiagnostics
    private var diagnosticRequest:Int?=null
    private var lastTabSignature = ""
    private var lastNotice: Toast? = null
    private var confirmation: AlertDialog? = null
    private var dragDirection=0
    private val edgeScroll=object: Runnable {
        override fun run() {
            if(dragDirection==0 || isFinishing || isDestroyed) return
            tabScroll.scrollBy(dragDirection*dp(12),0)
            tabScroll.postDelayed(this,32)
        }
    }
    private fun updateDragEdge(x: Float) {
        val next=if(x<dp(36)) -1 else if(x>tabScroll.width-dp(36)) 1 else 0
        if(next==dragDirection) return
        stopDragEdge()
        dragDirection=next
        if(next!=0) tabScroll.post(edgeScroll)
    }
    private fun stopDragEdge() {
        dragDirection=0
        if(::tabScroll.isInitialized) tabScroll.removeCallbacks(edgeScroll)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestSequence = savedInstanceState?.getInt("requestSequence",100) ?: 100
        diagnostics=DiscoveryDiagnostics(this)
        diagnostics.record(DiscoveryDiagnostics.Event.START)
        diagnosticRequest=savedInstanceState?.getInt("diagnosticRequest",-1)?.takeIf { it>=0 }
        filterStorage=FilterStorage(this)
        filter=filterStorage.read()
        makeUi()
        startManager()
        if(filterStorage.migratedFromConversationFilter) notice("Your saved filter words were preserved. They now apply to project names; standalone conversations are blocked.")
        if(filter===ProjectFilter.Damaged) notice("Locked project filter is unreadable; access blocked")
        if (savedInstanceState==null) handleIncoming(intent)
    }
    private fun startManager() {
        val storage=TabStorage(this,filter!==ProjectFilter.Open)
        manager=TabManager(storage,{ events ->
            WebViewController(this,host,events,{ ++requestSequence },filter,diagnostics,{ exportDiagnostics() }) { route,projectName,projects ->
                approvedRoute=route;approvedTitle=projectName;verifiedProjects=projects
                if(!switchingManager) latestState?.let { changed(it,latestBusy,latestAvailable) }
            }
        },this)
        manager.start()
        if(storage.recoveryNotice) notice("Saved tab state recovery was needed; original data preserved where possible")
        updateFilterIcon()
    }
    private fun updateFilterIcon() {
        val locked=filter!==ProjectFilter.Open
        val label=if(locked) "Locked project filter" else "Set permanent project filter"
        filterButton.contentDescription=label
        if(Build.VERSION.SDK_INT>=26) filterButton.tooltipText=label
        filterButton.setImageResource(if(locked) R.drawable.ic_filter_locked else R.drawable.ic_filter)
    }
    private fun filterDialog() {
        if(latestBusy || switchingManager) return
        when(val current=filter) {
            ProjectFilter.Damaged -> AlertDialog.Builder(this).setTitle("Project filter unavailable")
                .setMessage("The permanent project filter cannot be read. Access stays blocked. Clearing app data or reinstalling resets the filter.")
                .setNeutralButton("Export diagnostics") { _,_ -> exportDiagnostics() }.setPositiveButton("OK",null).show()
            is ProjectFilter.Locked -> AlertDialog.Builder(this).setTitle("Permanent project filter")
                .setMessage(current.words.joinToString("\n")+"\n\nThese prefixes apply to project names. All conversations inside matching projects are allowed regardless of chat title. Standalone conversations are blocked. This list is locked.")
                .setNeutralButton("Export diagnostics") { _,_ -> exportDiagnostics() }.setPositiveButton("OK",null).show()
            ProjectFilter.Open -> configureFilter()
        }
    }
    private fun configureFilter() {
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8)) }
        val help=android.widget.TextView(this).apply {
            text="Add allowed project-name prefixes, one word per entry. Any matching prefix qualifies. Example: TCG matches TCG Card App, not TCGtesting."
        }
        panel.addView(help)
        val rows=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val scroll=android.widget.ScrollView(this).apply { addView(rows) }
        panel.addView(scroll,LinearLayout.LayoutParams(-1,dp(200)))
        val fields=mutableListOf<EditText>()
        fun addWord() {
            if(fields.size>=64) { notice("Maximum 64 words");return }
            val row=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL }
            val input=EditText(this).apply { hint="Filter word";isSingleLine=true;filters=arrayOf(InputFilter.LengthFilter(80)) }
            fields.add(input)
            row.addView(input,LinearLayout.LayoutParams(0,-2,1f))
            row.addView(button("×","Remove unsaved word") { fields.remove(input);rows.removeView(row) },LinearLayout.LayoutParams(dp(48),dp(48)))
            rows.addView(row)
        }
        addWord()
        panel.addView(button("Add word","Add another filter word") { addWord() })
        val dialog=AlertDialog.Builder(this).setTitle("Permanent project filter").setView(panel)
            .setNegativeButton("Cancel",null).setPositiveButton("Permanently Set",null).create()
        setupDialog=dialog
        dialog.setOnDismissListener { if(setupDialog===dialog)setupDialog=null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val valid=ProjectFilter.validate(fields.map { it.text.toString() })
            if(valid==null) { help.text="Enter distinct nonempty project-name prefixes (letters/numbers, no spaces).";return@setOnClickListener }
            dialog.dismiss()
            val confirm=AlertDialog.Builder(this).setTitle("Lock these project prefixes permanently?")
                .setMessage(valid.words.joinToString("\n")+"\n\nOnly projects whose names begin with one of these words will remain accessible. All conversations inside matching projects are allowed regardless of chat title. Standalone conversations and nonmatching projects are blocked. Existing tabs will be quarantined until project membership is verified; active responses, drafts or uploads may be interrupted. You cannot change this list without clearing app data or reinstalling.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Lock permanently") { _,_ -> activateFilter(valid) }.create()
            setupDialog=confirm
            confirm.setOnDismissListener { if(setupDialog===confirm)setupDialog=null }
            confirm.show()
        }
    }
    private fun activateFilter(policy: ProjectFilter.Locked) {
        if(latestBusy || filter!==ProjectFilter.Open) { notice("Workspace busy; filter not changed");return }
        // Hide current web content and labels before writing the irreversible lock.
        host.visibility=View.INVISIBLE
        tabRow.visibility=View.INVISIBLE
        (getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.hideSoftInputFromWindow(root.windowToken,0)
        val next=filterStorage.lock(policy)
        if(next===ProjectFilter.Open) {
            host.visibility=View.VISIBLE;tabRow.visibility=View.VISIBLE
            notice("Filter could not be saved");return
        }
        switchingManager=true
        manager.dispose()
        filter=next
        diagnostics.record(DiscoveryDiagnostics.Event.FILTER_LOCK,counts=org.json.JSONObject().put("filterLocked",1))
        approvedRoute=null;approvedTitle=null
        latestState=null;lastTabSignature=""
        tabRow.removeAllViews()
        startManager()
        switchingManager=false
        host.visibility=View.VISIBLE;tabRow.visibility=View.VISIBLE
        latestState?.let { changed(it,latestBusy,latestAvailable) }
        notice(if(next is ProjectFilter.Locked) "Project filter permanently locked" else "Filter could not be verified; access remains blocked")
    }
    private fun newTab() {
        val locked=filter as? ProjectFilter.Locked
        if(filter===ProjectFilter.Damaged)return
        if(locked==null) { manager.add();return }
        val projects=verifiedProjects
        if(projects.isEmpty()) {
            manager.home()
            notice("Discovering allowed projects")
            return
        }
        fun open(index:Int) { projects.getOrNull(index)?.takeIf { it in verifiedProjects }?.let { manager.add(it.route) } ?: notice("Project list changed. Refresh and retry.") }
        if(projects.size==1) { open(0);return }
        AlertDialog.Builder(this).setTitle("Open an allowed project")
            .setItems(projects.map { it.name }.toTypedArray()) { _,index -> open(index) }
            .setNegativeButton("Cancel",null).show()
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
    private fun button(text: String, description: String, action: () -> Unit): Button =
        Button(this,null,android.R.attr.borderlessButtonStyle).apply {
            this.text = text
            contentDescription = description
            isAllCaps = false
            minimumWidth = 0
            minWidth = 0
            minimumHeight = dp(48)
            minHeight = dp(48)
            setPadding(dp(4),0,dp(4),0)
            if (Build.VERSION.SDK_INT>=26) tooltipText = description
            setOnClickListener { action() }
        }
    private fun makeUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (Build.VERSION.SDK_INT<30) fitsSystemWindows = true
        }
        if (Build.VERSION.SDK_INT>=30) {
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { v,insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                v.setPadding(bars.left,bars.top,bars.right,maxOf(bars.bottom,ime.bottom))
                WindowInsets.CONSUMED
            }
        }
        val strip = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false; isFillViewport=false }
        tabRow = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        tabScroll.addView(tabRow,ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.MATCH_PARENT))
        // One drag target for the entire strip: edge motion continues even if
        // Android emits no new location event while the finger stays stationary.
        tabScroll.setOnDragListener { _,event ->
            val from=event.localState as? String
            when(event.action) {
                DragEvent.ACTION_DRAG_STARTED -> { stopDragEdge(); from!=null }
                DragEvent.ACTION_DRAG_LOCATION -> { updateDragEdge(event.x); true }
                DragEvent.ACTION_DRAG_EXITED,DragEvent.ACTION_DRAG_ENDED -> { stopDragEdge(); true }
                DragEvent.ACTION_DROP -> {
                    stopDragEdge()
                    val x=event.x+tabScroll.scrollX
                    val i=(0 until tabRow.childCount).firstOrNull { index ->
                        val row=tabRow.getChildAt(index)
                        x>=row.left && x<row.right
                    }
                    val target=i?.let { manager.state.tabs.getOrNull(it)?.id }
                    if(from!=null && target!=null) manager.reorder(from,target)
                    true
                }
                else -> true
            }
        }
        strip.addView(tabScroll,LinearLayout.LayoutParams(0,dp(48),1f))
        plus = button("+","New tab") { newTab() }
        strip.addView(plus,LinearLayout.LayoutParams(dp(48),dp(48)))
        filterButton=iconButton(R.drawable.ic_filter,"Set permanent project filter") { filterDialog() }
        filterButton.setOnLongClickListener { exportDiagnostics();true }
        strip.addView(filterButton,LinearLayout.LayoutParams(dp(48),dp(48)))
        root.addView(strip,LinearLayout.LayoutParams(-1,dp(48)))
        host = FrameLayout(this)
        root.addView(host,LinearLayout.LayoutParams(-1,0,1f))
        back=iconButton(R.drawable.ic_back,"Back") { manager.go(-1) }
        forward=iconButton(R.drawable.ic_forward,"Forward") { manager.go(1) }
        refresh=iconButton(R.drawable.ic_refresh,"Refresh") { manager.refresh() }
        home=iconButton(R.drawable.ic_home,"ChatGPT home") { manager.home() }
        top=navButton(R.drawable.ic_top,"Top","Jump to conversation top") { manager.position(PositionTarget.TOP) }
        saved=navButton(R.drawable.ic_saved,"Saved","Restore saved conversation position") { manager.position(PositionTarget.SAVED) }
        bottom=navButton(R.drawable.ic_bottom,"Bottom","Jump to conversation bottom") { manager.position(PositionTarget.BOTTOM) }
        addControls(listOf(back,forward,refresh,home))
        val divider=View(this).apply { setBackgroundColor(0x44777777) }
        root.addView(divider,LinearLayout.LayoutParams(-1,dp(1)))
        addControls(listOf(top,saved,bottom))
        setContentView(root)
        applySystemTheme()
        root.requestApplyInsets()
    }
    private fun controlBackground(): android.graphics.drawable.Drawable {
        val bg=android.graphics.drawable.GradientDrawable().apply {
            cornerRadius=dp(7).toFloat()
            setColor(if(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES) 0xFF303B45.toInt() else 0xFFE7EBEF.toInt())
        }
        return android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33777777),bg,null)
    }
    private fun iconButton(res:Int,description:String,action:()->Unit):ImageButton =
        ImageButton(this).apply {
            contentDescription=description
            scaleType=ImageView.ScaleType.CENTER
            setPadding(0,0,0,0)
            minimumWidth=0
            minimumHeight=dp(48)
            setImageResource(res)
            imageTintList=android.content.res.ColorStateList.valueOf(
                if(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES) Color.WHITE else Color.BLACK)
            background=controlBackground()
            if(Build.VERSION.SDK_INT>=26)tooltipText=description
            setOnClickListener { action() }
        }
    private fun setIcon(button: Button,res: Int,label: String) {
        val icon=getDrawable(res)!!.mutate()
        icon.setBounds(0,0,dp(24),dp(24))
        icon.setTintList(button.textColors)
        button.text=label
        if(label.isEmpty()) {
            // Center the actual graphic, rather than a tiny Unicode glyph.
            button.setCompoundDrawables(null,icon,null,null)
        } else button.setCompoundDrawablesRelative(icon,null,null,null)
        button.compoundDrawablePadding=if(label.isEmpty())0 else dp(5)
    }
    private fun navButton(res: Int,label: String,description: String,action: ()->Unit): Button =
        button(label,description,action).apply {
            gravity=Gravity.CENTER
            textSize=13f
            isSingleLine=true
            setPadding(dp(8),0,dp(8),0)
            setIcon(this,res,label)
            background=controlBackground()
        }
    private fun addControls(controls: List<View>) {
        val row = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        controls.forEach {
            row.addView(it,LinearLayout.LayoutParams(0,dp(48),1f).apply { setMargins(dp(2),0,dp(2),0) })
        }
        root.addView(row,LinearLayout.LayoutParams(-1,dp(48)))
    }
    private fun applySystemTheme() {
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        window.statusBarColor = if (dark) Color.rgb(33,33,33) else Color.WHITE
        window.navigationBarColor = window.statusBarColor
        if (Build.VERSION.SDK_INT>=30) {
            val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (dark) 0 else light,light)
        } else if (Build.VERSION.SDK_INT>=23) {
            window.decorView.systemUiVisibility = if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                (if (Build.VERSION.SDK_INT>=26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
        }
    }
    override fun changed(state: BrowserState,busy: Boolean,available: Boolean) {
        latestState=state;latestBusy=busy;latestAvailable=available
        val labels=state.tabs.mapIndexed { i,tab ->
            if(filter===ProjectFilter.Open) tab.label
            else if(tab.id==state.activeId && tab.route==approvedRoute) approvedTitle ?: "ChatGPT"
            else "Tab ${i+1}"
        }
        val signature = state.activeId + "|" + state.tabs.mapIndexed { i,t -> t.id+":"+labels[i] }.joinToString("|")
        if (signature!=lastTabSignature) {
            lastTabSignature=signature
            tabRow.removeAllViews()
            var activeView: View? = null
            state.tabs.forEachIndexed { index,tab ->
                val label=labels[index]
                val selected = tab.id==state.activeId
                val row = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
                val title = button(label,"Tab: ${label}${if (selected) ", selected" else ""}") { manager.select(tab.id) }
                title.maxWidth=dp(160); title.isSingleLine=true; title.ellipsize=TextUtils.TruncateAt.END
                title.isSelected=selected
                if (selected) {
                    title.setTypeface(title.typeface,android.graphics.Typeface.BOLD)
                    title.setBackgroundColor(if (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
                        0xFF333333.toInt() else 0xFFE4E4E4.toInt())
                }
                val close = button("×","Close ${label}") { manager.closeTab(tab.id) }
                row.addView(title,LinearLayout.LayoutParams(-2,dp(48)))
                row.addView(close,LinearLayout.LayoutParams(dp(48),dp(48)))
                enableRenameAndDrag(title,if(filter===ProjectFilter.Open) tab else tab.copy(title=label,customTitle=null))
                tabRow.addView(row,LinearLayout.LayoutParams(-2,dp(48)))
                if(selected) activeView=row
            }
            activeView?.let { selected -> tabScroll.post {
                if(selected.parent===tabRow) {
                    if(selected.left<tabScroll.scrollX) tabScroll.smoothScrollTo(selected.left,0)
                    else if(selected.right>tabScroll.scrollX+tabScroll.width)
                        tabScroll.smoothScrollTo(selected.right-tabScroll.width,0)
                }
            } }
        }
        for(i in 0 until tabRow.childCount) {
            val row=tabRow.getChildAt(i) as LinearLayout
            for(j in 0 until row.childCount) row.getChildAt(j).isEnabled=!busy
        }
        plus.isEnabled=!busy&&filter!==ProjectFilter.Damaged
        filterButton.isEnabled=!busy
        filterButton.alpha=if(filterButton.isEnabled)1f else .38f
        listOf(back,forward,refresh,home,top,saved,bottom).forEach { it.alpha=1f }
        back.isEnabled=!busy&&available&&state.active.cursor>0
        forward.isEnabled=!busy&&available&&state.active.cursor<state.active.history.lastIndex
        refresh.isEnabled=!busy
        home.isEnabled=!busy&&available
        top.isEnabled=!busy&&available
        bottom.isEnabled=!busy&&available
        saved.isEnabled=!busy&&available&&state.active.positions.containsKey(state.active.route)
        if(filter!==ProjectFilter.Open) {
            val verified=approvedRoute==state.active.route
            top.isEnabled=top.isEnabled&&verified
            bottom.isEnabled=bottom.isEnabled&&verified
            saved.isEnabled=saved.isEnabled&&verified
        }
        listOf(back,forward,refresh,home,top,saved,bottom).forEach { it.alpha=if(it.isEnabled)1f else .38f }
        if(saved.isEnabled) {
            saved.backgroundTintList=android.content.res.ColorStateList.valueOf(0xFF1769C5.toInt())
            saved.setTextColor(Color.WHITE)
        } else {
            saved.backgroundTintList=null
            saved.setTextColor(if(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES) Color.WHITE else Color.BLACK)
        }
        setIcon(saved,R.drawable.ic_saved,"Saved")
    }
    private fun enableRenameAndDrag(title: Button,tab: TabState) {
        var held=false
        var startX=0f; var startY=0f
        val slop=ViewConfiguration.get(this).scaledTouchSlop
        title.setOnLongClickListener {
            // Accessibility-triggered long click has no pressed pointer.
            if (!title.isPressed) rename(tab) else { held=true; title.parent?.requestDisallowInterceptTouchEvent(true) }
            true
        }
        title.setOnTouchListener { _,e ->
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { held=false; startX=e.rawX; startY=e.rawY; false }
                MotionEvent.ACTION_MOVE -> {
                    if(held && (kotlin.math.abs(e.rawX-startX)>slop || kotlin.math.abs(e.rawY-startY)>slop)) {
                        held=false
                        title.isPressed=false
                        val clip=ClipData.newPlainText("tab","")
                        val shadow=View.DragShadowBuilder(title)
                        if(Build.VERSION.SDK_INT>=24) title.startDragAndDrop(clip,shadow,tab.id,0)
                        else title.startDrag(clip,shadow,tab.id,0)
                        true
                    } else false
                }
                MotionEvent.ACTION_UP -> {
                    title.parent?.requestDisallowInterceptTouchEvent(false)
                    if(held) { held=false; title.isPressed=false; rename(tab); true } else false
                }
                MotionEvent.ACTION_CANCEL -> { held=false; title.parent?.requestDisallowInterceptTouchEvent(false); false }
                else -> false
            }
        }
    }
    private fun rename(tab: TabState) {
        if(filter!==ProjectFilter.Open) { notice("Filtered tabs use verified project names");return }
        val field=EditText(this).apply {
            isSingleLine=true; filters=arrayOf(InputFilter.LengthFilter(120)); setText(tab.label); selectAll()
        }
        AlertDialog.Builder(this).setTitle("Rename tab").setView(field)
            .setPositiveButton("Save") { _,_ -> manager.rename(tab.id,field.text.toString()) }
            .setNeutralButton("Automatic") { _,_ -> manager.rename(tab.id,null) }
            .setNegativeButton("Cancel",null).show()
    }
    private fun handleIncoming(intent: Intent?) {
        val url=intent?.dataString ?: return
        val route=SecurityPolicy.route(url)
        if(route!=null) manager.incoming(route)
        else if(route==null) notice("External or unsupported launch link blocked")
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handleIncoming(intent) }
    override fun onResume() { super.onResume(); if(::manager.isInitialized) manager.onForeground() }
    override fun onPause() { stopDragEdge(); if(::manager.isInitialized) manager.onBackground(); super.onPause() }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("requestSequence",requestSequence)
        outState.putInt("diagnosticRequest",diagnosticRequest ?: -1)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        stopDragEdge()
        confirmation?.dismiss(); confirmation=null
        setupDialog?.dismiss();setupDialog=null
        if(::manager.isInitialized) manager.dispose()
        lastNotice?.cancel()
        super.onDestroy()
    }
    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config); applySystemTheme(); root.requestApplyInsets()
    }
    override fun onBackPressed() { manager.backOrExit() }
    private fun exportDiagnostics() {
        if(diagnosticRequest!=null)return
        diagnostics.record(DiscoveryDiagnostics.Event.EXPORT)
        val code=++requestSequence
        val stamp=java.text.SimpleDateFormat("yyyyMMdd-HHmmss",java.util.Locale.ROOT).format(java.util.Date())
        diagnosticRequest=code
        try { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE);type="application/zip"
            putExtra(Intent.EXTRA_TITLE,"WebGPT-Diagnostics-"+stamp+".zip")
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        },code) } catch(_:Exception) { diagnosticRequest=null;notice("Diagnostic destination unavailable") }
    }
    override fun onActivityResult(code: Int,result: Int,data: Intent?) {
        if(code==diagnosticRequest) {
            diagnosticRequest=null
            val uri=data?.data
            if(result!=RESULT_OK||uri==null) { notice("Diagnostic export canceled");return }
            val snapshot=diagnostics.snapshot()
            // Bounded in-memory journal; no raw webpage content is exported.
            try {
                val out=contentResolver.openOutputStream(uri,"w") ?: error("No output")
                DiscoveryDiagnostics.writeZip(out,snapshot)
                notice("Diagnostics ZIP saved")
            } catch(_:Exception) { notice("Diagnostic export failed; destination may be incomplete") }
            return
        }
        if(!manager.activityResult(code,result,data)) super.onActivityResult(code,result,data)
    }
    override fun onRequestPermissionsResult(code: Int,permissions: Array<out String>,grants: IntArray) {
        if(!manager.permissionResult(code,grants)) super.onRequestPermissionsResult(code,permissions,grants)
    }
    override fun notice(message: String) {
        if(isFinishing || isDestroyed) return
        lastNotice?.cancel()
        lastNotice=Toast.makeText(this,message,Toast.LENGTH_SHORT).also { it.show() }
    }
    override fun dismissConfirmation() {
        confirmation?.dismiss()
        confirmation=null
    }
    override fun confirmLoss(proceed: () -> Unit,cancel: () -> Unit) {
        if(isFinishing || isDestroyed) { cancel(); return }
        confirmation=AlertDialog.Builder(this).setTitle("Leave this page?")
            .setMessage("A draft, response or upload may be in progress. Reloading or switching can interrupt it or lose unsent work.")
            .setPositiveButton("Continue") { _,_ -> confirmation=null; proceed() }
            .setNegativeButton("Stay") { _,_ -> confirmation=null; cancel() }
            .setOnCancelListener { confirmation=null; cancel() }.create()
        confirmation?.show()
    }
    override fun finish() = super.finish()
}
