// Statistics: independent persisted chart preferences and comparisons against real history.
import { readFileSync } from 'node:fs';
const html=readFileSync(new URL('../docs/preview/index.html',import.meta.url),'utf8'),js=html.match(/<script>([\s\S]*?)<\/script>/)[1];
const extract=(a,b)=>{const i=js.indexOf(a),j=js.indexOf(b,i);if(i<0||j<0)throw Error(a);return js.slice(i,j)};
const tests=`
let n=0;function check(v,m){if(!v)throw Error(m);n++}
const eq=(a,b,m)=>check(JSON.stringify(a)===JSON.stringify(b),m);
const at=(s)=>+localDate(s),trip=(id,day,distance,source='obd')=>({id,start:at(day),end:at(day)+1000,distance,source});
const now=localDate('2026-12-29'),all=[trip('a','2026-11-08',100),trip('b','2026-11-11',20),trip('c','2026-12-03',40),trip('d','2026-12-22',60),trip('e','2026-12-28',60)];
const month=periodBounds('month','2026-12-29',null,null,all,now),ts=filterByBounds(all,month);
eq(distanceHistoryRank(ts[0],all),{rank:2,total:5},'rank against all history, tied distances share rank');
eq(distanceHistoryRank(all[0],all),{rank:1,total:5},'all-time record');
eq(distanceHistoryRank(null,all),null,'no rank for missing trip');
eq(distanceHistoryRank(trip('missing','2026-12-20',NaN),all),null,'no rank for invalid distance');
const dec=averageDistanceComparison(ts,all,'month',month);
check(dec.current===160/3&&dec.previous===60&&Math.abs(dec.percent+100/9)<1e-8,'compare current monthly trip mean with previous calendar month');
const jan=periodBounds('month','2027-01-01',null,null,[],now),prevJan=previousStatsBounds('month',jan);
eq([dateKey(prevJan.start),dateKey(prevJan.end)],['2026-12-01','2027-01-01'],'month crosses year');
for(const [period,anchor,from,to,expected] of [
 ['day','2026-12-29',null,null,['2026-12-28','2026-12-29']],
 ['week','2027-01-01',null,null,['2026-12-21','2026-12-28']],
 ['year','2026-12-29',null,null,['2025-01-01','2026-01-01']],
 ['custom','2026-03-30','2026-03-28','2026-03-30',['2026-03-25','2026-03-28']]
]){const b=previousStatsBounds(period,periodBounds(period,anchor,from,to,all,now));eq([dateKey(b.start),dateKey(b.end)],expected,period+' reference boundaries')}
const lifetime=averageDistanceComparison(all,all,'all',periodBounds('all',null,null,null,all,now));
check(lifetime.current===56&&lifetime.previous===55&&Math.abs(lifetime.percent-100/55)<1e-8,'all history compared to before latest trip');
check(lifetime.caption==='antes da última viagem','clear all-history baseline');
check(averageDistanceComparison([all[0]],[all[0]],'all',month).percent===null,'one trip has no comparison');
check(averageDistanceComparison([],all,'month',month).current===null,'empty current period');
const zero=trip('zero','2026-11-01',0),current=trip('current','2026-12-01',12);
const zeroComparison=averageDistanceComparison([current],[zero,current],'month',month);
check(zeroComparison.previous===0&&zeroComparison.delta===12&&zeroComparison.percent===null,'zero previous mean: absolute delta only, no infinite percentage');
const sourceScoped=withCurrentTrip([...all,trip('sim','2026-12-28',900,'simulation')],'obd',null);
check(sourceScoped.length===5&&distanceHistoryRank(ts[0],sourceScoped).rank===2,'real history excludes simulation');
eq(statChartChoices(),['distance','avgSpeed','fuelAvg'],'default ICE charts');
chooseStatChart(0,'trips');chooseStatChart(1,'maxSpeed');chooseStatChart(2,'duration');
eq(statChartChoices(),['trips','maxSpeed','duration'],'all three independent');
statsChartPoints=[2,3,4];chooseStatChart(1,'fuel');eq(statsChartPoints,[2,-1,4],'only edited chart resets cursor');
chooseStatChart(2,'not-real');eq(statChartChoices(),['trips','fuel','duration'],'invalid choice rejected');
statsChartPreferences.clear();eq(statChartChoices(),['trips','fuel','duration'],'choices persist through reload');
cfg.vehicleId='ev';cfg.car.powertrain='bev';eq(statChartChoices(),['distance','avgSpeed','energyAvg'],'EV defaults and isolation');
chooseStatChart(2,'energy');cfg.vehicleId='ice';cfg.car.powertrain='ice';eq(statChartChoices(),['trips','fuel','duration'],'return to previous vehicle');
cfg.car.powertrain='bev';eq(statChartChoices(),['trips','avgSpeed','duration'],'invalid stored fuel choice safely falls back');
activeSaveId='other';eq(statChartChoices(),['distance','avgSpeed','energyAvg'],'save isolation');
check(html.includes('controls.append(vehiclePicker(),statsHistorySourcePicker())'),'source next to vehicle');
check(html.includes('for(let i=0;i<3;i++)grid.append(trendPanel'),'always three independent panels');
check(html.includes("statsChartPoints[index]=i"),'per-chart scrubber state');
const sample={...trip('test','2026-12-28',35),powertrain:'ice',seconds:2093,fuel:2.2,fuelSeconds:2000,fuelDistance:35,maxSpeed:126,observedSeconds:2090,endReason:'protected'};
eq(statsResourceMetric(sample,cfg.car),['Combustível total','2.2 L','Consumo registado'],'fuel total replaces duplicate trip count');
eq(statsResourceMetric({...sample,fuel:0},cfg.car)[1],'0.0 L','observed zero fuel valid');
eq(statsResourceMetric({...sample,fuelSeconds:0},cfg.car)[1],'—','missing fuel stays missing');
eq(statsResourceMetric({powertrain:'bev',energyUsed:5.25},cfg.car),['Energia líquida','5.3 kWh','Energia registada'],'EV total energy');
eq(statsResourceMetric({powertrain:'bev',energyUsed:null},cfg.car)[1],'—','EV missing energy');
const hero=statsHero(sample,1,false);
check(find(hero,'stats-hero-summary').children.some(e=>e.text==='Tempo ligado'),'duration moves to top-right');
check(find(hero,'analytics-highlights').children.length===4,'four hero metrics remain');
check(flatten(hero).some(e=>e.text==='Combustível total')&&!flatten(hero).some(e=>e.text==='Viagens'),'no duplicate journey count tile');
const insight=statsInsights(ts,all,'month',month),tiles=insight.children;
check(find(tiles[0],'insight-context').children[0].text==='#2','rank emphasis in separate right-side block');
check(find(tiles[1],'insight-context').children[0].text.startsWith('↓ '),'comparison emphasis in right-side block');
const emptyInsights=statsInsights([],[],'all',month);
check(find(emptyInsights.children[0],'insight-context').children[0].text==='—','no invented rank');
check(find(emptyInsights.children[1],'insight-context').children[0].text==='—','no invented comparison');
const row=tripCard(sample);
check(row.tag==='article'&&row.klass.includes('trip-row-card'),'trip row holds independent map and summary actions');
eq(row.children.map(e=>e.klass),['trip-row-main','trip-row-map'],'main and reserved map columns');
check(find(row,'trip-history-line').children.length===2,'schematic route endpoints');
check(flatten(row).filter(e=>e.text==='Local não registado').length===2,'no fabricated locations');
check(find(row,'trip-map-slot').children[1].text==='Sem dados de localização registados.','map placeholder only');
check(flatten(row).some(e=>e.text==='OBD real · Proteção OBD'),'source and trip status visible');
row.children[0].onclick();check(selectedTripId===sample.id&&tripView==='summary'&&draws===1,'opening summary selects correct trip');
const fix={latitude:38.7,longitude:-9.2,accuracy:25,timestamp:sample.start,locality:'Localidade A'};
const located={...sample,startLocation:fix,endLocation:{...fix,locality:'Localidade B',timestamp:sample.end,confirmed:true}};
check(flatten(tripCard(located)).some(e=>e.text==='Localidade A'),'real departure locality in history');
check(flatten(tripRoute(located)).some(e=>e.text==='Localidade B'),'real arrival locality in details');
check(find(tripCard(located),'trip-map-slot').children[1].text.startsWith('2 de 2')&&!find(tripCard(located),'trip-map-slot').onclick,'endpoint map cannot open without route');
const routeTrip={...located,start:1000,end:21000,seconds:20,startLocation:{...fix,timestamp:1000},endLocation:{...fix,timestamp:21000},routePoints:[[1000,38.7,-9.2,10],[11000,38.71,-9.21,12],[21000,38.72,-9.22,15]]};
check(tripMapData(routeTrip).complete,'complete actual route opens');
// Synthetic reproduction of the observed 17.443-second GPS gap (no private route data).
const routeWithGap={...routeTrip,start:1000,end:301000,endLocation:{...fix,confirmed:true,timestamp:301000},routePoints:Array.from({length:301},(_,i)=>[1000+i*1000,38.7+i*.00001,-9.2,10]).filter(p=>!(p[0]>100000&&p[0]<118000))};
const gapData=tripMapData(routeWithGap);
check(gapData.complete&&gapData.gaps.length===1&&gapData.coverage>.9,'minor gap does not hide a recorded route');
const gapProjection=mapProjectData(gapData),gapSvg=mapSvg(gapData,gapProjection,mapCamera(gapProjection.points));
check(gapSvg.innerHTML.includes('stroke-dasharray="5 6"'),'unknown route gap rendered dashed');
check(mapReplayIndex([1000,2000,4000],3000)===1,'replay waits for the next real GPS timestamp');
check(mapReplayIndex([1000,2000,4000],4000)===2,'replay reaches the actual final point');
const coloredTrip={...routeTrip,samplesV2:[[0,0,800,0,0,80],[10,50,1800,1,0,85],[20,100,2800,4,0,90]]};
const metricStyle=mapMetricStyle(coloredTrip,tripMapData(coloredTrip),'speed');
check(metricStyle.values.join(',')==='0,50,100'&&metricStyle.colors[1]!==metricStyle.colors[2],'real synchronized speed values generate segment colors');
check(mapMetricStyle({...coloredTrip,samplesV2:[]},tripMapData(coloredTrip),'speed').colors.every(c=>c==='#8996a3'),'missing data is neutral rather than fabricated');
check(mapMetricStyle(coloredTrip,tripMapData(coloredTrip),'plain').colors.length===0,'uniform mode has no metric colors');
const lightSvg=mapSvg(tripMapData(coloredTrip),mapProjectData(tripMapData(coloredTrip)),mapCamera(mapProjectData(tripMapData(coloredTrip)).points),'',true,{theme:'light',colors:metricStyle.colors});
check(lightSvg.innerHTML.includes('#e8ebee')&&lightSvg.innerHTML.includes(metricStyle.colors[1]),'light map with color coded route');
tripMapSelected=0;
const mapDetail=tripMapDetail(coloredTrip),detailControls=flatten(mapDetail);
const getControl=label=>detailControls.find(e=>e.attrs['aria-label']===label);
const detailTheme=getControl('Tema do mapa'),detailMetric=getControl('Cor do percurso'),detailRate=getControl('Velocidade de replay'),detailSlider=getControl('Tempo da viagem');
check(detailTheme&&detailMetric&&detailRate&&detailSlider,'map detail mounts selectable theme, metric, playback rate and time scrub');
detailTheme.value='light';detailTheme.onchange();
check(find(mapDetail,'route-map-surface').children[0].attrs['data-theme']==='light'&&routeMapPrefs().theme==='light','map theme updates and persists');
detailMetric.value='rpm';detailMetric.onchange();
check(find(mapDetail,'route-map-key').text.includes('RPM'),'metric switch updates legend');
detailRate.value='5';detailRate.onchange();
const replayControl=detailControls.find(e=>e.text==='▶ Replay');replayControl.onclick();
fakeNow=2100;fakeTimer();
check(tripMapSelected===1&&replayControl.text==='Ⅱ Pausa','timestamp-based replay advances to a real point and updates UI');
fakeNow=4500;fakeTimer();
check(tripMapSelected===2&&fakeTimer===null&&replayControl.text==='▶ Replay','replay ends at the recorded arrival and stops timer');
detailSlider.value='0';detailSlider.events.input();
check(tripMapSelected===0,'scrubbing reselects an actual GPS coordinate');
const mapSurface=find(mapDetail,'route-map-surface'),detailZoom=getControl('Ver detalhe da estrada no ponto selecionado'),initialMap=mapSurface.children[0].innerHTML;
detailZoom.onclick();
check(mapSurface.children[0].innerHTML!==initialMap,'detail zoom changes the map camera');
const zoomedMap=mapSurface.children[0].innerHTML;
mapSurface.events.pointerdown({pointerId:1,pointerType:'touch',clientX:320,clientY:180,button:0});
mapSurface.events.pointermove({pointerId:1,pointerType:'touch',clientX:390,clientY:200});
mapSurface.events.pointerup({pointerId:1,pointerType:'touch',clientX:390,clientY:200});
check(mapSurface.children[0].innerHTML!==zoomedMap&&detailControls.find(e=>e.text==='Seguir carro').attrs['aria-pressed']==='false','drag pans map and disengages follow');
check(!mapSurface.children[0].innerHTML.includes('/studio/maptiles/'),'offline map does not request external tiles by default');

replayControl.onclick();projectionMode=true;projectionHistory=false;fakeNow+=500;fakeTimer();
check(fakeTimer===null,'replay stops on parking restriction');
projectionMode=false;projectionHistory=false;


check(!tripMapData({...routeWithGap,routePoints:routeWithGap.routePoints.filter(p=>p[0]<100000||p[0]>150000)}).complete,'major gap remains blocked');
check(!tripMapData({...routeWithGap,routePoints:routeWithGap.routePoints.filter(p=>p[0]%30000<15000)}).complete,'repeated gaps with low coverage remain blocked');

check(!tripMapData({...routeTrip,end:200000,endLocation:{...fix,timestamp:200000}}).complete,'missing arrival coverage cannot open');
check(!tripMapData({...routeTrip,routePoints:routeTrip.routePoints.slice(0,2)}).complete,'two fixes are not a complete route');
check(!tripMapData({...routeTrip,live:true}).complete,'no completed route from active trip');
const points=mapProjectData(tripMapData(routeTrip)).points,camera=mapCamera(points);check(points.every(p=>mapScreen(p,camera).every(Number.isFinite)),'projected route coordinates finite');
const antimeridian=mapProjectData({complete:true,route:[[1,0,179.9,10],[2,0,-179.9,10]],endpoints:[]}).points;
check(Math.abs(antimeridian[0][0]-antimeridian[1][0])<.001,'short projection across date line');
check(mapTiles(camera).every(t=>t.x>=0&&t.y>=0&&t.x<2**t.z&&t.y<2**t.z),'valid visible tile indices');
check(routeSampleIndex([{time:0},{time:10},{time:20}],11000,routeTrip)===1,'linked sample at exact timestamp');
check(routeSampleIndex([{time:0},{time:10}],200000,routeTrip)===-1,'no sample fabricated far outside time range');
find(tripCard(routeTrip),'trip-map-slot').onclick();check(tripView==='map'&&selectedTripId===routeTrip.id,'full route opens dedicated map');
projectionMode=true;projectionHistory=false;selectedTripId=null;tripView='summary';
const locked=tripCard(routeTrip);
check(locked.children[0].tag==='div'&&!locked.children[0].onclick,'moving projection keeps history card visible with no detail action');
check(!find(locked,'trip-map-slot').onclick,'moving projection cannot open route preview');
openTripMap(routeTrip);check(selectedTripId===null,'direct map open is also gated');
projectionHistory=true;check(tripCard(routeTrip).children[0].tag==='button','parked projection can reopen details');
projectionMode=false;projectionHistory=false;

check(tripEndpoint({...located,endLocation:{...located.endLocation,confirmed:false}},'end')[0]==='Última localização','uncertain arrival is last known position');
check(tripEndpoint({...located,endReason:'interrupted'},'end')[0]==='Última localização','recovered checkpoint is not a confirmed arrival');
check(tripEndpoint({...located,startLocation:{...fix,locality:'',accuracy:350}},'start')[1]==='≈ 38.700, -9.200','coordinate fallback with uncertainty');
check(tripEndpoint({...located,live:true},'end')[1]==='Em curso','do not claim a destination mid-trip');
const liveRow=tripCard({...sample,live:true});
check(liveRow.klass.includes('trip-in-progress')&&flatten(liveRow).some(e=>e.text==='Em curso'),'current trip clearly marked');
const pts=[{label:'1',full:'1/12',value:1},{label:'2',full:'2/12',value:2}];
const chart=graphCard('Distância','km',pts,'bar',-1,()=>{});
const footer=find(chart,'graph-footer');
check(footer.children.length===2&&footer.children[0].klass==='graph-inspect'&&footer.children[1].klass==='graph-scrub','date, value and slider in compact footer');
check(!find(graphCard('Distância','km',pts,'bar'),'graph-footer'),'read-only chart unchanged');
check(html.includes('.trip-group{display:grid;grid-template-columns:minmax(0,1fr)'),'one full-width trip per row');
check(!html.includes("historyView==='list'"),'removed inconsistent list/compact toggle');
return n;
`;
const stubs=`const cfg={vehicleId:'ice',car:{powertrain:'ice',fuelUnit:'l100',energyUnit:'kwh100'}};
let activeSaveId='save';const storage=new Map(),localStorage={getItem:k=>storage.get(k),setItem:(k,v)=>storage.set(k,v)};
const statsChartPreferences=new Map();let statsChartPoints=[-1,-1,-1],statsChartContext='';
const fuelUnits=[['l100','L/100 km']],energyUnits=[['kwh100','kWh/100 km']],hasFuel=p=>p!=='bev',hasElectric=p=>p!=='ice',hasElectricConsumption=p=>p==='bev'||p==='phev';
const round=(v,n=1)=>Number.isFinite(v)?v.toFixed(n):'—',dur=s=>Math.floor(s/3600)+'h '+Math.floor(s%3600/60)+'m '+Math.floor(s%60)+'s',fuelText=v=>v.toFixed(1)+' L/100 km',energyText=v=>v.toFixed(1)+' kWh/100 km';
function el(tag,klass='',text=''){const e={tag,klass,text,children:[],style:{},attrs:{},events:{},isConnected:true,append(...nodes){this.children.push(...nodes)},replaceChildren(...nodes){this.children=nodes},setAttribute(k,v){this.attrs[k]=v},addEventListener(k,v){this.events[k]=v},querySelector(){return null},querySelectorAll(){return []},getBoundingClientRect(){return {left:0,top:0,width:640,height:360}}};Object.defineProperty(e,'textContent',{get(){return this.text},set(v){this.text=v}});e.classList={add(c){e.klass+=' '+c}};return e}
function btn(text,fn,klass=''){const e=el('button',klass,text);e.onclick=fn;return e}
let fakeNow=0,fakeTimer=null;const performance={now:()=>fakeNow},setInterval=fn=>{fakeTimer=fn;return 1},clearInterval=()=>{fakeTimer=null};const document={createElementNS:(ns,tag)=>el(tag),hidden:false},isCurrentTrip=t=>t.live===true,expanded=()=>false,window={scrollTo(){}};
let projectionMode=false,projectionHistory=false,selectedTripId=null,tripView='data',tripMapSelected=0,draws=0;function drawMyCar(){draws++}
function flatten(node){return [node,...node.children.flatMap(flatten)]}
function find(node,klass){return flatten(node).find(e=>e.klass.split(' ').includes(klass))}
`;
const count=new Function('html',[stubs,extract('function dateKey(','function allStatTrips('),extract('function filterByBounds(','function filteredTrips('),extract('function statDate(','function statsBins('),extract('function statMetrics(','function aggregateTrips('),extract('function statChartDefaults(','function vehiclePicker('),extract('function previousStatsBounds(','function tripChartPoints('),extract('function tripChartPoints(','function tripChart('),extract('function cleanTripLocation(','function cleanTrip('),extract('function tripStatus(','function refreshStatisticsView('),extract('function graphNumber(','function trendPanel('),js.split('\n').find(l=>l.startsWith('function svgEscape(')),tests].join('\n'))(html);
const cleanCheck=new Function('const powertrains=[["ice"]];'+extract('function cleanTripLocation(','function cleanTrips(')+`
 const fix={latitude:38.7,longitude:-9.2,accuracy:20,timestamp:1000,locality:' Localidade A '};
 const raw={id:'a',start:1000,end:2000,source:'obd',startLocation:fix,endLocation:{...fix,confirmed:true}};
 const t=cleanTrip(raw);
 if(t.startLocation.locality!=='Localidade A'||!t.endLocation.confirmed)throw Error('preserve OBD endpoints through normalization');
 if(cleanTrip({...raw,source:'simulation'}).startLocation!==null)throw Error('simulation must not import GPS');
 if(cleanTrip({...raw,startLocation:{...fix,latitude:200}}).startLocation!==null)throw Error('reject malformed coordinates');
 if(cleanTrip({...raw,endLocation:{...fix,accuracy:5000}}).endLocation!==null)throw Error('reject invalid accuracy');
 if(cleanTrip({id:'b',start:1,end:2,source:'obd'}).startLocation!==null)throw Error('legacy trip has no fabricated GPS');
`);cleanCheck();
console.log((count+5)+' Statistics assertions passed');
