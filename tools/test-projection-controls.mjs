// Run from the repository root: node tools/test-projection-controls.mjs
// Isolated control logic; does not execute Android or Chromium rendering.
import {readFileSync} from 'node:fs';
const html=readFileSync(new URL('../docs/preview/index.html',import.meta.url),'utf8');
const js=html.match(/<script>([\s\S]*?)<\/script>/)[1];
new Function(js);
const start=js.indexOf('function projectionChoices('),end=js.indexOf('function move(',start);
if(start<0||end<0)throw Error('Missing projection controls');
const source=js.slice(start,end);
const harness=`
let projectionFull=true,projectionHistory=false,projectionHostUnrestricted=false,projectionMode=false,dialogResult=null,modalCalls=0,events=[];
class FakeNode{
 constructor(tag){this.tagName=tag.toUpperCase();this.attributes={};this.style={};this.children=[];this.parentNode={};this.isConnected=true;this.classList={add:()=>{}}}
 append(...nodes){this.children.push(...nodes)}
 after(n){this.proxy=n}
 setAttribute(k,v){this.attributes[k]=v}
 getAttribute(k){return this.attributes[k]||null}
 dispatchEvent(e){events.push(e.type);if(e.type==='change')this.onchange?.()}
}
class HTMLSelectElement extends FakeNode{
 constructor(options,value){super('select');this.options=options.map(([value,textContent,disabled=false])=>({value,textContent,disabled}));this._v=value;this._d=false}
 get value(){return this._v} set value(v){this._v=v}
 get disabled(){return this._d} set disabled(v){this._d=v}
 get selectedOptions(){return this.options.filter(o=>o.value===this._v)}
 get selectedIndex(){return this.options.findIndex(o=>o.value===this._v)} set selectedIndex(v){this._v=this.options[v]?.value||''}
}
class HTMLInputElement extends FakeNode{
 constructor(type,value){super('input');this.type=type;this._v=value;this._d=false;this.maxLength=-1}
 get value(){return this._v} set value(v){this._v=v}
 get disabled(){return this._d} set disabled(v){this._d=v}
}
class MutationObserver{constructor(fn){this.fn=fn}observe(){}}
class Event{constructor(type){this.type=type}}
const document={querySelector:()=>null};
const el=(tag,cls,txt)=>{const n=new FakeNode(tag);n.textContent=txt;return n};
const btn=(label,fn)=>{const n=el('button','',label);n.onclick=fn;return n};
async function projectionModal(label,build){modalCalls++;const card=el('div');build(card,()=>{});return dialogResult}
function projectionText(){}
${source}
let tests=0;const assert=(x,msg)=>{if(!x)throw Error(msg);tests++};
const s=new HTMLSelectElement([['standard','Standard'],['wide','Wide'],['portrait','Portrait'],['bad','Disabled',true]],'standard');s.options[0].selected=true;s.setAttribute('aria-label','Screen size');projectionControl(s);
assert(s._projectionProxy===s.proxy,'proxy inserted');assert(s.proxy.children[0].textContent==='Standard','initial selection');assert(s.tabIndex===-1&&s.attributes['aria-hidden']==='true','native hidden from focus');
dialogResult='wide';await s.proxy.onclick();assert(s.value==='wide','selected wide');assert(events.join(',')==='input,change','change handler exactly once');assert(s.proxy.children[0].textContent==='Wide','proxy refreshed');
dialogResult='bad';await s.proxy.onclick();assert(s.value==='wide'&&events.length===2,'disabled option rejected');
dialogResult=null;await s.proxy.onclick();assert(s.value==='wide'&&events.length===2,'cancel unchanged');
s.value='portrait';assert(s.proxy.children[0].textContent==='Portrait','programmatic value updates proxy');
s.selectedIndex=0;assert(s.proxy.children[0].textContent==='Standard','index updates proxy');
s.disabled=true;const m=modalCalls;await s.proxy.onclick();assert(s.proxy.disabled&&modalCalls===m,'disabled control cannot open');
s.disabled=false;s.isConnected=false;await s.proxy.onclick();assert(modalCalls===m,'detached control cannot open');
const input=new HTMLInputElement('text','old');projectionControl(input);dialogResult='new';await input.proxy.onclick();assert(input.value==='new'&&input.proxy.children[0].textContent==='new','text commit');
for(const [type,start,end] of [['color','#000000','#ff0000'],['date','2026-12-01','2026-12-08']]){const i=new HTMLInputElement(type,start);projectionControl(i);dialogResult=end;await i.proxy.onclick();assert(i.value===end&&i.proxy.children[0].textContent===end,type+' commit')}
projectionFull=false;const phone=new HTMLSelectElement([['a','A']],'a');projectionControl(phone);assert(!phone._projectionProxy,'phone native control remains');
return tests;`;
const count=await new Function("return (async()=>{"+harness+"})()")();
console.log(count+" projection control assertions passed (logic only)");
