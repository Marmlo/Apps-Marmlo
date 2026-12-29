// Run from the repository root: node tools/test-obd-studio.mjs
import {readFileSync} from 'node:fs';
const html=readFileSync(new URL('../docs/preview/index.html',import.meta.url),'utf8');
const js=html.match(/<script>([\s\S]*?)<\/script>/)[1];
new Function(js);
const extract=(a,b)=>{const i=js.indexOf(a),j=js.indexOf(b,i);if(i<0||j<0)throw Error(a);return js.slice(i,j)};
const harness=`
let nativeObdFrame={mode:'demo'},projectionMode=false,projectionFull=false,projectionIdentity='',activeSaveId='personal',cfg={vehicleId:'car1',trips:[],car:{powertrain:'ice'}},liveTrip=null,activeObdTrip=null,statsSource='obd';
${extract("const defs=","let saveStoreBlocked=")}
${extract("function longitudinalG(","function sample()")}
${extract("function realMode()","function obdBridge()")}
${extract("function mergeObdTrips(","function importObdTrips(")}
${extract("function withCurrentTrip(","function currentBounds()")}
let count=0;function assert(v,msg){if(!v)throw Error(msg);count++}
const now=1700000000000,frame={mode:'real',state:'connected',identity:'personal:car1',timestamp:now,values:{speed:0,rpm:800,evSoc:null,boost:0,unknown:123,oil:'90'}};
assert(obdFrameUsable(frame,'personal:car1',now),'valid live frame');
let values=obdValues(frame,'personal:car1',now);
assert(values.speed===0&&values.rpm===800&&values.boost===0,'valid zero and numeric values');
assert(values.evSoc===null&&values.oil===null&&values.fuelLevel===null&&!('unknown' in values),'no invented or unsupported readings');
for(const f of [{...frame,state:'idle'},{...frame,state:'error'},{...frame,mode:'demo'},{...frame,timestamp:now-5001},{...frame,timestamp:now+2000},{...frame,identity:'other:car1'},{...frame,values:{}},null])assert(Object.values(obdValues(f,'personal:car1',now)).every(v=>v===null),'invalid, stale or wrong vehicle blanks everything');
assert(values.milStatus===null&&values.dtcCount===null,'missing PID01 is not OFF or zero');
const carBefore=cfg.car;
cfg.car={...carBefore,name:'Nissan Qashqai'};
const pedalFrame=(pid,raw)=>({...frame,acceleratorPid:pid,values:{...frame.values,accelerator:raw,acceleratorD:raw}});
for(const pid of ['49','4A']){
 for(const [raw,expected] of [[38*100/255,0],[136*100/255,50],[234*100/255,100]]){
  const v=obdValues(pedalFrame(pid,raw),'personal:car1',now);
  assert(Math.abs(v.accelerator-expected)<1e-8&&v.acceleratorD===raw,'provisional pedal scale and raw preservation '+pid);
 }
}
assert(obdValues(pedalFrame('5A',15),'personal:car1',now).accelerator===15,'relative pedal never rescaled');
assert(obdValues(pedalFrame('49',null),'personal:car1',now).accelerator===null,'missing pedal remains missing');
cfg.car={...carBefore,name:'Other car'};
assert(obdValues(pedalFrame('49',15),'personal:car1',now).accelerator===15,'no cross-car calibration');
cfg.car={...carBefore,pedalMin:'20',pedalMax:'80'};
assert(obdValues(pedalFrame('49',50),'personal:car1',now).accelerator===50,'manual per vehicle calibration');
cfg.car=carBefore;

for(const [mil,dtc] of [[0,0],[1,3]]){const f={...frame,values:{...frame.values,milStatus:mil,dtcCount:dtc}};const v=obdValues(f,'personal:car1',now);assert(v.milStatus===mil&&v.dtcCount===dtc,'actual PID01 reading preserved');assert(obdValues(f,'personal:car1',now+6000).milStatus===null,'PID01 blanks when stale')}
const a=normalize(fresh()),b=normalize(fresh());a.vehicleId='car1';b.vehicleId='car2';a.garage=[{vehicleId:'garage',car:b.car,pages:b.pages,format:b.format,active:b.active,trips:[]}];
const slots=[{id:'personal',data:a},{id:'other',data:b}],base={id:'trip-1',start:now,end:now+1000,seconds:1,observedSeconds:1,distance:.02,source:'obd',powertrain:'mhev'};
const items=[{identity:'personal:car1',trip:base},{identity:'personal:garage',trip:{...base,id:'trip-2'}},{identity:'other:car2',trip:{...base,id:'trip-3'}},{identity:'missing:car',trip:{...base,id:'trip-4'}},{identity:'personal:car1',trip:{...base,id:'fake',source:'simulation'}}];
const plan=mergeObdTrips(items,slots);assert(plan.staged.length===3&&plan.ack.length===3&&plan.unmatched===2,'correct destination and orphan preservation');
assert(a.trips.length===0,'staging does not change saves before commit');
for(const g of plan.staged)g.target.trips=cleanTrips(g.next);
assert(a.trips[0].id==='trip-1'&&a.garage[0].trips[0].id==='trip-2'&&b.trips[0].id==='trip-3','original save and vehicle attribution');
assert(mergeObdTrips(items,slots).staged.length===0,'idempotent import');
assert(cleanTrip({...base,fixture:true}).source==='simulation','fixture cannot become OBD');
const route=[[now,38.7,-9.2,15],[now+200,38.71,-9.21,100],[now+200,38.72,-9.22,10],[now+400,91,0,10],[now+500,38.71,-9.2,151],[now+600,38.72,-9.22,20]];
const realTrip=cleanTrip({...base,routePoints:route});
assert(realTrip.routePoints.length===3&&realTrip.routePoints[2][0]===now+600,'route keeps real ordered valid fixes');
assert(cleanTrip({...base,fixture:true,routePoints:route}).routePoints.length===0,'no route in simulations');
assert(cleanTrip(realTrip).routePoints.length===3,'route survives round-trip normalization');

const many=Array.from({length:140},(_,i)=>({...base,id:'real'+i,start:now+i,end:now+1000+i})).concat(Array.from({length:140},(_,i)=>({...base,id:'demo'+i,source:'simulation',start:now+i,end:now+1000+i})));
const cleaned=cleanTrips(many);assert(cleaned.filter(t=>t.source==='obd').length===140&&cleaned.filter(t=>t.source==='simulation').length===120,'real history not silently truncated');
cfg.trips=[cleanTrip(base),cleanTrip({...base,id:'demo',source:'simulation'})];assert(allStatTrips().length===1&&allStatTrips()[0].source==='obd','real stats exclude demo');
statsSource='simulation';assert(allStatTrips().length===1&&allStatTrips()[0].source==='simulation','demo stats exclude real');
return count;

`;
console.log(new Function(harness)()+" real OBD Studio assertions passed");
