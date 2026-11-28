// Execute the exact Kotlin-generated project-filter script against synthetic DOM fixtures.
const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const source=fs.readFileSync('app/src/main/kotlin/com/adrianrb/webgptcustom/ProjectFilterScript.kt','utf8');
const match=source.match(/fun inspect\(policy:ProjectFilter\.Locked\):String = """([\s\S]*?)"""\.trimIndent\(\)/);
assert.ok(match,'Kotlin project inspection script found');
const inspect=match[1].replace('${JSONArray(policy.words)}','["tcg","webgpt"]');

function attrs(){return {attrs:{},setAttribute(k,v){this.attrs[k]=v},removeAttribute(k){delete this.attrs[k]},getAttribute(k){return this.attrs[k]??null}}}
function makeEnvironment({href='https://chatgpt.com/',projects=[],chats=[],mainChats=[],standalone=[],gpts=[],headings=[],breadcrumbs=[],search=false}={}){
  const nav=attrs(),main=attrs(),allRows=[],allButtons=[],allAnchors=[];
  const row=()=>{const r=attrs();allRows.push(r);return r};
  const anchor=(url,name,where='nav')=>{
    const r=row();
    const a=Object.assign(attrs(),{
      href:url,row:r,textContent:name||'',
      querySelectorAll(selector){return selector.includes('span[dir="auto"]')&&name?[{textContent:name}]:[]},
      closest(selector){
        if(selector==='nav,aside,[role="navigation"]'&&where==='nav')return nav;
        if(selector==='main,[role="main"]'&&where==='main')return main;
        if(selector.includes('[data-testid="project-item"]')||selector.includes('li,')||selector.includes('[role="listitem"]'))return r;
        return null;
      }
    });
    allAnchors.push(a);return a;
  };
  const projectAnchors=projects.map(p=>anchor('https://chatgpt.com/g/'+p.id+'/project',p.name));
  const chatAnchors=chats.map(c=>anchor('https://chatgpt.com/g/'+c.projectId+'/c/'+c.chatId,c.title||''));
  const mainChatAnchors=mainChats.map(c=>anchor('https://chatgpt.com/c/'+c.chatId,c.title||'','main'));
  const standaloneAnchors=standalone.map(c=>anchor('https://chatgpt.com/c/'+c.id,c.title||''));
  const gptAnchors=gpts.map(g=>anchor('https://chatgpt.com/g/'+g.id,g.name||''));
  const crumbAnchors=breadcrumbs.map(p=>anchor('https://chatgpt.com/g/'+p.id+'/project',p.name,'main'));
  const navAnchors=[...projectAnchors,...chatAnchors,...standaloneAnchors,...gptAnchors];
  const navNewChat=Object.assign(attrs(),{textContent:'New chat',getAttribute(k){return k==='aria-label'?'New chat':null},closest(){return nav}});
  const navSearch=Object.assign(attrs(),{textContent:'Search',getAttribute(k){return k==='aria-label'?'Search':null},closest(){return nav}});
  const projectComposer=Object.assign(attrs(),{textContent:'New chat',getAttribute(k){return k==='aria-label'?'New chat':null},closest(){return null}});
  allButtons.push(navNewChat,navSearch,projectComposer);
  const dialog=search?Object.assign(attrs(),{matches(){return true},querySelector(){return standaloneAnchors[0]||null}}):null;
  let style=null;
  const document={
    readyState:'complete',title:'ChatGPT',documentElement:attrs(),
    head:{appendChild(x){style=x}},
    addEventListener(type,fn){this.clickGuard=fn},
    createElement(){return {textContent:'',id:''}},
    getElementById(id){return style&&style.id===id?style:null},
    querySelector(selector){
      if(selector==='nav,aside,[role="navigation"]')return nav;
      if(selector==='main,[role="main"]')return main;
      return null;
    },
    querySelectorAll(selector){
      if(selector.startsWith('nav a[href],aside a[href],[role="navigation"] a[href]'))return navAnchors;
      if(selector==='a[href]')return allAnchors;
      if(selector==='[data-wg-hidden-surface]')return [...allRows,...allButtons].filter(x=>x.attrs['data-wg-hidden-surface']);
      if(selector.startsWith('main h1'))return headings.map(textContent=>({textContent}));
      if(selector.startsWith('header a[href]'))return crumbAnchors;
      if(selector.startsWith('[data-testid*="search"]'))return dialog?[dialog]:[];
      if(selector.startsWith('button[aria-label]'))return allButtons;
      return [];
    }
  };
  const url=new URL(href);
  const location={href,hostname:url.hostname,pathname:url.pathname,origin:url.origin,search:url.search,hash:url.hash};
  class FakeMutationObserver{constructor(callback){this.callback=callback;this.active=false}observe(){this.active=true}disconnect(){this.active=false}}
  const window={};
  const context={document,location,URL,window,MutationObserver:FakeMutationObserver};
  const result=vm.runInNewContext(inspect,context);
  return {result,document,context,navAnchors,projectAnchors,chatAnchors,mainChatAnchors,standaloneAnchors,gptAnchors,crumbAnchors,navNewChat,navSearch,projectComposer,dialog,style,rows:allRows,buttons:allButtons};
}

