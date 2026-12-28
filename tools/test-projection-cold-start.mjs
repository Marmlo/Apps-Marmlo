// Run from the repository root: node tools/test-projection-cold-start.mjs
import {readFileSync} from 'node:fs';
const html=readFileSync(new URL('../docs/preview/index.html',import.meta.url),'utf8');
const js=html.match(/<script>([\s\S]*?)<\/script>/)[1];
const a=js.indexOf("let projectionViewportKey="),b=js.indexOf("initMobileEditor();",a);
if(a<0||b<0)throw Error('Missing projection viewport logic');
const count=new Function(`
let projectionMode=true,cfg={format:'standard'},v={clientWidth:0,clientHeight:0};let paints=0,draws=0,fits=0,scrolls=0;
let garageEditing=false,editing=false,view='dash';const stage={setAttribute(){},inert:false},panel={hidden:true,querySelectorAll:()=>[]},note={};const document={body:{dataset:{},classList:{toggle(){}}},querySelector:()=>null};const stopGarageViewer=()=>{},closeGarageDetails=()=>{},setText=(n,t)=>n.textContent=t;
const $=id=>id==='carStage'?stage:id==='projectionCompactPanel'?panel:id==='projectionCompactNote'?note:v,projectionFormat=()=>v.clientWidth/v.clientHeight>=2.05?'wide':'standard',drawDash=()=>draws++,fitCar=()=>fits++,scrollToActive=()=>scrolls++,readings=()=>paints++;
`+js.slice(a,b)+`
let n=0;const check=(x,m)=>{if(!x)throw Error(m);n++};
check(projectionViewportSize()==='','zero dimensions not ready');resizeProjection();check(fits===0&&draws===0,'no zero-viewport rendering');
v.clientWidth=960;v.clientHeight=540;resizeProjection();check(projectionViewportKey==='960x540'&&paints===1&&fits===1&&scrolls===1,'first measurable viewport refits and repaints');
v.clientWidth=800;resizeProjection();check(projectionViewportKey==='800x540'&&paints===2,'same format with different dimensions refits');
v.clientWidth=1200;v.clientHeight=480;resizeProjection();check(cfg.format==='wide'&&draws===1,'wide viewport redraw');
v.clientWidth=400;resizeProjection();check(projectionPane==='third'&&stage.inert&&!panel.hidden,'third-sized host shows only compact pane');
v.clientWidth=800;resizeProjection();check(projectionPane==='two-thirds'&&!stage.inert&&panel.hidden,'two-thirds restores full interface');
v.clientWidth=1200;resizeProjection();check(projectionPane==='full'&&!stage.inert&&panel.hidden,'full restores view');
check(projectionPaneKind(360,480)==='third','cold narrow viewport');check(projectionPaneKind(640,480)==='two-thirds','cold middle viewport');check(projectionPaneKind(1280,480)==='full','cold full viewport');
check(projectionPaneKind(600,400,1800)==='third','one third on ultrawide host');check(projectionPaneKind(480,600,720)==='two-thirds','measured ratio takes priority on narrow host');
const before=draws;projectionMode=false;v.clientWidth=960;resizeProjection();check(cfg.format==='wide'&&draws===before,'nonprojection unaffected');return n`)();
console.log(count+" cold-start viewport assertions passed (logic only)");
