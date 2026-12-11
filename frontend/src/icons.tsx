import type {CSSProperties} from 'react';
type Props={size?:number;className?:string;style?:CSSProperties};
const shapes:Record<string,string>={
 ArrowDownToLine:'M12 3v12m-5-5 5 5 5-5M4 18v3h16v-3',ArrowRight:'M4 12h16m-6-6 6 6-6 6',Check:'m5 12 4 4L19 6',ChevronLeft:'m15 5-7 7 7 7',ChevronRight:'m9 5 7 7-7 7',
 ClipboardList:'M9 5H5v16h14V5h-4M9 3h6v4H9zM8 11h8M8 15h8',FileSpreadsheet:'M14 2H5v20h14V7l-5-5v5h5M8 11h8v7H8zM12 11v7M8 14.5h8',
 Layers3:'m12 3 10 5-10 5L2 8zM2 12l10 5 10-5M2 16l10 5 10-5',Map:'m3 5 6-2 6 2 6-2v16l-6 2-6-2-6 2zM9 3v16M15 5v16',
 MapPin:'M12 22s8-7 8-13a8 8 0 0 0-16 0c0 6 8 13 8 13zM15 9a3 3 0 1 1-6 0 3 3 0 0 1 6 0',PanelLeftClose:'M3 3h18v18H3zM9 3v18m7-12-3 3 3 3',Search:'M20 20l-5-5M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0',
 Settings2:'M3 6h18M3 18h18M9 3v6M15 15v6',ShieldCheck:'m12 2 9 4v6c0 6-9 10-9 10S3 18 3 12V6zM8 12l3 3 5-6',SlidersHorizontal:'M3 6h18M3 12h18M3 18h18M7 3v6M16 9v6M10 15v6',
 Sparkles:'m12 3 2.5 6.5L21 12l-6.5 2.5L12 21l-2.5-6.5L3 12l6.5-2.5zM20 2v4M18 4h4',Users:'M15 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0M3 21v-3a5 5 0 0 1 5-5h6a5 5 0 0 1 5 5v3M18 5a4 4 0 0 1 0 7M21 21v-3a5 5 0 0 0-2-4',
 Workflow:'M3 3h6v6H3zM15 15h6v6h-6zM6 9v9h9M9 6h9v9',X:'m6 6 12 12M6 18 18 6',ChartNoAxesCombined:'M3 3v18h18M7 16v-5M12 16V7M17 16v-8M6 8l5-4 6 1 4-3',LoaderCircle:'M21 12a9 9 0 1 1-9-9',Plus:'M12 4v16M4 12h16',LockKeyhole:'M5 10h14v11H5zM8 10V6a4 4 0 0 1 8 0v4M12 14v3'
};
function icon(name:string){return function Icon({size=20,className,style}:Props){return <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" className={className} style={style} aria-hidden="true"><path d={shapes[name]}/></svg>}}
export const ArrowDownToLine=icon('ArrowDownToLine'),ArrowRight=icon('ArrowRight'),Check=icon('Check'),ChevronLeft=icon('ChevronLeft'),ChevronRight=icon('ChevronRight'),ClipboardList=icon('ClipboardList'),FileSpreadsheet=icon('FileSpreadsheet'),Layers3=icon('Layers3'),Map=icon('Map'),MapPin=icon('MapPin'),PanelLeftClose=icon('PanelLeftClose'),Search=icon('Search'),Settings2=icon('Settings2'),ShieldCheck=icon('ShieldCheck'),SlidersHorizontal=icon('SlidersHorizontal'),Sparkles=icon('Sparkles'),Users=icon('Users'),Workflow=icon('Workflow'),X=icon('X'),ChartNoAxesCombined=icon('ChartNoAxesCombined'),LoaderCircle=icon('LoaderCircle'),Plus=icon('Plus'),LockKeyhole=icon('LockKeyhole');
