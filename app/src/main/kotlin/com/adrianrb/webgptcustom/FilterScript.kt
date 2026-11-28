package com.adrianrb.webgptcustom

import org.json.JSONArray
import org.json.JSONObject

object FilterScript {
    // No message bodies or credentials returned. Only exact history-link title
    // evidence for the active route; hide unverified links on known surfaces.
    fun inspect(policy: ConversationFilter.Locked,prefix: String?): String = """
        (function(){try{
        const words=${JSONArray(policy.words)};
        const newPrefix=${JSONObject.quote(prefix ?: "")};
        const normal=s=>String(s||'').normalize('NFKC').replace(/^[\p{White_Space}\u001c-\u001f]+|[\p{White_Space}\u001c-\u001f]+$/gu,'').toLowerCase();
        const match=s=>{const t=normal(s);return words.some(w=>t.startsWith(w)&&
          (t.length===w.length||!/[\p{L}\p{N}\p{M}]/u.test(Array.from(t.slice(w.length))[0])));};
        const routeOf=url=>{try{const u=new URL(url,location.href);
          if(u.protocol!=='https:'||!['chatgpt.com','www.chatgpt.com'].includes(u.hostname)||u.port||u.username||u.password)return null;
          const p=u.pathname.replace(/\/$/,'')||'/';
          return /^\/(?:c\/[A-Za-z0-9_-]+|g\/[A-Za-z0-9_-]+\/c\/[A-Za-z0-9_-]+|share\/[A-Za-z0-9_-]+)$/.test(p)?'https://chatgpt.com'+p:null;
        }catch(e){return null;}};
        const current=routeOf(location.href);
        const home=['chatgpt.com','www.chatgpt.com'].includes(location.hostname)&&location.pathname==='/'&&!location.search&&!location.hash;
        const titleOf=a=>{
          // A title-bearing history label is different from a search excerpt.
          const label=a.querySelector('[data-testid="conversation-title"],span[dir="auto"],div.truncate,span.truncate');
          const text=label?label.textContent:a.getAttribute('title');
          return typeof text==='string'&&text.trim().length<=500?text.trim():'';
        };
        const styleId='webgpt-local-prefix-policy';
        let style=document.getElementById(styleId);
        if(!style){style=document.createElement('style');style.id=styleId;document.head.appendChild(style);}
        const css='a[href*="/c/"]:not([data-wg-prefix-allowed="1"]),a[href*="/share/"]:not([data-wg-prefix-allowed="1"]){display:none!important} html[data-wg-main-blocked] main,html[data-wg-main-blocked] [role="main"]{visibility:hidden!important} [data-wg-hidden-surface],[data-testid="history-item"]:not([data-wg-row-approved="1"]),[data-testid="conversation-item"]:not([data-wg-row-approved="1"]),[data-testid*="search-dialog"],[data-testid*="search-modal"]{display:none!important}';
        if(style.textContent!==css)style.textContent=css;
        // Trust only a user action on the known home composer, and expire it.
        // A new document, explicit history link click or other route invalidates the intent.
        if(!window.__wgNewTracker){
          const tracker={armed:false,known:[],until:0,candidate:null,prefix:''};
          window.__wgNewTracker=tracker;
          document.addEventListener('click',e=>{
            if(!e.isTrusted)return;
            const a=e.target.closest&&e.target.closest('a[href]');
            if(a&&routeOf(a.href)){
              tracker.armed=false;tracker.candidate=null;
              if(a.getAttribute('data-wg-prefix-allowed')!=='1'){e.preventDefault();e.stopImmediatePropagation();}
              return;
            }
            const button=e.target.closest&&e.target.closest('button[data-testid="send-button"]');
            if(button&&location.pathname==='/'&&tracker.prefix&&button.closest('main,[role="main"]')){
              tracker.known=Array.from(document.querySelectorAll('nav a[href],aside a[href]')).map(a=>routeOf(a.href)).filter(Boolean);
              tracker.until=Date.now()+60000;tracker.armed=true;tracker.candidate=null;
            }
          },true);
          document.addEventListener('keydown',e=>{
            if(e.isTrusted&&e.key==='Enter'&&!e.shiftKey&&!e.isComposing&&location.pathname==='/'&&tracker.prefix&&
              e.target.closest&&e.target.closest('#prompt-textarea,[data-testid="prompt-textarea"]')){
              tracker.known=Array.from(document.querySelectorAll('nav a[href],aside a[href]')).map(a=>routeOf(a.href)).filter(Boolean);
              tracker.until=Date.now()+60000;tracker.armed=true;tracker.candidate=null;
            }
          },true);
        }
        const tracker=window.__wgNewTracker;
        if(home) {
          if(tracker.candidate){tracker.armed=false;tracker.candidate=null;}
          tracker.prefix=newPrefix;
        }
        if(current&&tracker.armed&&!tracker.known.includes(current)&&Date.now()<tracker.until&&!tracker.candidate)
          tracker.candidate=current;
        if(Date.now()>=tracker.until||(!home&&tracker.candidate!==current))tracker.armed=false;
        function titleEvidence(r,titles){
          const unique=Array.from(new Set(titles));
          const page=normal(document.title);
          const title=unique.length===1?unique[0]:'';
          const agrees=title&&(page===normal(title)||page===normal(title)+' - chatgpt'||page==='chatgpt - '+normal(title));
          return agrees?title:'';
        }
        function scan(){
          const active=routeOf(location.href);
          let titles=[];
          for(const row of document.querySelectorAll('[data-wg-hidden-surface]'))row.removeAttribute('data-wg-hidden-surface');
          for(const a of document.querySelectorAll('a[href]')){
            const r=routeOf(a.href);
            if(!r){a.removeAttribute('data-wg-prefix-allowed');continue;}
            const nav=a.closest('nav,[role="navigation"],aside');
            const title=nav?titleOf(a):'';
            const allowed=!!title&&match(title);
            if(allowed)a.setAttribute('data-wg-prefix-allowed','1');else a.removeAttribute('data-wg-prefix-allowed');
            const row=nav&&a.closest('[data-testid="history-item"],[data-testid="conversation-item"],li');
            if(row&&row.querySelectorAll('a[href]').length===1) {
              if(allowed)row.removeAttribute('data-wg-hidden-surface');
              else row.setAttribute('data-wg-hidden-surface','1');
            }
            if(r===active&&nav&&title)titles.push(title);
          }
          // A conversation row with no single supported route/title is unverifiable.
          for(const row of document.querySelectorAll('[data-testid="history-item"],[data-testid="conversation-item"]')){
            const links=Array.from(row.querySelectorAll('a[href]')).filter(a=>routeOf(a.href));
            if(links.length===1&&links[0].getAttribute('data-wg-prefix-allowed')==='1')
              row.setAttribute('data-wg-row-approved','1');
            else {
              row.removeAttribute('data-wg-row-approved');
              row.setAttribute('data-wg-hidden-surface','1');
            }
          }
          // Search results can contain body snippets and non-link controls.
          // Hide identifiable unsupported dialogs rather than trust excerpt text.
          for(const surface of document.querySelectorAll('[data-testid*="search-dialog"],[data-testid*="search-modal"],[role="dialog"]')){
            const unsafe=surface.matches('[data-testid*="search-dialog"],[data-testid*="search-modal"]')||!!surface.querySelector('a[href*="/c/"],a[href*="/share/"]');
            if(unsafe)surface.setAttribute('data-wg-hidden-surface','1');
          }
          const main=document.querySelector('main,[role="main"]');
          const safeHome=location.pathname==='/'&&!location.search&&!location.hash&&!!main&&!main.querySelector('[data-message-id],[data-testid^="conversation-turn-"]')&&
            (!!main.querySelector('#prompt-textarea,[data-testid="prompt-textarea"]')||!!document.querySelector('[data-testid="login-button"]'));
          const headers=Array.from(document.querySelectorAll('header [data-testid="conversation-title"]'));
          if(active&&headers.length===1) {
            const text=(headers[0].textContent||'').trim();
            if(text&&text.length<=500)titles.push(text);
          }
          const verified=titleEvidence(active,titles);
          if(safeHome||(active&&verified&&match(verified)))document.documentElement.removeAttribute('data-wg-main-blocked');
          else document.documentElement.setAttribute('data-wg-main-blocked','1');
          return titles;
        }
        if(window.__wgPrefixObserver)window.__wgPrefixObserver.disconnect();
        const titles=scan();
        // Each evaluation installs a narrow observer for late/recycled entries.
        // A title change requires a fresh native route/title check as well.
        const observer=new MutationObserver(records=>{
          const changedRoute=routeOf(location.href)!==current;
          const relevant=changedRoute||records.some(r=>{
            const el=r.target.nodeType===1?r.target:r.target.parentElement;
            if(!el||typeof el.closest!=='function')return true;
            if(el.closest('nav,aside,header,head,[role="navigation"],[role="dialog"],[data-testid*="search"]'))return true;
            return !current; // home must hide when a new conversation starts
          });
          if(!relevant)return;
          observer.disconnect();scan();
          observer.observe(document.documentElement,{subtree:true,childList:true,characterData:true,attributes:true,attributeFilter:['href','title']});});
        observer.observe(document.documentElement,{subtree:true,childList:true,characterData:true,attributes:true,attributeFilter:['href','title']});
        window.__wgPrefixObserver=observer;
        const title=titleEvidence(current,titles);
        const main=document.querySelector('main,[role="main"]');
        const safeHome=home&&!!main&&!main.querySelector('[data-message-id],[data-testid^="conversation-turn-"]')&&
          (!!main.querySelector('#prompt-textarea,[data-testid="prompt-textarea"]')||!!document.querySelector('[data-testid="login-button"]'));
        return {route:current||(home?'https://chatgpt.com/':''),title:title,
          home:safeHome,ready:document.readyState!=='loading',
          newChat:!!(tracker.armed&&tracker.candidate===current&&tracker.prefix===newPrefix&&Date.now()<tracker.until)};
        }catch(e){return null;}})()
    """.trimIndent()
    // Best-effort, strictly scoped to an explicit new-chat intent. Do not use
    // undocumented network endpoints or a generic global Rename menu.
    fun tryRenameNew(route: String,prefix: String,title: String): String = """
        (function(){try{
          const expected=${JSONObject.quote(route)},prefix=${JSONObject.quote(prefix)},oldTitle=${JSONObject.quote(title)};
          const valid=()=>{const t=window.__wgNewTracker;
            return location.origin+location.pathname.replace(/\/$/,'')===expected&&t&&t.armed&&
              t.candidate===expected&&t.prefix===prefix&&Date.now()<t.until;};
          if(!valid())return false;
          const links=Array.from(document.querySelectorAll('nav a[href],aside a[href],[role="navigation"] a[href]'))
            .filter(a=>{try{const u=new URL(a.href);return u.origin+u.pathname.replace(/\/$/,'')===expected;}catch(e){return false;}});
          if(links.length!==1)return false;
          const a=links[0];
          const label=a.querySelector('[data-testid="conversation-title"],span[dir="auto"],div.truncate,span.truncate');
          if((label?label.textContent:a.getAttribute('title')||'').trim()!==oldTitle)return false;
          const row=a.closest('[data-testid="history-item"],[data-testid="conversation-item"],li');
          if(!row||row.querySelectorAll('a[href]').length!==1)return false;
          const buttons=Array.from(row.querySelectorAll('button[aria-controls]')).filter(b=>b.getAttribute('aria-haspopup')==='menu');
          if(buttons.length!==1)return false;
          const button=buttons[0],menuId=button.getAttribute('aria-controls');
          if(!menuId)return false;
          button.click();
          setTimeout(()=>{
            if(!valid()||!row.isConnected)return;
            const menu=document.getElementById(menuId);
            if(!menu||menu.getAttribute('role')!=='menu')return;
            const actions=Array.from(menu.querySelectorAll('[role="menuitem"],button')).filter(x=>(x.textContent||'').trim()==='Rename');
            if(actions.length!==1)return;
            actions[0].click();
            setTimeout(()=>{
              if(!valid()||!row.isConnected)return;
              const inputs=row.querySelectorAll('input[type="text"],input:not([type])');
              if(inputs.length!==1)return;
              const input=inputs[0];
              if(input.value.trim()!==oldTitle)return;
              const value=prefix+' - '+oldTitle;
              const setter=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;
              setter.call(input,value);
              input.dispatchEvent(new Event('input',{bubbles:true}));
              input.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',bubbles:true}));
            },250);
          },250);
          return true;
        }catch(e){return false;}})()
    """.trimIndent()
}
