package fr.sectoris.application;

import fr.sectoris.domain.Models.*;
import fr.sectoris.infrastructure.*;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.*;
import java.util.stream.*;

@Service
public class Optimizer {
    private final DataService data;private final Geography geo;private final RepresentativeService registry;private final HierarchyService hierarchy;
    public Optimizer(DataService data,Geography geo,RepresentativeService registry,HierarchyService hierarchy){this.data=data;this.geo=geo;this.registry=registry;this.hierarchy=hierarchy;}
    public Scenario optimize(OptimizationRequest r) {
        long started=System.currentTimeMillis(); validate(r);Dataset snapshot=data.dataset();
        List<Representative> representatives=registry.all();
        if(r.hierarchical()&&representatives.size()<r.sectors())throw new IllegalArgumentException("Il faut au moins un commercial par grand secteur pour créer les sous-secteurs.");
        List<Client> clients=snapshot.clients().stream().filter(c->!r.takeOnly()||ExcelImporter.key(c.status()).equals("prendre"))
            .filter(c->r.departments()==null||r.departments().isEmpty()||r.departments().contains(c.department()))
            .filter(c->r.nationalLayers()==null||r.nationalLayers().isEmpty()||r.nationalLayers().contains(c.nationalLayer()))
            .filter(c->r.regionalLayers()==null||r.regionalLayers().isEmpty()||r.regionalLayers().contains(c.regionalLayer())).toList();
        if(clients.isEmpty())throw new IllegalArgumentException("Le périmètre ne contient aucun client.");
        Map<String,List<Client>> grouped=clients.stream().collect(Collectors.groupingBy(Client::department,TreeMap::new,Collectors.toList()));
        if(r.sectors()>grouped.size())throw new IllegalArgumentException("Le nombre de secteurs dépasse celui des départements sélectionnés.");
        Map<String,double[]> values=new TreeMap<>();grouped.forEach((dep,rows)->values.put(dep,new double[]{rows.stream().mapToDouble(Client::ca).sum(),rows.stream().mapToDouble(Client::visits).sum(),rows.size()}));
        Map<String,Set<String>> graph=geo.graph(values.keySet(),r.connectCorsica());List<Set<String>> components=components(graph);
        if(components.size()>r.sectors())throw new IllegalArgumentException("Ce périmètre comporte "+components.size()+" composantes géographiques. Augmentez le nombre de secteurs ou activez les liaisons maritimes Corse.");
        double[] totals=new double[3];for(double[] v:values.values())for(int j=0;j<3;j++)totals[j]+=v[j];
        double[] targets=Arrays.stream(totals).map(t->t/r.sectors()).toArray();
        double sum=r.caWeight()+r.visitsWeight()+r.clientsWeight();double[] weights={r.caWeight()/sum,r.visitsWeight()/sum,r.clientsWeight()/sum};
        Map<String,Integer> locks=r.lockedDepartments()==null?Map.of():r.lockedDepartments();
        for(var e:locks.entrySet())if(!values.containsKey(e.getKey())||e.getValue()==null||e.getValue()<1||e.getValue()>r.sectors())throw new IllegalArgumentException("Verrou de département invalide : "+e.getKey());
        for(int z=1;z<=r.sectors();z++){final int label=z;Set<String> locked=locks.entrySet().stream().filter(e->e.getValue()==label).map(Map.Entry::getKey).collect(Collectors.toSet());
            if(!locked.isEmpty()&&!connected(locked,graph))throw new IllegalArgumentException("Les départements verrouillés du secteur "+z+" doivent déjà être contigus.");}
        List<Set<String>> best=null;double bestScore=Double.POSITIVE_INFINITY;
        for(int start=0;start<r.starts();start++) {
            List<Set<String>> zones=start==0&&locks.isEmpty()?ward(values,graph,r.sectors(),targets,weights,r.geographyWeight()):grow(values,graph,components,r.sectors(),targets,weights,locks,new Random(r.seed()+start*7919L));
            if(zones==null)continue;
            improve(zones,values,graph,targets,weights,r.geographyWeight(),locks);
            double score=objective(zones,values,targets,weights,r.geographyWeight());if(score<bestScore){bestScore=score;best=copy(zones);}
        }
        if(best==null)throw new IllegalArgumentException("Les verrous empêchent de créer le nombre de secteurs demandé.");
        List<String> warnings=new ArrayList<>();
        for(int j=0;j<3;j++){final int metric=j;double max=values.values().stream().mapToDouble(v->v[metric]).max().orElse(0);
            if(targets[j]>0&&max>targets[j]*(1+r.tolerance()))warnings.add("Un département dépasse à lui seul la cible "+List.of("CANF","visites","magasins").get(j)+" + tolérance. Un équilibre exact est impossible avec des départements entiers.");}
        if(r.connectCorsica()&&(values.containsKey("2A")||values.containsKey("2B")))warnings.add("La continuité utilise des liaisons maritimes virtuelles entre la Corse et 06/83.");
        List<Sector> sectors=new ArrayList<>();Map<String,String> assignment=new TreeMap<>();
        double capacity=r.etpCapacity()>0?r.etpCapacity():949;
        for(int i=0;i<best.size();i++){Set<String> deps=best.get(i);String id="S"+String.format("%02d",i+1);double[] m=total(deps,values);double[] center=center(deps);
            deps.forEach(dep->assignment.put(dep,id));sectors.add(new Sector(id,"Secteur "+String.format("%02d",i+1),new ArrayList<>(new TreeSet<>(deps)),new Metrics((int)Math.round(m[2]),m[0],m[1],m[1]/capacity),deviation(m[0],targets[0]),deviation(m[1],targets[1]),deviation(m[2],targets[2]),connected(deps,graph),center[0],center[1],null,"Non affecté",0));}
        if(r.assignRepresentatives()&&!r.hierarchical()){sectors=RepresentativeAssignment.assign(sectors,representatives,clients);if(representatives.size()<sectors.size())warnings.add("Effectif insuffisant : certains secteurs restent sans commercial.");}
        if(sectors.stream().anyMatch(s->s.metrics().etp()>1))warnings.add("La charge dépasse 1 ETP dans certains secteurs avec la capacité de "+Math.round(capacity)+" visites/an. L'équilibre relatif ne garantit pas qu'un seul commercial couvre un secteur ; augmentez le nombre de secteurs ou prévoyez plusieurs ETP par territoire.");
        double worst=sectors.stream().mapToDouble(s->Math.max(Math.abs(s.caDeviation()),Math.max(Math.abs(s.visitsDeviation()),Math.abs(s.clientsDeviation())))).max().orElse(0);
        if(worst>r.tolerance())warnings.add("La tolérance demandée n'est pas atteinte sur tous les indicateurs. Consultez les écarts avant de valider.");
        String column=r.divisionColumn()==null?"Bassin_5_new_2":r.divisionColumn();
        List<double[]> baseline=clients.stream().collect(Collectors.groupingBy(c->c.divisions().getOrDefault(column,"Non renseigné"))).values().stream().map(rows->new double[]{rows.stream().mapToDouble(Client::ca).sum(),rows.stream().mapToDouble(Client::visits).sum(),rows.size()}).toList();
        List<double[]> loads=best.stream().map(z->total(z,values)).toList();
        Quality quality=new Quality(cv(loads,0),cv(loads,1),cv(loads,2),worst,worst<=r.tolerance(),bestScore,r.starts(),System.currentTimeMillis()-started,warnings,cv(baseline,0),cv(baseline,1),cv(baseline,2));
        Scenario result=new Scenario(UUID.randomUUID().toString(),snapshot.id(),"Simulation "+r.sectors()+" secteurs",Instant.now(),r,List.copyOf(sectors),assignment,quality);
        if(r.hierarchical())result=hierarchy.rebuild(result,new HierarchyRequest(representatives,r.allowDepartmentSharing(),Map.of(),r.proximity()));
        return result;
    }
    private void validate(OptimizationRequest r){
        if(r.proximity()!=null)r.proximity().validate();
        if(r.sectors()<1||r.sectors()>101||r.starts()<1||r.starts()>64)throw new IllegalArgumentException("Secteurs : 1 à 101. Départs : 1 à 64.");
        for(double value:new double[]{r.caWeight(),r.visitsWeight(),r.clientsWeight(),r.geographyWeight(),r.tolerance(),r.etpCapacity()})if(!Double.isFinite(value)||value<0)throw new IllegalArgumentException("Les paramètres doivent être des nombres positifs finis.");
        if(r.caWeight()+r.visitsWeight()+r.clientsWeight()<=0||r.tolerance()>1||r.geographyWeight()>10)throw new IllegalArgumentException("Pondérations nulles ou tolérance/compacité hors limites.");
    }
    private List<Set<String>> ward(Map<String,double[]> values,Map<String,Set<String>> graph,int k,double[] targets,double[] weights,double geography){
        List<Set<String>> zones=values.keySet().stream().map(d->(Set<String>)new TreeSet<>(Set.of(d))).collect(Collectors.toCollection(ArrayList::new));
        while(zones.size()>k){int a=-1,b=-1;double best=Double.POSITIVE_INFINITY;
            for(int i=0;i<zones.size();i++)for(int j=i+1;j<zones.size();j++)if(adjacent(zones.get(i),zones.get(j),graph)){
                double[] x=total(zones.get(i),values),y=total(zones.get(j),values);double score=0;
                for(int m=0;m<3;m++)score+=weights[m]*Math.pow(x[m]/zones.get(i).size()-y[m]/zones.get(j).size(),2)/Math.pow(Math.max(targets[m],1),2)*zones.get(i).size()*zones.get(j).size()/(zones.get(i).size()+zones.get(j).size());
                double[] cx=center(zones.get(i)),cy=center(zones.get(j));score+=geography*Math.pow(Geography.km(cx[0],cx[1],cy[0],cy[1])/1000,2);
                double overflow=0;for(int m=0;m<3;m++)overflow+=weights[m]*Math.pow(Math.max(0,(x[m]+y[m])/Math.max(targets[m],1)-1),2);score+=overflow*4;
                if(score<best){best=score;a=i;b=j;}
            }
            if(a<0)return null;zones.get(a).addAll(zones.get(b));zones.remove(b);
        }
        return zones;
    }
    private List<Set<String>> grow(Map<String,double[]> values,Map<String,Set<String>> graph,List<Set<String>> components,int k,double[] targets,double[] weights,Map<String,Integer> locks,Random random){
        List<Set<String>> zones=new ArrayList<>();for(int i=0;i<k;i++)zones.add(new TreeSet<>());
        locks.forEach((dep,z)->zones.get(z-1).add(dep));Set<String> used=new HashSet<>(locks.keySet());
        for(Set<String> component:components)if(Collections.disjoint(component,used)){int empty=firstEmpty(zones);if(empty<0)return null;
            List<String> candidates=new ArrayList<>(component);String seed=candidates.get(random.nextInt(candidates.size()));zones.get(empty).add(seed);used.add(seed);}
        while(firstEmpty(zones)>=0){int empty=firstEmpty(zones);String chosen=null;double score=-1;
            for(String dep:values.keySet())if(!used.contains(dep)){double distance=used.stream().mapToDouble(d->distance(dep,d)).min().orElse(1000);double value=distance*(.7+.6*random.nextDouble());if(value>score){chosen=dep;score=value;}}
            if(chosen==null)return null;zones.get(empty).add(chosen);used.add(chosen);
        }
        Set<String> remaining=new TreeSet<>(values.keySet());remaining.removeAll(used);
        while(!remaining.isEmpty()){int chosenZone=-1;String chosenDep=null;double best=Double.POSITIVE_INFINITY;
            for(int i=0;i<k;i++){Set<String> frontier=new TreeSet<>();for(String dep:zones.get(i))frontier.addAll(graph.get(dep));frontier.retainAll(remaining);double[] load=total(zones.get(i),values);
                for(String dep:frontier){double score=0;for(int m=0;m<3;m++){double ratio=(load[m]+values.get(dep)[m])/Math.max(targets[m],1);score+=weights[m]*(ratio*ratio+3*Math.pow(Math.max(0,ratio-1),2));}
                    double[] c=center(zones.get(i));var g=geo.departments().get(dep);score+=.12*Geography.km(c[0],c[1],g.longitude(),g.latitude())/1000;
                    score+=random.nextDouble()*.035;if(score<best){best=score;chosenZone=i;chosenDep=dep;}}
            }
            if(chosenDep==null)return null;zones.get(chosenZone).add(chosenDep);remaining.remove(chosenDep);
        }
        return zones;
    }
    private void improve(List<Set<String>> zones,Map<String,double[]> values,Map<String,Set<String>> graph,double[] targets,double[] weights,double geography,Map<String,Integer> locks){
        double current=objective(zones,values,targets,weights,geography);
        for(int pass=0;pass<80;pass++){double best=current;int a=-1,b=-1;String move=null,swap=null;
            for(int i=0;i<zones.size();i++)for(String dep:new ArrayList<>(zones.get(i))){if(locks.containsKey(dep))continue;
                for(int j=0;j<zones.size();j++){if(i==j||Collections.disjoint(graph.get(dep),zones.get(j)))continue;
                    if(zones.get(i).size()>1){zones.get(i).remove(dep);zones.get(j).add(dep);
                        if(connected(zones.get(i),graph)){double score=objective(zones,values,targets,weights,geography);if(score<best-1e-9){best=score;a=i;b=j;move=dep;swap=null;}}
                        zones.get(j).remove(dep);zones.get(i).add(dep);}
                    for(String other:new ArrayList<>(zones.get(j))){if(locks.containsKey(other)||Collections.disjoint(graph.get(other),zones.get(i)))continue;
                        zones.get(i).remove(dep);zones.get(j).remove(other);zones.get(i).add(other);zones.get(j).add(dep);
                        if(connected(zones.get(i),graph)&&connected(zones.get(j),graph)){double score=objective(zones,values,targets,weights,geography);if(score<best-1e-9){best=score;a=i;b=j;move=dep;swap=other;}}
                        zones.get(i).remove(other);zones.get(j).remove(dep);zones.get(i).add(dep);zones.get(j).add(other);
                    }
                }
            }
            if(move==null)break;zones.get(a).remove(move);zones.get(b).add(move);if(swap!=null){zones.get(b).remove(swap);zones.get(a).add(swap);}current=best;
        }
    }
    private double objective(List<Set<String>> zones,Map<String,double[]> values,double[] targets,double[] weights,double geography){double score=0,worst=0;
        for(Set<String> zone:zones){double[] load=total(zone,values);for(int m=0;m<3;m++){double diff=deviation(load[m],targets[m]);score+=weights[m]*diff*diff;worst=Math.max(worst,Math.abs(diff));}
            if(geography>0){double[] c=center(zone);double spread=0;for(String dep:zone){var d=geo.departments().get(dep);spread+=Math.pow(Geography.km(c[0],c[1],d.longitude(),d.latitude())/1000,2);}score+=geography*spread/zone.size();}}
        return score/zones.size()+.35*worst*worst;
    }
    static double deviation(double value,double target){return target==0?0:(value-target)/target;}
    static double[] total(Set<String> zone,Map<String,double[]> values){double[] t=new double[3];for(String d:zone)for(int m=0;m<3;m++)t[m]+=values.get(d)[m];return t;}
    private double[] center(Set<String> zone){double x=0,y=0;for(String dep:zone){var g=geo.departments().get(dep);x+=g.longitude();y+=g.latitude();}return new double[]{x/zone.size(),y/zone.size()};}
    private double distance(String a,String b){var x=geo.departments().get(a);var y=geo.departments().get(b);return Geography.km(x.longitude(),x.latitude(),y.longitude(),y.latitude());}
    static int firstEmpty(List<Set<String>> zones){for(int i=0;i<zones.size();i++)if(zones.get(i).isEmpty())return i;return -1;}
    static boolean adjacent(Set<String> a,Set<String> b,Map<String,Set<String>> graph){return a.stream().anyMatch(d->!Collections.disjoint(graph.get(d),b));}
    public static boolean connected(Set<String> zone,Map<String,Set<String>> graph){if(zone.isEmpty())return false;Set<String> seen=new HashSet<>();ArrayDeque<String> queue=new ArrayDeque<>();queue.add(zone.iterator().next());
        while(!queue.isEmpty()){String d=queue.remove();if(!seen.add(d))continue;for(String n:graph.getOrDefault(d,Set.of()))if(zone.contains(n)&&!seen.contains(n))queue.add(n);}return seen.size()==zone.size();}
    static List<Set<String>> components(Map<String,Set<String>> graph){Set<String> remaining=new TreeSet<>(graph.keySet());List<Set<String>> result=new ArrayList<>();while(!remaining.isEmpty()){
        Set<String> seen=new TreeSet<>();ArrayDeque<String> q=new ArrayDeque<>();q.add(remaining.iterator().next());while(!q.isEmpty()){String d=q.remove();if(!seen.add(d))continue;graph.get(d).stream().filter(n->!seen.contains(n)).forEach(q::add);}remaining.removeAll(seen);result.add(seen);}return result;}
    static List<Set<String>> copy(List<Set<String>> zones){return zones.stream().map(z->(Set<String>)new TreeSet<>(z)).collect(Collectors.toCollection(ArrayList::new));}
    static double cv(List<double[]> loads,int m){double avg=loads.stream().mapToDouble(v->v[m]).average().orElse(0);return avg==0?0:Math.sqrt(loads.stream().mapToDouble(v->Math.pow(v[m]-avg,2)).average().orElse(0))/Math.abs(avg);}
}
