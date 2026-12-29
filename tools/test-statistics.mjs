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
return n;
`;
const stubs=`const cfg={vehicleId:'ice',car:{powertrain:'ice',fuelUnit:'l100',energyUnit:'kwh100'}};
let activeSaveId='save';const storage=new Map(),localStorage={getItem:k=>storage.get(k),setItem:(k,v)=>storage.set(k,v)};
const statsChartPreferences=new Map();let statsChartPoints=[-1,-1,-1],statsChartContext='';
const fuelUnits=[['l100','L/100 km']],energyUnits=[['kwh100','kWh/100 km']],hasFuel=p=>p!=='bev',hasElectric=p=>p!=='ice',hasElectricConsumption=p=>p==='bev'||p==='phev';
`;
const count=new Function('html',[stubs,extract('function dateKey(','function allStatTrips('),extract('function filterByBounds(','function filteredTrips('),extract('function statDate(','function statsBins('),extract('function statMetrics(','function aggregateTrips('),extract('function statChartDefaults(','function vehiclePicker('),extract('function previousStatsBounds(','function statsInsights('),tests].join('\n'))(html);
console.log(count+' Statistics assertions passed');