{
  const e=makeEnvironment({
    projects:[{id:'g-p-tcg',name:'TCG Card App'},{id:'g-p-personal',name:'Personal Finances'},{id:'g-p-webgpt',name:'WebGPT Custom'}],
    chats:[{projectId:'g-p-tcg',chatId:'chat-1',title:'Completely unrelated title'}],
    standalone:[{id:'solo',title:'TCG Standalone'}],
    gpts:[{id:'g-custom',name:'TCG Custom GPT'}]
  });
  assert.equal(e.result.home,true);
  assert.equal(e.result.counts.matches,2);
  assert.equal(e.result.counts.namedProjects,3);
  assert.deepEqual(Array.from(e.result.projects,p=>p.name),['TCG Card App','WebGPT Custom']);
  assert.equal(e.projectAnchors[0].attrs['data-wg-project-allowed'],'1');
  assert.equal(e.chatAnchors[0].attrs['data-wg-project-allowed'],'1');
  assert.equal(e.projectAnchors[1].attrs['data-wg-project-allowed'],undefined);
  assert.equal(e.projectAnchors[1].row.attrs['data-wg-hidden-surface'],'1');
  assert.equal(e.standaloneAnchors[0].row.attrs['data-wg-hidden-surface'],'1');
  assert.equal(e.gptAnchors[0].row.attrs['data-wg-hidden-surface'],'1');
  assert.equal(e.navNewChat.attrs['data-wg-hidden-surface'],'1');
  assert.equal(e.navSearch.attrs['data-wg-hidden-surface'],'1');
  assert.equal(e.projectComposer.attrs['data-wg-hidden-surface'],undefined);
  assert.equal(e.document.documentElement.attrs['data-wg-project-home'],'1');
  assert.equal(e.document.documentElement.attrs['data-wg-main-blocked'],undefined);
  assert.equal(typeof e.document.clickGuard,'function');
  let prevented=false,stopped=false;
  e.document.clickGuard({target:{closest(){return e.standaloneAnchors[0]}},preventDefault(){prevented=true},stopImmediatePropagation(){stopped=true}});
  assert.equal(prevented,true);assert.equal(stopped,true);
  e.document.readyState='loading';
  assert.equal(vm.runInNewContext(inspect,e.context).ready,false);
  e.document.readyState='complete';
  assert.equal(vm.runInNewContext(inspect,e.context).ready,true);
}

{
  const e=makeEnvironment({
    href:'https://chatgpt.com/g/g-p-tcg/project',
    projects:[{id:'g-p-tcg',name:'TCG Card App'}],
    headings:['TCG Card App']
  });
  assert.equal(e.result.projectVerified,true);
  assert.equal(e.result.projectId,'g-p-tcg');
  assert.equal(e.result.projectName,'TCG Card App');
  assert.equal(e.result.projectRoute,'https://chatgpt.com/g/g-p-tcg/project');
  assert.equal(e.document.documentElement.attrs['data-wg-main-blocked'],undefined);
}

{
  const e=makeEnvironment({
    href:'https://chatgpt.com/g/g-p-tcg/project',
    projects:[{id:'g-p-tcg',name:'TCG Card App'}],
    headings:['TCG Card App'],
    mainChats:[{chatId:'chat-inside',title:'Personal-looking chat title'}]
  });
  assert.equal(e.result.projectVerified,true);
  assert.equal(e.mainChatAnchors[0].attrs['data-wg-project-allowed'],'1');
}

{
  const e=makeEnvironment({
    href:'https://chatgpt.com/g/g-p-tcg/c/chat-2',
    projects:[{id:'g-p-tcg',name:'TCG Card App'}],
    chats:[{projectId:'g-p-tcg',chatId:'chat-2',title:'Private Notes'}],
    breadcrumbs:[{id:'g-p-tcg',name:'TCG Card App'}]
  });
  assert.equal(e.result.projectVerified,true);
  assert.equal(e.result.projectName,'TCG Card App');
  assert.equal(e.chatAnchors[0].attrs['data-wg-project-allowed'],'1');
  assert.equal(e.document.documentElement.attrs['data-wg-main-blocked'],undefined);
}

{
  const e=makeEnvironment({
    href:'https://chatgpt.com/g/g-p-personal/project',
    projects:[{id:'g-p-personal',name:'Personal Finances'}],
    headings:['Personal Finances']
  });
  assert.equal(e.result.projectVerified,true);
  assert.equal(e.result.projects.length,0);
  assert.equal(e.document.documentElement.attrs['data-wg-main-blocked'],'1');
}

{
  const e=makeEnvironment({
    href:'https://chatgpt.com/c/chat-3',
    projects:[{id:'g-p-tcg',name:'TCG Card App'}],
    breadcrumbs:[{id:'g-p-tcg',name:'TCG Card App'}]
  });
  assert.equal(e.result.projectVerified,true);
  assert.equal(e.result.membershipVerified,true);
  assert.equal(e.result.projectId,'g-p-tcg');
  assert.equal(e.result.projectName,'TCG Card App');
  assert.equal(e.document.documentElement.attrs['data-wg-main-blocked'],undefined);
}

for(const href of ['https://chatgpt.com/c/standalone','https://chatgpt.com/g/g-custom','https://chatgpt.com/g/g-p-tcg/project']){
  const e=makeEnvironment({href});
  if(href.endsWith('/project'))assert.equal(e.result.projectVerified,false);
  else assert.equal(e.result.projectVerified,false);
  assert.equal(e.document.documentElement.attrs['data-wg-main-blocked'],'1');
}
{
  const e=makeEnvironment({
    href:'https://chatgpt.com/',
    projects:[{id:'g-p-tcg',name:'TCG Card App'}],
    search:true
  });
  assert.equal(e.result.home,true);
  assert.equal(e.dialog.attrs['data-wg-hidden-surface'],'1');
}
{
  const e=makeEnvironment({href:'https://chatgpt.com/g/g-p-tcg/project?search=all',projects:[{id:'g-p-tcg',name:'TCG Card App'}],headings:['TCG Card App']});
  assert.equal(e.result.projectVerified,false);
  assert.equal(e.document.documentElement.attrs['data-wg-main-blocked'],'1');
}
console.log('Project filter synthetic DOM fixtures passed');
