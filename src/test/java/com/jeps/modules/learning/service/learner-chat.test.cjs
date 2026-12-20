const {test}=require("node:test");
const assert=require("node:assert/strict");
const vm=require("node:vm");
const fs=require("node:fs");

class Element {
  children=[];
  events={};
  style={};
  dataset={};
  classList={add(){},remove(){},toggle(){}};
  value='';
  constructor(tag){ this.tag=tag; }
  append(...items){ this.children.push(...items); }
  appendChild(item){ this.append(item); }
  replaceChildren(){ this.children=[]; }
  addEventListener(name,fn){ this.events[name]=fn; }
  setAttribute(){}
  focus(){}
  scrollTo(){}
  remove(){}
  get textContent(){ return this.children.map(x=>x.textContent ?? x).join(''); }
  set textContent(text){ this.children=[text]; }
}

async function widget(reply) {
  const elements={};
  const get=key=>elements[key]??=new Element(key);
  get('root').querySelector=get;
  get('form').querySelector=get;
  const document={
    getElementById:()=>get('root'),
    createElement:tag=>new Element(tag),
    createTextNode:text=>text,
    addEventListener:(name,fn)=>{if(name==='DOMContentLoaded')fn();}
  };
  let quota={remainingMessages:9,remainingTokens:7990};
  const json=data=>{
    if (data.quota) quota=data.quota;
    return {ok:true,headers:{get:()=>'application/json'},json:async()=>data};
  };
  const fetch=async(url,options)=>options.method==='POST'?reply(json,quota):json({chats:[],messages:[],quota});
  vm.runInNewContext(fs.readFileSync('src/main/resources/static/js/jlpt-chat.js','utf8'),
    {document,fetch,Option:Element});
  await new Promise(resolve=>setImmediate(resolve));
  get('textarea').value='猫';
  const sent=get('form').events.submit({preventDefault(){}});
  return {get,sent,resetDay:()=>{quota={remainingMessages:10,remainingTokens:8000};},messages:get('.jlpt-chat-messages')};
}

test('formats Japanese study text without creating HTML or links',async()=>{
  const answer='### 猫**です**\n*nghiêng*\n1. Một\n  - Hai\n| A | B |\n|---|---|\n| 猫 | 犬 |\n<script>alert(1)</script> /courses/1';
  const {sent,messages}=await widget((json,quota)=>json({answer,quota}));
  await sent;
  const last=messages.children.at(-1);
  assert.doesNotMatch(last.textContent,/[#*|]/);
  assert.match(last.textContent,/猫です/);
  assert.match(last.textContent,/1\. Một/);
  assert.match(last.textContent,/<script>alert\(1\)<\/script> \/courses\/1/);
  assert.ok(last.children.some(x=>x.tag==='em'));
  assert.ok(last.children.some(x=>x.tag==='strong'));
});

test('restores question and enables retry on AI failure',async()=>{
  const {sent,get}=await widget(json=>({...json({error:'Bận'}),ok:false,status:503}));
  await sent;
  assert.equal(get('textarea').value,'猫');
  assert.equal(get('button').disabled,false);
});

test('new chat stays empty when an old request resolves',async()=>{
  const {sent,get,messages}=await widget((json,quota)=>json({answer:'Old reply',chatId:4,quota}));
  get('.jlpt-chat-new').events.click();
  await sent;
  assert.doesNotMatch(messages.textContent,/Old reply/);
  assert.equal(get('.jlpt-chat-history').value,'');
});

test('expired login keeps draft and explains login redirect',async()=>{
  const {sent,get,messages}=await widget(()=>({ok:true,redirected:true,headers:{get:()=>'text/html'}}));
  await sent;
  assert.match(messages.textContent,/đăng nhập/);
  assert.equal(get('textarea').value,'猫');
});

test('zero tokens disables both controls',async()=>{
  const {sent,get}=await widget(json=>json({answer:'猫',quota:{remainingMessages:1,remainingTokens:0}}));
  await sent;
  assert.equal(get('textarea').disabled,true);
  assert.equal(get('button').disabled,true);
});

test('switching history ignores old answer and duplicate submit',async()=>{
  let calls=0;
  const {get,sent,messages}=await widget((json,quota)=>{
    calls++;
    return json({answer:'Old reply',chatId:4,quota});
  });
  get('textarea').value='犬';
  const duplicate=get('form').events.submit({preventDefault(){}});
  const history=get('.jlpt-chat-history');
  history.value=7;
  await history.events.change();
  await Promise.all([sent,duplicate]);
  assert.equal(calls,1);
  assert.doesNotMatch(messages.textContent,/Old reply/);
  assert.equal(history.value,7);
});

test('reopening after daily reset refreshes exhausted quota',async()=>{
  const {get,sent,resetDay}=await widget((json,quota)=>json({answer:'猫',quota:{...quota,remainingMessages:0}}));
  await sent;
  resetDay();
  get('.jlpt-chat-panel').hidden=true;
  get('.jlpt-chat-toggle').events.click();
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(get('textarea').disabled,false);
});
