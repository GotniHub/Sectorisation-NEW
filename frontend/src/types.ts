export type Metrics = { clients: number; ca: number; visits: number; etp: number };
export type Department = { code: string; name: string; division: string; divisions: string[]; region: string; metrics: Metrics; commercials: number; nationalLayers: Record<string,number>; regionalLayers: Record<string,number> };
export type Overview = { datasetId: string; totals: Metrics; departments: Department[]; layers: {division:string;layer:string;national:Metrics;regional:Metrics}[]; divisions:string[];regions:string[];nationalLayers:string[];regionalLayers:string[];commercials:string[];divisionColumns:string[];warnings:string[];mixedDepartments:number };
export type Representative = {id:string;name:string;department:string;region:string;longitude:number;latitude:number;address:string;simulated:boolean;currentClients:number;currentCa:number;currentVisits:number};
export type Client = {id:string;sourceRow:number;name:string;postalCode:string;department:string;adminRegion:string;divisions:Record<string,string>;nationalLayer:string;regionalLayer:string;nationalLabel:string;circuit:string;commercial:string;status:string;ca:number;visits:number};
export type Sector = {id:string;name:string;departments:string[];metrics:Metrics;caDeviation:number;visitsDeviation:number;clientsDeviation:number;connected:boolean;longitude:number;latitude:number;representativeId:string|null;representativeName:string;representativeDistanceKm:number};
export type ProximityOptions = {maxDistanceKm:number;maxExtraDistanceKm:number;distanceWeight:number};
export const defaultProximity:ProximityOptions={maxDistanceKm:300,maxExtraDistanceKm:60,distanceWeight:3};
export type ProximityMetrics = {meanKm:number;p95Km:number;maxKm:number;maxExtraKm:number;violations:number;postalClients:number;departmentClients:number};
export type PortfolioPoint = {department:string;postalCode:string;longitude:number;latitude:number;precision:string;shares:{subsectorId:string;metrics:Metrics}[]};
export type SubSector = {id:string;parentId:string;name:string;departments:string[];metrics:Metrics;caDeviation:number;visitsDeviation:number;clientsDeviation:number;connected:boolean;longitude:number;latitude:number;representativeId:string;representativeName:string;representativeDistanceKm:number;layers:Overview['layers'];departmentDetails:Department[];unitMode:string;proximityMetrics?:ProximityMetrics|null};
export type ParentBalance = {sectorId:string;subsectors:number;caCv:number;visitsCv:number;clientsCv:number;worstDeviation:number;withinTolerance:boolean};
export type HierarchyQuality = {representativesUsed:number;representativesTotal:number;subsectors:number;caCv:number;visitsCv:number;clientsCv:number;worstDeviation:number;parents:ParentBalance[];warnings:string[]};
export type Scenario = {id:string;datasetId:string;name:string;createdAt:string;parameters:Record<string,unknown>;sectors:Sector[];assignment:Record<string,string>;team:Representative[];subsectors:SubSector[];clientAssignment:Record<string,string>;hierarchyQuality:HierarchyQuality|null;quality:{caCv:number;visitsCv:number;clientsCv:number;worstDeviation:number;withinTolerance:boolean;objective:number;starts:number;durationMs:number;warnings:string[];baselineCaCv:number;baselineVisitsCv:number;baselineClientsCv:number}};
export type RepresentativeInput = {name:string;department:string;region:string};
export type ScenarioEntry = {id:string;name:string;createdAt:string;sectors:number;worstDeviation:number;datasetId:string};
export type Filters = {department:string;division:string;adminRegion:string;nationalLayer:string;regionalLayer:string;commercial:string;takeOnly:boolean;divisionColumn:string;etpCapacity:number};
export const palette=['#2563eb','#f97316','#14b8a6','#a855f7','#ef4444','#eab308','#06b6d4','#ec4899','#84cc16','#6366f1','#d97706','#10b981'];
export const subsectorColor=(scenario:Scenario,id:string)=>palette[Math.max(0,scenario.subsectors.findIndex(c=>c.id===id))%palette.length];
export const normalizePostal=(value:string)=>{const digits=(value??'').replace(/\D/g,'');return !digits.length||digits.length>5?'':digits.padStart(5,'0')};
export const km=(a:{longitude:number;latitude:number},b:{longitude:number;latitude:number})=>{const p=Math.PI/180,v=Math.sin((b.latitude-a.latitude)*p/2)**2+Math.cos(a.latitude*p)*Math.cos(b.latitude*p)*Math.sin((b.longitude-a.longitude)*p/2)**2;return 6371*2*Math.atan2(Math.sqrt(v),Math.sqrt(Math.max(0,1-v)))};
export const number=(n:number)=>new Intl.NumberFormat('fr-FR',{maximumFractionDigits:0}).format(n);
export const money=(n:number)=>new Intl.NumberFormat('fr-FR',{style:'currency',currency:'EUR',maximumFractionDigits:0}).format(n);
export const percent=(n:number)=>new Intl.NumberFormat('fr-FR',{style:'percent',maximumFractionDigits:1}).format(n);
export function query(f:Filters) {const p=new URLSearchParams();Object.entries(f).forEach(([k,v])=>{if(v!==''&&v!==undefined)p.set(k,String(v))});return p.toString();}
export async function api<T>(url:string,options?:RequestInit):Promise<T>{
    const headers=new Headers(options?.headers);
    if(options?.method && !['GET','HEAD'].includes(options.method.toUpperCase())){
        headers.set('X-Sectoris-Request','1');
    }
    const response=await fetch('/api'+url,{...options,headers});
    if(!response.ok){
        const body=await response.json().catch(()=>({message:'Le serveur est inaccessible.'}));
        throw new Error(body.message||`Erreur ${response.status}`);
    }
    return response.json();
}

