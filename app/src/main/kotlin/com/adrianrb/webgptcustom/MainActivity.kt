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
    private lateinit var back: Button
    private lateinit var forward: Button
    private lateinit var refresh: Button
    private lateinit var home: Button
    private lateinit var top: Button
    private lateinit var saved: Button
    private lateinit var bottom: Button
    private var requestSequence = 100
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
        makeUi()
        val storage = TabStorage(this)
        manager = TabManager(storage,{ events ->
            WebViewController(this,host,events,{ ++requestSequence })
        },this)
        manager.start()
        if (storage.recoveryNotice) notice("Saved tab state recovery was needed; original data preserved where possible")
        if (savedInstanceState==null) handleIncoming(intent)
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
                insets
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
        plus = button("+","New tab") { manager.add() }
        strip.addView(plus,LinearLayout.LayoutParams(dp(48),dp(48)))
        root.addView(strip,LinearLayout.LayoutParams(-1,dp(48)))
        host = FrameLayout(this)
        root.addView(host,LinearLayout.LayoutParams(-1,0,1f))
        back=button("‹","Back") { manager.go(-1) }
        forward=button("›","Forward") { manager.go(1) }
        refresh=button("⟳","Refresh") { manager.refresh() }
        home=button("⌂","ChatGPT home") { manager.home() }
        top=button("⇈ Top","Jump to conversation top") { manager.position(PositionTarget.TOP) }
        saved=button("● Saved","Restore saved conversation position") { manager.position(PositionTarget.SAVED) }
        bottom=button("⇊ Bottom","Jump to conversation bottom") { manager.position(PositionTarget.BOTTOM) }
        addControls(listOf(back,forward,refresh,home))
        addControls(listOf(top,saved,bottom))
        setContentView(root)
        applySystemTheme()
        root.requestApplyInsets()
    }
    private fun addControls(controls: List<Button>) {
        val row = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        controls.forEach { row.addView(it,LinearLayout.LayoutParams(0,dp(48),1f)) }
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
        val signature = state.activeId + "|" + state.tabs.joinToString("|") { it.id+":"+it.label }
        if (signature!=lastTabSignature) {
            lastTabSignature=signature
            tabRow.removeAllViews()
            var activeView: View? = null
            state.tabs.forEach { tab ->
                val selected = tab.id==state.activeId
                val row = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
                val title = button(tab.label,"Tab: ${tab.label}${if (selected) ", selected" else ""}") { manager.select(tab.id) }
                title.maxWidth=dp(160); title.isSingleLine=true; title.ellipsize=TextUtils.TruncateAt.END
                title.isSelected=selected
                if (selected) {
                    title.setTypeface(title.typeface,android.graphics.Typeface.BOLD)
                    title.setBackgroundColor(if (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
                        0xFF333333.toInt() else 0xFFE4E4E4.toInt())
                }
                val close = button("×","Close ${tab.label}") { manager.closeTab(tab.id) }
                row.addView(title,LinearLayout.LayoutParams(-2,dp(48)))
                row.addView(close,LinearLayout.LayoutParams(dp(48),dp(48)))
                enableRenameAndDrag(title,tab)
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
        plus.isEnabled=!busy
        back.isEnabled=!busy&&available&&state.active.cursor>0
        forward.isEnabled=!busy&&available&&state.active.cursor<state.active.history.lastIndex
        refresh.isEnabled=!busy
        home.isEnabled=!busy&&available
        top.isEnabled=!busy&&available
        bottom.isEnabled=!busy&&available
        saved.isEnabled=!busy&&available&&state.active.positions.containsKey(state.active.route)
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
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        stopDragEdge()
        confirmation?.dismiss(); confirmation=null
        if(::manager.isInitialized) manager.dispose()
        lastNotice?.cancel()
        super.onDestroy()
    }
    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config); applySystemTheme(); root.requestApplyInsets()
    }
    override fun onBackPressed() { manager.backOrExit() }
    override fun onActivityResult(code: Int,result: Int,data: Intent?) {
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
