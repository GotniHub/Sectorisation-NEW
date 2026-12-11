import {useEffect,useRef} from 'react';
import L from 'leaflet';
import type {FeatureCollection,Feature,Geometry} from 'geojson';
import type {Overview,Representative,Scenario} from './types';
import {palette,number,money} from './types';

type Props={geo:FeatureCollection;overview:Overview;representatives:Representative[];scenario:Scenario|null;showRepresentatives:boolean;showClients:boolean;showBorders:boolean;selected:string;onSelect:(code:string)=>void;subsectorParent?:string;selectedSubsector?:string};
function escape(s:string){return s.replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]!));}
export default function MapView({geo,overview,representatives,scenario,showRepresentatives,showClients,showBorders,selected,onSelect,subsectorParent,selectedSubsector}:Props){
    const root=useRef<HTMLDivElement>(null),map=useRef<L.Map|null>(null),polygons=useRef<L.GeoJSON|null>(null),markers=useRef<L.LayerGroup|null>(null),choose=useRef(onSelect);
    choose.current=onSelect;
    useEffect(()=>{if(!root.current)return;const m=L.map(root.current,{zoomControl:false,preferCanvas:true,attributionControl:true,minZoom:4}).setView([46.65,2.6],5);map.current=m;
        const mainland={...geo,features:geo.features.filter(f=>String(f.properties?.code).length===2)};
        m.fitBounds(L.geoJSON(mainland).getBounds(),{padding:[22,22]});
        L.control.zoom({position:'bottomright'}).addTo(m);
        L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{attribution:'© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',maxZoom:19}).addTo(m);
        const resize=new ResizeObserver(()=>m.invalidateSize());resize.observe(root.current);
        return()=>{resize.disconnect();m.remove();map.current=null};},[]);
    useEffect(()=>{const m=map.current;if(!m)return;polygons.current?.remove();markers.current?.remove();
        const children=(scenario?.subsectors??[]).filter(c=>!subsectorParent||c.parentId===subsectorParent);const parent=scenario?.sectors.find(s=>s.id===subsectorParent);
        const deps=new Map(overview.departments.map(d=>[d.code,d]));if(parent){deps.clear();children.forEach(c=>c.departmentDetails.forEach(d=>{const previous=deps.get(d.code);if(!previous)deps.set(d.code,{...d,metrics:{...d.metrics},nationalLayers:{...d.nationalLayers},regionalLayers:{...d.regionalLayers}});else{previous.metrics={clients:previous.metrics.clients+d.metrics.clients,ca:previous.metrics.ca+d.metrics.ca,visits:previous.metrics.visits+d.metrics.visits,etp:previous.metrics.etp+d.metrics.etp};Object.entries(d.nationalLayers).forEach(([l,n])=>previous.nationalLayers[l]=(previous.nationalLayers[l]??0)+n);Object.entries(d.regionalLayers).forEach(([l,n])=>previous.regionalLayers[l]=(previous.regionalLayers[l]??0)+n);}}))}
        const zones=parent?children.map(c=>c.id):scenario?scenario.sectors.map(s=>s.id):overview.divisions;
        const dominant=(code:string)=>children.filter(c=>c.departments.includes(code)).sort((a,b)=>(b.departmentDetails.find(d=>d.code===code)?.metrics.clients??0)-(a.departmentDetails.find(d=>d.code===code)?.metrics.clients??0))[0]?.id;
        const color=(code:string)=>{const d=deps.get(code);const zone=parent?(selectedSubsector&&children.find(c=>c.id===selectedSubsector)?.departments.includes(code)?selectedSubsector:dominant(code)):scenario?scenario.assignment[code]:d?.division;return zone?palette[Math.max(0,zones.indexOf(zone))%palette.length]:'#64748b'};
        const group=L.geoJSON(geo,{style:(feature?:Feature<Geometry>)=>{const code=String(feature?.properties?.code),focus=!selectedSubsector||children.find(c=>c.id===selectedSubsector)?.departments.includes(code);return {color:selected===code?'#facc15':showBorders?'#ffffff':color(code),weight:selected===code?3:showBorders?1.2:.3,fillColor:color(code),fillOpacity:deps.has(code)?(focus?.8:.22):.07};},
            onEachFeature:(feature,layer)=>{const code=String(feature.properties?.code),d=deps.get(code);const sector=scenario?.sectors.find(s=>s.id===scenario.assignment[code]);
                layer.bindTooltip(`<div class="map-tooltip"><b>${escape(String(feature.properties?.nom))} · ${escape(code)}</b><span>${escape(sector?.name??d?.division??'Hors périmètre')}</span>${d?`<strong>${number(d.metrics.clients)} magasins · ${money(d.metrics.ca)}</strong><span>${number(d.metrics.visits)} visites annuelles</span><span>CC50 : ${d.nationalLayers.CC50??0} national / ${d.regionalLayers.CC50??0} régional</span><span>CC80 : ${d.nationalLayers.CC80??0} national / ${d.regionalLayers.CC80??0} régional</span>`:''}${d&&d.divisions.length>1?'<em>Plusieurs bassins dans ce département</em>':''}</div>`,{sticky:true});
                if(parent){const shares=children.filter(c=>c.departments.includes(code));layer.bindTooltip(`<div class="map-tooltip"><b>${escape(String(feature.properties?.nom))} · ${code}</b>${shares.map(c=>`<span>${escape(c.id)} · ${escape(c.representativeName)} : <b>${number(c.departmentDetails.find(d=>d.code===code)?.metrics.clients??0)} clients</b></span>`).join('')}${shares.length>1?'<em>Département partagé : couleur dominante, limites internes non disponibles</em>':''}</div>`,{sticky:true});}
                layer.on('click',()=>choose.current(code));}}).addTo(m);polygons.current=group;
        const layer=L.layerGroup().addTo(m);markers.current=layer;
        const representativeZones=new Map<string,string>();
        scenario?.sectors.forEach(s=>{if(s.representativeId)representativeZones.set(s.representativeId,s.id)});
        children.forEach(c=>representativeZones.set(c.representativeId,parent?c.id:c.parentId));
        const representativeColor=(r:Representative)=>{const zone=scenario?representativeZones.get(r.id):deps.get(r.department)?.division,index=zone?zones.indexOf(zone):-1;return index>=0?palette[index%palette.length]:'#071426'};
        const assigned=scenario?new Set(children.length?children.filter(c=>!selectedSubsector||c.id===selectedSubsector).map(c=>c.representativeId):scenario.sectors.map(s=>s.representativeId)):null;
        if(showRepresentatives)representatives.filter(r=>assigned?assigned.has(r.id):deps.has(r.department)).forEach(r=>L.circleMarker([r.latitude,r.longitude],{radius:6,color:'#fff',weight:2,fillColor:representativeColor(r),fillOpacity:1}).bindTooltip(`<b>${escape(r.name)}</b><br/>${escape(r.address)}<br/>Position simulée${scenario?' · affecté à '+escape(children.find(c=>c.representativeId===r.id)?.id??scenario.sectors.find(s=>s.representativeId===r.id)?.name??''):' · bassin du département principal : '+escape(deps.get(r.department)?.division??'Non renseigné')}`).addTo(layer));
        if(showClients)group.eachLayer(l=>{const polygon=l as L.Polygon;const code=String((l as L.GeoJSON & {feature:Feature}).feature?.properties?.code);const d=deps.get(code);if(d){const count=(d.regionalLayers.CC50??0)+(d.regionalLayers.CC80??0);if(count>0)L.circleMarker(polygon.getBounds().getCenter(),{radius:Math.min(18,4+Math.sqrt(count)),color:'#c08043',weight:1,fillColor:'#e6b56b',fillOpacity:.55}).bindTooltip(`${number(count)} clients CC50/CC80 régionaux · agrégés au département`).addTo(layer);}});
    },[geo,overview,representatives,scenario,showRepresentatives,showClients,showBorders,selected,subsectorParent,selectedSubsector]);
    useEffect(()=>{if(!subsectorParent||!map.current)return;const parent=scenario?.sectors.find(s=>s.id===subsectorParent);if(parent){const part={...geo,features:geo.features.filter(f=>parent.departments.includes(String(f.properties?.code)))};map.current.fitBounds(L.geoJSON(part).getBounds(),{padding:[25,25]})}},[subsectorParent]);
    return <div ref={root} className="leaflet-map" aria-label="Carte interactive des départements et secteurs commerciaux"/>;
}
