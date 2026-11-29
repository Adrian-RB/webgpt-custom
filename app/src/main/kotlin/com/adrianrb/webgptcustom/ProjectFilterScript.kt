package com.adrianrb.webgptcustom

import org.json.JSONArray

/**
 * Conservative ChatGPT Projects DOM adapter. It returns project metadata only;
 * never reads message bodies, prompts, files, credentials or account identifiers.
 * Unknown project structures remain covered by the native controller.
 */
object ProjectFilterScript {
    fun inspect(policy:ProjectFilter.Locked):String = """
        (function(){try{
          const words=${JSONArray(policy.words)};
          const norm=s=>String(s||'').normalize('NFKC').replace(/^[\p{White_Space}\u001c-\u001f]+|[\p{White_Space}\u001c-\u001f]+$/gu,'').toLowerCase();
          const matches=name=>{
            const value=norm(name);
            return !!value&&words.some(word=>value.startsWith(word)&&
              (value.length===word.length||!/[\p{L}\p{N}\p{M}]/u.test(Array.from(value.slice(word.length))[0])));
          };
          const allowedHost=h=>h==='chatgpt.com'||h==='www.chatgpt.com';
          const routeOf=url=>{
            try{
              const u=new URL(url,location.href);
              if(u.protocol!=='https:'||!allowedHost(u.hostname)||u.port||u.username||u.password||u.search||u.hash)return null;
              const p=u.pathname.replace(/\/$/,'')||'/';
              return /^\/(?:c\/[A-Za-z0-9_-]{1,200}|g\/[A-Za-z0-9_-]{1,200}(?:\/c\/[A-Za-z0-9_-]{1,200}|\/project)?|share\/[A-Za-z0-9_-]{1,200})$/.test(p)
                ?'https://chatgpt.com'+p:null;
            }catch(e){return null;}
          };
          const projectOf=route=>{
            if(!route)return null;
            let p;
            try{p=new URL(route).pathname;}catch(e){return null;}
            let m=p.match(/^\/g\/(g-p-[A-Za-z0-9_-]{1,200})\/project$/);
            if(m)return {id:m[1],kind:'root',route:'https://chatgpt.com/g/'+m[1]+'/project'};
            m=p.match(/^\/g\/(g-p-[A-Za-z0-9_-]{1,200})\/c\/([A-Za-z0-9_-]{1,200})$/);
            if(m)return {id:m[1],kind:'chat',route:'https://chatgpt.com/g/'+m[1]+'/project'};
            m=p.match(/^\/c\/([A-Za-z0-9_-]{1,200})$/);
            if(m)return {kind:'plainChat',chatId:m[1]};
            return null;
          };
          const activeRoute=routeOf(location.href);
          const nameOf=anchor=>{
            const selectors=['[data-testid="project-name"]','[data-testid="project-title"]','span[dir="auto"]','span.truncate','div.truncate'];
            const values=[];
            for(const selector of selectors){
              for(const node of Array.from(anchor.querySelectorAll(selector))){
                const value=(node.textContent||'').trim();
                if(value&&value.length<=120&&!/[\r\n]/.test(value))values.push(value);
              }
            }
            const unique=Array.from(new Set(values.map(norm)));
            if(unique.length===1)return values.find(v=>norm(v)===unique[0])||'';
            if(unique.length>1)return '';
            const fallback=anchor.getAttribute('title')||anchor.getAttribute('aria-label')||anchor.textContent||'';
            const value=fallback.trim();
            return value.length>0&&value.length<=120&&!/[\r\n]/.test(value)?value:'';
          };
          const rowFor=anchor=>anchor.closest('[data-testid="project-item"],[data-testid="project-row"],[data-testid="history-item"],[data-testid="conversation-item"],li,[role="listitem"]')||anchor;
          const navSelector='nav a[href],aside a[href],[role="navigation"] a[href],#stage-slideover-sidebar a[href],[data-testid="sidebar"] a[href]';
          const homeRoute=allowedHost(location.hostname)&&location.pathname==='/'&&!location.search&&!location.hash;
          // Remove only our previous document's filter marks on SPA return, while native cover is opaque.
          if(homeRoute){
            const old=document.getElementById('webgpt-project-filter');
            if(old){old.remove();for(const el of document.querySelectorAll('[data-wg-hidden-surface],[data-wg-project-allowed]')){el.removeAttribute('data-wg-hidden-surface');el.removeAttribute('data-wg-project-allowed');}
              document.documentElement.removeAttribute('data-wg-main-blocked');document.documentElement.removeAttribute('data-wg-project-home');}
          }else for(const el of document.querySelectorAll('[data-wg-hidden-surface]'))el.removeAttribute('data-wg-hidden-surface');
          const navAnchors=Array.from(document.querySelectorAll(navSelector));
          const allAnchors=Array.from(document.querySelectorAll('a[href]'));
          if(!homeRoute)for(const a of allAnchors)a.removeAttribute('data-wg-project-allowed');
          let projectLinks=0;
          const byId=new Map(),conflicts=new Set();
          for(const a of navAnchors){
            const p=projectOf(routeOf(a.href));
            if(!p||p.kind!=='root')continue;
            projectLinks++;
            const name=nameOf(a);
            if(!name)continue;
            const previous=byId.get(p.id);
            if(previous&&norm(previous.name)!==norm(name)){
              byId.delete(p.id);conflicts.add(p.id);
            }else if(!conflicts.has(p.id)){
              byId.set(p.id,{id:p.id,name:name,route:p.route,node:a});
            }
          }
          // On home: read project metadata only; no site filtering or event guards.
          if(homeRoute){
            const projects=Array.from(byId.values()).filter(p=>matches(p.name)).map(p=>({id:p.id,name:p.name,route:p.route}))
              .sort((a,b)=>norm(a.name).localeCompare(norm(b.name)));
            return {route:'https://chatgpt.com/',home:true,projectId:'',projectName:'',projectRoute:'',
              projectVerified:false,membershipVerified:false,projects:projects,ready:document.readyState!=='loading',
              counts:{anchors:allAnchors.length,navigationAnchors:navAnchors.length,projectLinks:projectLinks,namedProjects:byId.size,matches:projects.length,
                main:document.querySelector('main,[role="main"]')?1:0,navigation:navAnchors.length?1:0,ready:document.readyState!=='loading'?1:0}};
          }
          const active=projectOf(activeRoute);
          let activeProjectId=active&&active.id||'';
          let activeName='';
          let projectVerified=false;
          let membershipVerified=false;
          if(active&&active.kind==='root'){
            const headingNodes=Array.from(document.querySelectorAll('main h1,[role="main"] h1,header h1,[role="heading"][aria-level="1"]'));
            const headings=headingNodes
              .map(x=>(x.textContent||'').trim()).filter(x=>x&&x.length<=120&&!/[\r\n]/.test(x));
            const headingNames=Array.from(new Set(headings.map(norm)));
            const sidebar=byId.get(active.id);
            if(headingNames.length===1){
              activeName=headings.find(x=>norm(x)===headingNames[0])||'';
              if(sidebar&&norm(sidebar.name)!==norm(activeName))activeName='';
              else projectVerified=!!activeName;
              membershipVerified=projectVerified;
            }
          }else if(active&&(active.kind==='chat'||active.kind==='plainChat')){
            const breadcrumbAnchors=Array.from(document.querySelectorAll('header a[href]'))
              .filter(a=>{const p=projectOf(routeOf(a.href));return p&&p.kind==='root'&&(active.kind==='plainChat'||p.id===active.id);});
            const breadcrumbs=breadcrumbAnchors.map(a=>nameOf(a)).filter(Boolean);
            const names=Array.from(new Set(breadcrumbs.map(norm)));
            const breadcrumbIds=Array.from(new Set(Array.from(document.querySelectorAll('header a[href]'))
              .map(a=>projectOf(routeOf(a.href))).filter(p=>p&&p.kind==='root').map(p=>p.id)));
            if(names.length===1&&breadcrumbIds.length===1){
              activeProjectId=breadcrumbIds[0];
              activeName=breadcrumbs.find(x=>norm(x)===names[0])||'';
              const sidebar=byId.get(activeProjectId);
              if(sidebar&&norm(sidebar.name)!==norm(activeName))activeName='';
              else projectVerified=!!activeName;
              membershipVerified=projectVerified;
            }
          }
          if(projectVerified&&activeProjectId&&!conflicts.has(activeProjectId)&&!byId.has(activeProjectId)){
            byId.set(activeProjectId,{id:activeProjectId,name:activeName,route:'https://chatgpt.com/g/'+activeProjectId+'/project'});
          }
          const allowedProjects=new Map();
          for(const [id,p] of byId.entries())if(matches(p.name))allowedProjects.set(id,p);
          for(const a of allAnchors){
            a.removeAttribute('data-wg-project-allowed');
            const route=routeOf(a.href);
            const p=projectOf(route);
            if(p&&p.kind==='plainChat'&&active&&active.kind==='root'&&projectVerified&&
                allowedProjects.has(activeProjectId)&&a.closest('main,[role="main"]')){
              a.setAttribute('data-wg-project-allowed','1');
              rowFor(a).removeAttribute('data-wg-hidden-surface');
            }else if(p&&allowedProjects.has(p.id)){
              if(p.kind==='chat'||(p.kind==='root'&&(matches(nameOf(a))||(byId.has(p.id)&&matches(byId.get(p.id).name))))){
                a.setAttribute('data-wg-project-allowed','1');
                const row=rowFor(a);row.removeAttribute('data-wg-hidden-surface');
              }
            }else if(route&&(/\/(?:c|share)\//.test(new URL(route).pathname)||new URL(route).pathname.startsWith('/g/'))){
              const row=rowFor(a);
              row.setAttribute('data-wg-hidden-surface','1');
            }
          }
          if(!document.__wgProjectClickGuard){
            document.__wgProjectClickGuard=true;
            document.addEventListener('click',event=>{
              if(location.pathname==='/'&&!location.search&&!location.hash)return;
              const anchor=event.target&&event.target.closest?event.target.closest('a[href]'):null;
              if(!anchor)return;
              const route=routeOf(anchor.href);
              if(!route)return;
              const path=new URL(route).pathname;
              if(/^\/(?:c|g|share)\//.test(path)&&anchor.getAttribute('data-wg-project-allowed')!=='1'){
                event.preventDefault();event.stopImmediatePropagation();
              }
            },true);
          }
          // Any unsupported history/search surface containing chat links is hidden as a whole.
          for(const surface of document.querySelectorAll('[data-testid*="search"],[role="dialog"]')){
            const search=surface.matches('[data-testid*="search"]');
            const hasChats=!!surface.querySelector('a[href*="/c/"],a[href*="/share/"],a[href*="/g/"]');
            if(search||surface.getAttribute('role')==='dialog'||hasChats)surface.setAttribute('data-wg-hidden-surface','1');
          }
          // Hide only global sidebar creation controls. The approved project composer stays available.
          for(const button of document.querySelectorAll('button[aria-label],button[title],button[data-testid]')){
            const inNavigation=!!button.closest('nav,aside,[role="navigation"]');
            const label=norm([button.getAttribute('aria-label'),button.getAttribute('title'),button.getAttribute('data-testid'),button.textContent].filter(Boolean).join(' '));
            if(inNavigation&&/new chat|new conversation|create chat|search/.test(label))button.setAttribute('data-wg-hidden-surface','1');
          }
          const styleId='webgpt-project-filter';
          let style=document.getElementById(styleId);
          if(!style){style=document.createElement('style');style.id=styleId;document.head.appendChild(style);}
          const css='a[href*="/c/"]:not([data-wg-project-allowed="1"]),a[href*="/share/"]:not([data-wg-project-allowed="1"]),a[href*="/g/"]:not([data-wg-project-allowed="1"]) ,[data-wg-hidden-surface],[data-testid*="search"],[role="dialog"]{display:none!important} html[data-wg-main-blocked] main,html[data-wg-main-blocked] [role="main"]{visibility:hidden!important} html[data-wg-project-home] main,html[data-wg-project-home] [role="main"]{display:none!important}';
          if(style.textContent!==css)style.textContent=css;
          const home=allowedHost(location.hostname)&&location.pathname==='/'&&!location.search&&!location.hash&&
            !!document.querySelector('main,[role="main"]');
          if(home)document.documentElement.setAttribute('data-wg-project-home','1');
          else document.documentElement.removeAttribute('data-wg-project-home');
          const projectAllowed=!!(activeProjectId&&projectVerified&&!conflicts.has(activeProjectId)&&allowedProjects.has(activeProjectId)&&activeName&&matches(activeName));
          if(home||projectAllowed)document.documentElement.removeAttribute('data-wg-main-blocked');
          else document.documentElement.setAttribute('data-wg-main-blocked','1');
          const projects=Array.from(allowedProjects.values()).map(p=>({id:p.id,name:p.name,route:p.route}))
            .sort((a,b)=>norm(a.name).localeCompare(norm(b.name)));
          const result={
            route:activeRoute||(home?'https://chatgpt.com/':''),
            home:home,
            projectId:activeProjectId,
            projectName:activeName,
            projectRoute:activeProjectId?'https://chatgpt.com/g/'+activeProjectId+'/project':'',
            projectVerified:projectVerified,
            membershipVerified:membershipVerified,
            projects:projects,
            ready:document.readyState!=='loading',
            counts:{anchors:allAnchors.length,navigationAnchors:navAnchors.length,projectLinks:projectLinks,namedProjects:byId.size,matches:projects.length,main:document.querySelector('main,[role="main"]')?1:0,navigation:navAnchors.length?1:0,ready:document.readyState!=='loading'?1:0}
          };
          return result;
        }catch(e){return null;}})()
    """.trimIndent()
}
