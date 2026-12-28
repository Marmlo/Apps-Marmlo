// Regression tests for responsive icon-only navigation, version placement and accessible labels.
import {readFileSync} from 'node:fs';
const html=readFileSync(new URL('../docs/preview/index.html',import.meta.url),'utf8');
const js=html.match(/<script>([\s\S]*?)<\/script>/)[1];
const extract=(a,b)=>{const i=js.indexOf(a),j=js.indexOf(b,i);if(i<0||j<0)throw Error(a);return js.slice(i,j)};
const harness=`
let count=0;function check(ok,label){if(!ok)throw Error(label);count++}
function el(tag,cls){return {tag,cls,attrs:{},setAttribute(k,v){this.attrs[k]=v},replaceChildren(...nodes){this.children=nodes}}}
const labels={"dash":"Dashboards","mycar":"My Car","stats":"Statistics","settings":"Settings"},routeLabels=labels;
`;
const cases=`
const paths=new Set();
for(const [route,label] of Object.entries(labels)){
 const button=el('button');decorateRouteButton(button,route);
 check(button.attrs['aria-label']===label,route+' accessible label');
 check(button.title===label,route+' descriptive tooltip');
 check(button.children.length===1&&button.children[0].cls==='nav-glyph',route+' icon only');
 const icon=button.children[0].innerHTML;
 check(icon.includes('aria-hidden="true"')&&icon.includes('viewBox="0 0 24 24"')&&icon.includes('<path'),route+' vector icon');
 paths.add(icon);
}
check(paths.size===4,'distinct icons');
for(const [w,h,s] of [[1200,480,1],[960,540,1],[800,480,.82],[600,280,.58],[480,240,1],[380,220,1],[320,180,1],[240,440,1],[320,180,.3],[600,110,1]]){
 const m=navigationMetrics(w,h,s);
 check(m.square*s>=48-1e-8,'physical minimum target '+w+'x'+h);
 check(m.square<=m.rail-12,'square fits rail '+w+'x'+h);
 check(m.rail*s>=68-1e-8,'version has space in scaled rail '+w+'x'+h);
 check(m.versionHeight*s>=22-1e-8&&m.versionFont*s>=11-1e-8,'version remains legible '+w+'x'+h);
 const total=m.versionHeight+8+4*m.square+3*m.gap;
 if(m.versionHeight+8+4*m.touch+3*m.gap<=h/s)check(total<=h/s+1e-8,'all buttons fit available height '+w+'x'+h);
 else check(m.square===m.touch,'short rail scrolls instead of shrinking touch targets '+w+'x'+h);
}
return count;
`;
const count=new Function(harness+extract('const revlineVersion=','for(const id of [\'carVersion\',\'mobileVersion\'])')+extract('function navigationMetrics(','function fitNavigation(')+cases)();
if(!html.includes('id="carVersion"')||!html.includes('id="mobileVersion"')||!html.includes('aria-label="Navegação do automóvel"'))throw Error('version and car nav markers');
if(!html.includes('#carStage.side-nav:not(.detail-mode) .car-bottom,#carStage.side-nav.layout-mode #editBar{padding-top:calc(var(--version-height'))throw Error('version does not reserve rail space');
console.log((count+2)+' responsive navigation assertions passed (logic/markup)');
