package com.adrianrb.webgptcustom

/** Executes only while the native cover is opaque on the exact ChatGPT home route. */
object ProjectDiscoveryScript {
    val inspect = """
        (function(){try{
          if(location.protocol!=='https:'||!['chatgpt.com','www.chatgpt.com'].includes(location.hostname)||
             location.pathname!=='/'||location.search||location.hash)return null;
          const unique=selectors=>Array.from(new Set(selectors.flatMap(s=>Array.from(document.querySelectorAll(s)))));
          const sidebar=unique(['button[data-testid="open-sidebar-button"]','button[aria-label="Open sidebar"]',
            'button[aria-label="Open navigation menu"]','button[aria-label="Open navigation"]']);
          const projects=unique(['button[aria-label="Expand projects"]','button[aria-label="Show more projects"]',
            'button[data-testid="projects-expand-button"]','button[data-testid="show-more-projects"]']);
          const auth=unique(['a[href="/auth/login"]','a[href="https://chatgpt.com/auth/login"]',
            '[data-testid="login-button"]']);
          let state=window.__wgDiscoveryAttempts;
          if(!state)state=window.__wgDiscoveryAttempts={sidebar:0,projects:0,last:0};
          let expanded=0;
          if(Date.now()-state.last>=1200){
            const eligible=(a)=>a.length===1&&a[0].isConnected&&!a[0].disabled&&a[0].getAttribute('aria-expanded')!=='true';
            if(state.sidebar<2&&eligible(sidebar)){
              state.sidebar++;state.last=Date.now();sidebar[0].click();expanded=1;
            }else if(state.projects<3&&eligible(projects)){
              state.projects++;state.last=Date.now();projects[0].click();expanded=1;
            }
          }
          return {sidebarControls:sidebar.length,projectControls:projects.length,authLinks:auth.length,expanded:expanded};
        }catch(e){return {error:1};}})()
    """.trimIndent()
}
