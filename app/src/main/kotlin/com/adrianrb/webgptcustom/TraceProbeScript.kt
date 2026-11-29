package com.adrianrb.webgptcustom

/** Bounded read-only structure/timing probe. Never returns text, URLs or attribute values. */
object TraceProbeScript {
    val inspect = """
        (function(){try{
          if(location.protocol!=='https:'||!['chatgpt.com','www.chatgpt.com','auth.openai.com'].includes(location.hostname))return null;
          const q=s=>document.querySelectorAll(s).length;
          const out={ready:document.readyState==='loading'?0:document.readyState==='interactive'?1:2,
            elements:q('*'),anchors:q('a[href]'),buttons:q('button'),forms:q('form'),inputs:q('input'),
            iframes:q('iframe'),scripts:q('script'),modules:q('script[type="module"]'),styles:q('style,link[rel="stylesheet"]'),
            navs:q('nav'),asides:q('aside'),headers:q('header'),dialogs:q('[role="dialog"],dialog'),
            roleNavigation:q('[role="navigation"]'),roleButton:q('[role="button"]'),
            testIds:q('[data-testid]'),ariaLabels:q('[aria-label]'),titles:q('[title]'),
            expandedTrue:q('[aria-expanded="true"]'),expandedFalse:q('[aria-expanded="false"]'),
            sidebarId:q('#stage-slideover-sidebar'),sidebarTestId:q('[data-testid="sidebar"]'),
            projectNameNodes:q('[data-testid="project-name"],[data-testid="project-title"]'),
            projectRootLinks:0,projectChatLinks:0,plainChatLinks:0,unknownLinks:0,
            hiddenMarkers:q('[data-wg-hidden-surface]'),filterStyle:q('#webgpt-project-filter'),
            filterActive:q('html[data-wg-main-blocked],html[data-wg-project-home]'),
            main:q('main,[role="main"]'),mainVisible:0,
            viewportWidth:window.innerWidth||0,viewportHeight:window.innerHeight||0,
            bodyWidth:document.body?.clientWidth||0,bodyHeight:document.body?.clientHeight||0};
          for(const a of Array.from(document.querySelectorAll('a[href]')).slice(0,3000)){
            try{
              const u=new URL(a.href,location.href);
              if(u.hostname!=='chatgpt.com'&&u.hostname!=='www.chatgpt.com'){out.unknownLinks++;continue;}
              if(/^\/g\/g-p-[A-Za-z0-9_-]+\/project\/?$/.test(u.pathname))out.projectRootLinks++;
              else if(/^\/g\/g-p-[A-Za-z0-9_-]+\/c\//.test(u.pathname))out.projectChatLinks++;
              else if(/^\/c\//.test(u.pathname))out.plainChatLinks++;
              else out.unknownLinks++;
            }catch(e){out.unknownLinks++;}
          }
          const main=document.querySelector('main,[role="main"]');
          if(main){const s=getComputedStyle(main);out.mainVisible=(s.display!=='none'&&s.visibility!=='hidden'&&main.getClientRects().length)?1:0;}
          const resources=performance.getEntriesByType('resource').slice(-1000);
          Object.assign(out,{resourceCount:resources.length,resourceScripts:0,resourceCss:0,resourceFetch:0,resourceXhr:0,resourceImages:0,resourceOther:0,resourceSlow:0,resourceZeroTransfer:0});
          for(const r of resources){
            const key=({script:'resourceScripts',css:'resourceCss',link:'resourceCss',fetch:'resourceFetch',xmlhttprequest:'resourceXhr',img:'resourceImages'})[r.initiatorType]||'resourceOther';
            out[key]++;if(r.duration>=2000)out.resourceSlow++;if(r.transferSize===0)out.resourceZeroTransfer++;
          }
          const n=performance.getEntriesByType('navigation')[0];
          if(n){out.domReadyMs=Math.round(n.domContentLoadedEventEnd||0);out.loadMs=Math.round(n.loadEventEnd||0);}
          return out;
        }catch(e){return {error:1};}})()
    """.trimIndent()
}
