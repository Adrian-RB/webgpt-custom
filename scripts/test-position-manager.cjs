// Executes the exact generated PositionManager JS bodies against a synthetic DOM.
const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');
const source = fs.readFileSync('app/src/main/kotlin/com/adrianrb/webgptcustom/PositionManager.kt','utf8');
const parts = [...source.matchAll(/"""\s*([\s\S]*?)\s*"""\.trimIndent\(\)/g)].map(x=>x[1]);
assert.equal(parts.length,3);
const route = 'https://chatgpt.com/c/fixture';
const prelude = parts[0].replace('${JSONObject.quote(route)}',JSON.stringify(route));
function script(index, values={}) {
  let s = parts[index].replace('${prelude(route)}',prelude);
  const replacements = {
    'JSONObject.quote(target.name)':JSON.stringify(values.mode||'SAVED'),
    'JSONObject.quote(p?.anchor ?: "")':JSON.stringify(values.anchor||''),
    'p?.offset ?: 0.0':values.offset||0,'p?.y ?: 0.0':values.y||0,
    'p?.x ?: 0.0':0,'p?.fraction ?: 0.0':values.fraction||0,
    'allowFallback':String(!!values.fallback)
  };
  return s.replace(/\$\{([^}]+)\}/g,(_,k)=>{
    assert.ok(Object.hasOwn(replacements,k),k);return replacements[k];
  });
}
function element(parent=null,opts={}) {
  const e={parentElement:parent,clientHeight:500,clientWidth:300,scrollHeight:500,
    scrollTop:0,scrollLeft:0,overflowY:'visible',...opts};
  e.contains=n=>{for(let p=n;p;p=p.parentElement)if(p===e)return true;return false;};
  e.getAttribute=k=>k==='data-message-id'?e.id||null:null;
  e.getBoundingClientRect=()=>({top:0,bottom:500});
  return e;
}
const root=element(null);
const main=element(root);
const sc=element(main,{overflowY:'auto',scrollHeight:2500,scrollTop:700});
const code=element(sc,{overflowY:'auto',scrollHeight:900,scrollTop:10});
function message(parent,id,y) {
  const n=element(parent,{id});
  n.getBoundingClientRect=()=>({top:y-sc.scrollTop,bottom:y-sc.scrollTop+250});
  return n;
}
const first=message(sc,'a',0), middle=message(sc,'b',800), last=message(code,'c',1800);
let messages=[first,middle,last];
let composer={value:'',querySelector:()=>null,isContentEditable:false,textContent:''};
let busy=false;
main.querySelectorAll=selector=>selector==='[data-message-id]'?messages:[];
const document={scrollingElement:root,documentElement:root,readyState:'complete',
  querySelector:s=>s.startsWith('main')?main:s.startsWith('#prompt')?composer:busy?{}:null};
const context={document,location:{protocol:'https:',hostname:'chatgpt.com',pathname:'/c/fixture'},
  getComputedStyle:e=>({overflowY:e.overflowY})};
function execute(index,values){return vm.runInNewContext(script(index,values),context);}
let capture=execute(1);
assert.equal(capture.anchor,'b');assert.equal(capture.y,700);assert.equal(capture.work,'IDLE');
assert.equal(code.scrollTop,10);
composer.value='private fixture';assert.equal(execute(1).work,'ACTIVE');
composer.value='';busy=true;assert.equal(execute(1).work,'ACTIVE');busy=false;
// A ProseMirror-style empty paragraph with a trailing BR is not a draft.
composer={isContentEditable:true,textContent:'',querySelector:selector=>selector.includes('p:not(:empty)')?{}:null};
assert.equal(execute(1).work,'IDLE');
composer.textContent='draft';assert.equal(execute(1).work,'ACTIVE');
composer.textContent='';
composer.closest=()=>({querySelector:()=>({})});
assert.equal(execute(1).work,'ACTIVE');
composer=null;assert.equal(execute(1).work,'UNKNOWN');
sc.scrollTop=0;
let result=execute(2,{anchor:'b',offset:100});
assert.equal(result.ok,true);assert.equal(result.actual,700);assert.equal(result.exact,true);
let clamped=execute(2,{anchor:'a',offset:100});
assert.equal(clamped.ok,true);assert.equal(clamped.actual,0);assert.equal(clamped.exact,false);
assert.equal(execute(2,{mode:'BOTTOM'}).actual,2000);
assert.equal(execute(2,{mode:'TOP'}).actual,0);
messages=[first];
assert.equal(execute(2,{anchor:'b',offset:100}),false);
messages=[first,middle,last];
assert.equal(execute(2,{anchor:'b',offset:100}).actual,700);
let fallback=execute(2,{anchor:'missing',y:400,fallback:true});
assert.equal(fallback.actual,400);assert.equal(fallback.exact,false);
// Turn indexes are not stable message IDs; do not persist them as anchors.
middle.getAttribute=k=>k==='data-testid'?'conversation-turn-2':null;
sc.scrollTop=700;
messages=[middle];
assert.equal(execute(1).anchor,null);
context.location.pathname='/c/another';
assert.equal(execute(1),null);
console.log('PositionManager synthetic DOM fixtures passed');
