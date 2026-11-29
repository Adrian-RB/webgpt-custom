const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const source=fs.readFileSync('app/src/main/kotlin/com/adrianrb/webgptcustom/TraceProbeScript.kt','utf8');
const script=source.match(/val inspect = """([\s\S]*?)"""\.trimIndent\(\)/)[1];
const secret='PRIVATE_TEST_TOKEN';
const anchors=[{href:'https://chatgpt.com/g/g-p-'+secret+'/project'},{href:'https://chatgpt.com/c/'+secret},{href:'https://example.com/'+secret}];
for(const a of anchors){Object.defineProperty(a,'textContent',{get(){throw new Error('text must not be read')}});}
const main={getClientRects:()=>[{}]};
const document={
  readyState:'complete',body:{clientWidth:400,clientHeight:700},
  querySelectorAll(s){return s==='a[href]'?anchors:[];},
  querySelector(s){return s==='main,[role="main"]'?main:null;}
};
const location=new URL('https://chatgpt.com/');
const context={document,location,URL,window:{innerWidth:400,innerHeight:700},
getComputedStyle:()=>({display:'block',visibility:'visible'}),
performance:{getEntriesByType:t=>t==='resource'?[{name:secret,initiatorType:'fetch',duration:2500,transferSize:0}]:[{domContentLoadedEventEnd:120,loadEventEnd:240}]}};
const result=vm.runInNewContext(script,context);
assert.equal(result.error,undefined);
assert.equal(result.projectRootLinks,1);
assert.equal(result.plainChatLinks,1);
assert.equal(result.unknownLinks,1);
assert.equal(result.resourceFetch,1);
assert.equal(result.resourceSlow,1);
assert.equal(result.mainVisible,1);
assert.ok(Object.values(result).every(Number.isFinite));
assert.ok(!JSON.stringify(result).includes(secret));
console.log('Read-only structural trace and privacy fixture passed');
