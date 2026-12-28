import {readFileSync} from 'node:fs';
import {inspectGlb} from '../docs/preview/garage-viewer.bundle.js';
const html=readFileSync(new URL('../docs/preview/index.html',import.meta.url),'utf8');
const js=html.match(/<script>([\s\S]*?)<\/script>/)[1];new Function(js);
const extract=(a,b)=>{const i=js.indexOf(a),j=js.indexOf(b,i);if(i<0||j<0)throw Error(a);return js.slice(i,j)};
let n=0;const check=(x,msg)=>{if(!x)throw Error(msg);n++};
function fixture(json){
 const str=JSON.stringify(json),length=Math.ceil(str.length/4)*4,b=new ArrayBuffer(20+length),d=new DataView(b);d.setUint32(0,0x46546c67,true);d.setUint32(4,2,true);d.setUint32(8,b.byteLength,true);d.setUint32(12,length,true);d.setUint32(16,0x4e4f534a,true);const bytes=new Uint8Array(b,20);bytes.fill(32);bytes.set(new TextEncoder().encode(str));return b
}
check(inspectGlb(fixture({asset:{version:'2.0'},buffers:[{byteLength:0}]})).asset.version==='2.0','embedded GLB accepted');
for(const f of [new ArrayBuffer(4), fixture({asset:{version:'1.0'}}),fixture({asset:{version:'2.0'},images:[{uri:'https://example.com/image.jpg'}]}),fixture({asset:{version:'2.0'},buffers:[{uri:'../../secrets'}]}),fixture({asset:{version:'2.0'},extensionsRequired:['KHR_draco_mesh_compression']})]){
 let rejected=false;try{inspectGlb(f)}catch(e){rejected=true}check(rejected,'invalid or externally linked GLB refused')
}
const code=[
 extract('const defs=','let saveStoreBlocked='),
 extract('function projectionConfig(','function publishProjection('),
 extract('function editClone(','function projectionStatus('),
 `const id='a'.repeat(32),pose={theta:.9,phi:1.24,zoom:.8,target:[.25,0,-.15]},model={id,name:'Car.glb',size:1024,yaw:90,pose};const c=normalize(fresh());c.car={...c.car,model3d:model,mediaMode:'3d'};
 let count=0;const ok=(v,m)=>{if(!v)throw Error(m);count++};
 const restored=normalize(JSON.parse(JSON.stringify(c)));ok(restored.car.model3d.id===id&&restored.car.mediaMode==='3d'&&restored.car.model3d.yaw===90,'persist metadata not bytes');
 ok(editEqual(restored.car.model3d.pose,pose),'view pose survives normalization and backup');
 ok(cleanGaragePose({...pose,zoom:9})===null&&cleanGaragePose({...pose,target:[9,0,0]})===null,'unbounded view rejected');
 const base=projectionEditState(c),changed=editClone(base);changed.garageView.pose.zoom=1.3;
 const patch=buildProjectionChanges(base,changed,true);ok(patch.length===1&&patch[0].field==='garageView','parked edit syncs camera only');
 ok(buildProjectionChanges(base,changed,false).length===0,'normal projection cannot change model view');
 ok(editEqual(applyProjectionChanges(base,patch),changed),'valid camera patch applied');
 ok(applyProjectionChanges(base,[{...patch[0],after:{...patch[0].after,id:'b'.repeat(32)}}])===null,'cannot replace model via projection patch');
 ok(applyProjectionChanges(base,[{...patch[0],after:{...patch[0].after,pose:{...pose,phi:4}}}])===null,'malformed camera patch rejected');
 ok(applyGarageView(c.car,changed.garageView).model3d.size===1024&&applyGarageView(c.car,changed.garageView).model3d.pose.zoom===1.3,'pose only changes model metadata');
 for(const bad of [{...model,id:'../../example'},{...model,size:104857601},{...model,size:0}])ok(cleanModelRef(bad)===null,'unsafe model invalid');
 ok(cleanModelRef({...model,yaw:500}).yaw===0,'sanitize rotation');
 ok(projectionConfig(c,false).car.model3d.id===id&&projectionConfig(c,false).car.mediaMode==='3d','normal projection gets read-only local model reference');
 ok(!('photo' in projectionConfig(c,false).car)&&!('trips' in projectionConfig(c,false)),'normal projection still excludes photos and raw history');
 ok(projectionConfig(c,true).car.model3d.id===id,'full stationary profile receives model reference');
 ok(normalize(fresh()).car.mediaMode==='photo','legacy photo mode preserved');
 return count;`
];
n+=new Function(code.join('\n'))();
for(const id of ['garageStage','garageCanvas','garageOrbitControls','chooseModel','removeModel','garagePicker','garagePhotoTab','garageModelTab','garageSource','carSpecs','carDetails'])check(html.includes('id="'+id+'"'),'garage UI '+id);
check(js.includes("if(next!=='mycar'){stopGarageViewer()"),'3D resources released when leaving view');
check(html.includes('id="garageEditToggle"')&&js.includes('garageViewer?.setEditing(active)'),'explicit edit lock');
check(html.includes('grid-area:garage')&&html.includes('body:not(.car-expanded)[data-view=mycar]{height:100dvh;min-height:0;overflow:hidden'),'single screen no page scrolling');
console.log(n+' garage GLB and metadata assertions passed');
