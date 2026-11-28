// Run the exact Kotlin-generated inspection script against synthetic DOM nodes.
const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const source=fs.readFileSync('app/src/main/kotlin/com/adrianrb/webgptcustom/FilterScript.kt','utf8');
const scripts=[...source.matchAll(/"""\s*([\s\S]*?)\s*"""\.trimIndent\(\)/g)].map(m=>m[1]);
assert.equal(scripts.length,2);
const inspect=scripts[0].replace('${JSONArray(policy.words)}','["tcg","forge"]').replace('${JSONObject.quote(prefix ?: "")}','"tcg"');
const attr=()=>({attrs:{},setAttribute(k,v){this.attrs[k]=v},removeAttribute(k){delete this.attrs[k]},getAttribute(k){return this.attrs[k]??null}});
const nav={};
const link=(id,title,isNav=true)=>Object.assign(attr(),{href:'https://chatgpt.com/c/'+id,label:title,closest(s){return s.startsWith('nav,')&&isNav?nav:null},querySelector(){return this.label===null?null:{textContent:this.label}}});
const allowed=link('a','TCG - Scanner'),denied=link('b','Personal'),unknown=link('c',null),wrong=link('d','TCGtesting'),body=link('e','TCG - excerpt',false);
let links=[allowed,denied,unknown,wrong,body],headers=[],style=null,hasMessages=true;
let hasComposer=true;
const main={querySelector(s){return s.includes('prompt-textarea')?(hasComposer?{}:null):(hasMessages?{}:null)}};
const root=attr();
const document={
 title:'TCG - Scanner',readyState:'complete',documentElement:root,
 getElementById(){return style},createElement(){return {textContent:''}},
 head:{appendChild(e){style=e}},addEventListener(){},
 querySelector(s){return s.startsWith('main')?main:null},
 querySelectorAll(s){if(s==='a[href]')return links;if(s.startsWith('header '))return headers;return []}
};
const location={href:allowed.href,hostname:'chatgpt.com',pathname:'/c/a',origin:'https://chatgpt.com'};
const context={document,location,window:{},URL,MutationObserver:class{constructor(fn){this.fn=fn}observe(){}disconnect(){}}};
function run(){return vm.runInNewContext(inspect,context)}
let result=run();
assert.equal(result.title,'TCG - Scanner');
assert.equal(allowed.attrs['data-wg-prefix-allowed'],'1');
for(const x of [denied,unknown,wrong,body])assert.equal(x.attrs['data-wg-prefix-allowed'],undefined);
assert.equal(root.attrs['data-wg-main-blocked'],undefined);
allowed.label='Personal';document.title='Personal';
result=run();assert.equal(result.title,'Personal');assert.equal(root.attrs['data-wg-main-blocked'],'1');
allowed.label='TCG - Scanner';document.title='Other title';result=run();assert.equal(result.title,'');
links=[];headers=[{textContent:'Forge - Engine'}];document.title='Forge - Engine';
result=run();assert.equal(result.title,'Forge - Engine');assert.equal(root.attrs['data-wg-main-blocked'],undefined);
headers=[];location.href='https://chatgpt.com/';location.pathname='/';hasMessages=false;
assert.equal(run().home,true);
hasComposer=false;assert.equal(run().home,false);hasComposer=true;
location.search='?q=other';assert.equal(run().home,false);location.search='';
hasMessages=true;assert.equal(run().home,false);assert.equal(root.attrs['data-wg-main-blocked'],'1');
location.href='https://chatgpt.com/g/project';location.pathname='/g/project';
assert.equal(run().route,'');assert.equal(root.attrs['data-wg-main-blocked'],'1');
console.log('Conversation filter synthetic DOM fixtures passed');
