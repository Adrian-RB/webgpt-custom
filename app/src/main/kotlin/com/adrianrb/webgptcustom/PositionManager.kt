package com.adrianrb.webgptcustom

import org.json.JSONObject
import org.json.JSONTokener

object PositionManager {
    private val safeAnchor = Regex("[A-Za-z0-9_-]{1,200}")
    fun parsePosition(o: JSONObject): Position? {
        val anchor = if (o.isNull("anchor")) null else o.optString("anchor").takeIf { safeAnchor.matches(it) }
        val offset = o.optDouble("offset")
        val x = o.optDouble("x")
        val y = o.optDouble("y")
        val fraction = o.optDouble("fraction")
        if (!offset.isFinite() || !x.isFinite() || !y.isFinite() || !fraction.isFinite() ||
            x < 0 || y < 0 || fraction !in 0.0..1.0 || kotlin.math.abs(offset) > 1e8 || x > 1e8 || y > 1e8) return null
        return Position(anchor,offset,x,y,fraction,o.optLong("at",System.currentTimeMillis()))
    }
    fun decode(raw: String?): JSONObject? = try {
        when (val value = JSONTokener(raw ?: "null").nextValue()) {
            is JSONObject -> value
            is String -> JSONObject(value)
            else -> null
        }
    } catch (_: Exception) { null }

    // No prompt text, HTML or network calls. Identify the scrolling ancestor of conversation turns.
    private fun prelude(route: String): String = """
        const expected=${JSONObject.quote(route)};
        const canonical='https://chatgpt.com'+(location.pathname.replace(/\/$/,'')||'/');
        if(location.protocol!=='https:'||!['chatgpt.com','www.chatgpt.com'].includes(location.hostname)||
           canonical!==expected) return null;
        const main=document.querySelector('main,[role="main"]');
        const scope=main||document;
        const messages=Array.from(scope.querySelectorAll('[data-message-id]'));
        const nodes=messages.length?messages:Array.from(scope.querySelectorAll('[data-testid^="conversation-turn-"]'));
        if(/\/c\//.test(location.pathname)&&nodes.length===0)return null;
        const root=document.scrollingElement||document.documentElement;
        let sc=null;
        function scrollable(e){return e&&e.clientHeight>0&&e.scrollHeight-e.clientHeight>2&&
            /auto|scroll|overlay/.test(getComputedStyle(e).overflowY);}
        if(nodes.length){for(let e=nodes[nodes.length-1].parentElement;e;e=e.parentElement){
            if(scrollable(e)&&nodes.every(n=>e.contains(n))){sc=e;break;}
        }}
        if(!sc&&main&&!nodes.length){
            const candidates=[main,...main.querySelectorAll('div')].filter(e=>scrollable(e)&&e.clientHeight>100&&e.clientWidth>100);
            candidates.sort((a,b)=>b.clientHeight*b.clientWidth-a.clientHeight*a.clientWidth);sc=candidates[0];
        }
        sc=sc||root;
        if(nodes.length&&!nodes.every(n=>sc.contains(n)))return null;
        const edge=sc===root?0:sc.getBoundingClientRect().top;
        const max=Math.max(0,sc.scrollHeight-sc.clientHeight);
        // Ordinal conversation-turn test IDs can change when a response is regenerated.
        // Only use a real message ID as a stable anchor; otherwise use coordinates.
        function key(n){let k=n.getAttribute('data-message-id')||'';
            return /^[A-Za-z0-9_-]{1,200}$/.test(k)?k:null;}
    """.trimIndent()
    fun capture(route: String): String = """
        (function(){try{
        ${prelude(route)}
        const visible=nodes.find(n=>{let r=n.getBoundingClientRect();return r.bottom>edge+1&&r.top<edge+sc.clientHeight&&key(n);});
        const composer=document.querySelector('#prompt-textarea,[data-testid="prompt-textarea"]');
        // An empty rich-text composer commonly contains a paragraph with a trailing <br>.
        // Check only an in-page boolean; never return draft text or attachment names.
        const draft=!!(composer&&((typeof composer.value==='string'&&composer.value.length>0)||
            (composer.isContentEditable&&(composer.textContent||'').trim().length>0)||
            composer.querySelector('img,[data-testid*="attachment-preview"],[data-testid*="file-preview"]')));
        const form=composer&&typeof composer.closest==='function'?composer.closest('form'):null;
        const attachment=!!(form&&form.querySelector('[data-testid*="attachment-preview"],[data-testid*="file-preview"],[data-testid*="remove-attachment"]'));
        const busy=!!document.querySelector('[data-testid="stop-button"],[data-testid*="upload-progress"],[aria-label="Stop generating"]');
        return {route:expected,anchor:visible?key(visible):null,offset:visible?visible.getBoundingClientRect().top-edge:0,
          x:Math.max(0,sc.scrollLeft),y:Math.max(0,sc.scrollTop),fraction:max?Math.max(0,Math.min(1,sc.scrollTop/max)):0,
          work:(draft||attachment||busy)?'ACTIVE':(composer?'IDLE':'UNKNOWN')};
        }catch(e){return null;}})()
    """.trimIndent()
    fun restore(route: String,target: PositionTarget,p: Position?,allowFallback: Boolean): String = """
        (function(){try{
        ${prelude(route)}
        if(document.readyState==='loading'||sc.clientHeight===0)return false;
        const mode=${JSONObject.quote(target.name)};
        const anchor=${JSONObject.quote(p?.anchor ?: "")};
        const offset=${p?.offset ?: 0.0}, y=${p?.y ?: 0.0}, x=${p?.x ?: 0.0}, fraction=${p?.fraction ?: 0.0};
        let dest=0;
        if(mode==='BOTTOM'){dest=max;}
        else if(mode==='SAVED'){
          const n=anchor?nodes.find(el=>key(el)===anchor):null;
          if(n){dest=sc.scrollTop+n.getBoundingClientRect().top-edge-offset;}
          else if(!${allowFallback})return false;
          else if(y<=max){dest=y;}else{dest=fraction*max;}
          if(!n&&y>0&&max===0)return false;
        }
        const requested=dest;
        dest=Math.max(0,Math.min(max,dest));
        sc.scrollLeft=Math.max(0,x);sc.scrollTop=dest;
        const actual=sc.scrollTop;
        const n=anchor?nodes.find(el=>key(el)===anchor):null;
        const anchorExact=!!n&&Math.abs(n.getBoundingClientRect().top-edge-offset)<=3;
        const exact=mode!=='SAVED'||(anchor?anchorExact:Math.abs(actual-y)<=3);
        return {ok:Math.abs(actual-dest)<=3,max:max,actual:actual,dest:dest,
          count:nodes.length,anchorFound:!!n,exact:exact&&Math.abs(requested-dest)<=3};
        }catch(e){return false;}})()
    """.trimIndent()
}
