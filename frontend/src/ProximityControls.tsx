import type {ProximityOptions} from './types';
type Props={value:ProximityOptions;onChange:(p:ProximityOptions)=>void;disabled?:boolean};
export default function ProximityControls({value,onChange,disabled}:Props){
    return <div className="proximity-controls"><h3>Proximité des commerciaux</h3><div className="proximity-fields">
        <label>Rayon maximal estimé (km)<input aria-label="Rayon maximal estimé en km" type="number" min={1} max={2000} disabled={disabled} value={value.maxDistanceKm} onChange={e=>onChange({...value,maxDistanceKm:Number(e.target.value)})}/><small>Aucun client affecté au-delà de ce rayon.</small></label>
        <label>Marge au plus proche (km)<input aria-label="Marge au commercial le plus proche en km" type="number" min={0} max={2000} disabled={disabled} value={value.maxExtraDistanceKm} onChange={e=>onChange({...value,maxExtraDistanceKm:Number(e.target.value)})}/><small>Distance supplémentaire autorisée pour équilibrer, par rapport au plus proche du même secteur.</small></label>
        <label>Priorité à la proximité <b>{value.distanceWeight.toFixed(1)}</b><input aria-label="Priorité à la proximité" type="range" min={0} max={10} step={.5} disabled={disabled} value={value.distanceWeight} onChange={e=>onChange({...value,distanceWeight:Number(e.target.value)})}/><small>Les poids CANF, visites et magasins restent actifs dans les limites choisies.</small></label>
    </div><p className="muted">Distances à vol d’oiseau estimées depuis les codes postaux et les positions fictives des commerciaux. Si la couverture est impossible, le calcul est refusé et le dernier résultat est conservé.</p></div>;
}
