// Test the actual carousel handlers independently of browser rendering.
import {readFileSync} from 'node:fs';
const html=readFileSync(new URL('../docs/preview/index.html',import.meta.url),'utf8');
const js=html.match(/<script>([\s\S]*?)<\/script>/)[1];
const part=js.slice(js.indexOf('function pageSwipeIndex('),js.indexOf("window.addEventListener('pagehide',flushPageSave)"));
const harness=`
let pageGesture=null,pageScrolling=false,pageWheelAt=-Infinity,view='dash',editing=false,cleanPreview=false,detailMode=null,scrollTimer=null,now=0;
const cfg={pages:Array.from({length:5},(_,i)=>({id:String(i)})),active:'0'},listeners={};
const pages={clientWidth:300,scrollLeft:0,hidden:false,getBoundingClientRect:()=>({width:300}),scrollTo({left}){this.scrollLeft=left},setPointerCapture(){},addEventListener(k,f){listeners[k]=f}};
const $=()=>pages,performance={now:()=>now},clearHold=()=>{};
function scrollToActive(){pageGesture=null;pageScrolling=false;pages.scrollLeft=cfg.pages.findIndex(p=>p.id===cfg.active)*300}
function setActive(id){cfg.active=id;scrollToActive()}
function resetPageScroll(){pageGesture=null}
function finishPageScroll(){}
function syncVisibleDashboard(){}
`;
const n=new Function(harness+part+`
let n=0;function check(v,label){if(!v)throw Error(label);n++}
function event(id,x,y,extra={}){return {pointerId:id,clientX:x,clientY:y,isPrimary:true,button:0,preventDefault(){this.prevented=true},...extra}}
function start(i){cfg.active=cfg.pages[i].id;pages.scrollLeft=i*300;pageGesture=null;beginPageGesture(event(1,270,100))}
start(0);movePageGesture(event(1,-550,104));check(pages.scrollLeft===300,'long swipe clamped to adjacent dashboard');endPageGesture(event(1,-550,104));check(cfg.active==='1','long swipe advances one');
start(2);movePageGesture(event(1,990,100));check(pages.scrollLeft===300,'reverse drag bounded');endPageGesture(event(1,990,100));check(cfg.active==='1','reverse swipe only one');
start(1);movePageGesture(event(1,260,101));endPageGesture(event(1,260,101));check(cfg.active==='1','tiny drag stays');
start(1);movePageGesture(event(1,250,250));endPageGesture(event(1,250,250));check(cfg.active==='1','vertical stays');
start(2);movePageGesture(event(1,0,100));endPageGesture(event(1,0,100),true);check(cfg.active==='2'&&pages.scrollLeft===600,'cancel restores');
start(4);movePageGesture(event(1,-800,100));endPageGesture(event(1,-800,100));check(cfg.active==='4'&&pages.scrollLeft===1200,'last edge');
start(0);movePageGesture(event(2,-800,100));endPageGesture(event(2,-800,100));check(cfg.active==='0'&&pageGesture.id===1,'other finger ignored');endPageGesture(event(1,270,100));
editing=true;start(0);check(pageGesture===null,'editing does not capture drag');editing=false;
start(1);endPageGesture(event(1,270,100));now=1000;listeners.wheel(event(1,0,0,{deltaX:800,deltaY:0}));check(cfg.active==='2','wheel single adjacent');now=1100;listeners.wheel(event(1,0,0,{deltaX:800,deltaY:0}));check(cfg.active==='2','wheel momentum ignored');now=1500;listeners.wheel(event(1,0,0,{deltaX:800,deltaY:0}));check(cfg.active==='3','next wheel gesture');
check(pageSwipeIndex(0,-200,300,5)===0&&pageSwipeIndex(4,200,300,5)===4,'boundaries');
return n;
`)();
console.log(n+' dashboard swipe assertions passed');
