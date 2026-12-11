package fr.sectoris.application;

import fr.sectoris.domain.Models.*;
import fr.sectoris.infrastructure.*;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.stream.*;

@Service
public class HierarchyService {
    private final DataService data;private final Geography geo;private final RepresentativeService representatives;private final ClientGeography positions;private final ProximitySectorizer proximitySolver;
    public HierarchyService(DataService data,Geography geo,RepresentativeService representatives,ClientGeography positions,ProximitySectorizer proximitySolver){this.data=data;this.geo=geo;this.representatives=representatives;this.positions=positions;this.proximitySolver=proximitySolver;}
    private record Unit(String key,String department,List<Client> clients,double[] values) {}
    private record Partition(List<List<Client>> groups,double score) {}

    public Scenario rebuild(Scenario base,HierarchyRequest request){
        if(!base.datasetId().equals(data.dataset().id()))throw new IllegalArgumentException("Rechargez le classeur source de cette simulation.");
        List<Representative> team=representatives.normalize(request.team()==null?representatives.all():request.team());
        if(team.size()<base.sectors().size())throw new IllegalArgumentException("Il faut au moins un commercial par grand secteur.");
        ProximityOptions proximity=request.proximity()==null?base.parameters().proximity():request.proximity();if(proximity!=null)proximity.validate();
        OptimizationRequest parameters=base.parameters().hierarchy(request.allowDepartmentSharing(),proximity);boolean anchored=parameters.proximity()!=null;
        List<Client> clients=selected(parameters);Map<String,List<Client>> bySector=clients.stream().collect(Collectors.groupingBy(c->base.assignment().get(c.department())));
        int[] counts=allocate(base.sectors(),team.size(),request.allowDepartmentSharing(),request.subsectorCounts(),parameters);
        Map<String,List<Representative>> parentTeams=anchored&&(request.subsectorCounts()==null||request.subsectorCounts().isEmpty())?homeTeams(base,team,bySector):parentTeams(base.sectors(),counts,team,clients,base.assignment());
        if(anchored)for(int i=0;i<counts.length;i++)counts[i]=parentTeams.get(base.sectors().get(i).id()).size();
        List<SubSector> children=new ArrayList<>();Map<String,String> assignment=new TreeMap<>();List<String> warnings=new ArrayList<>();List<ParentBalance> balances=new ArrayList<>();
        double capacity=parameters.etpCapacity()>0?parameters.etpCapacity():949;
        for(int index=0;index<base.sectors().size();index++){
            Sector parent=base.sectors().get(index);List<Client> rows=bySector.getOrDefault(parent.id(),List.of());int k=counts[index];
            List<Unit> units=units(rows,k,request.allowDepartmentSharing(),parameters);
            Map<String,Set<String>> graph=geo.graph(new TreeSet<>(parent.departments()),parameters.connectCorsica());
            double[] target={parent.metrics().ca()/k,parent.metrics().visits()/k,(double)parent.metrics().clients()/k};
            double weightSum=parameters.caWeight()+parameters.visitsWeight()+parameters.clientsWeight();double[] weights={parameters.caWeight()/weightSum,parameters.visitsWeight()/weightSum,parameters.clientsWeight()/weightSum};
            Partition best=anchored?new Partition(proximitySolver.solve(parent.name(),rows,parentTeams.get(parent.id()),parameters,graph),0):null;
            for(int start=0;!anchored&&start<Math.min(parameters.starts(),12);start++){
                Partition candidate=partition(units,k,graph,target,weights,parameters.geographyWeight(),new Random(parameters.seed()+index*100003L+start*7919L),parentTeams.get(parent.id()));
                if(candidate!=null&&(best==null||candidate.score()<best.score()))best=candidate;
            }
            if(best==null)throw new IllegalArgumentException("Impossible de subdiviser "+parent.name()+" avec ce nombre de sous-secteurs.");
            List<double[]> loads=new ArrayList<>();double worst=0;
            for(int j=0;j<k;j++){
                List<Client> group=best.groups().get(j);String id=parent.id()+"-SS"+String.format("%02d",j+1);Metrics metrics=DataService.metrics(group,capacity);
                List<String> deps=group.stream().map(Client::department).distinct().sorted().toList();double[] center=anchored?postalCenter(group):center(group);
                double ca=Optimizer.deviation(metrics.ca(),target[0]),visits=Optimizer.deviation(metrics.visits(),target[1]),stores=Optimizer.deviation(metrics.clients(),target[2]);
                worst=Math.max(worst,Math.max(Math.abs(ca),Math.max(Math.abs(visits),Math.abs(stores))));loads.add(new double[]{metrics.ca(),metrics.visits(),metrics.clients()});
                group.forEach(c->assignment.put(c.id(),id));
                SubSector child=new SubSector(id,parent.id(),"Sous-secteur "+String.format("%02d",j+1),deps,metrics,ca,visits,stores,Optimizer.connected(new HashSet<>(deps),graph),center[0],center[1],null,"Non affecté",0,layers(group,id,capacity),departmentDetails(group,capacity,parameters.divisionColumn()),anchored?"REPRESENTATIVE_PROXIMITY":request.allowDepartmentSharing()?"POSTAL_CLIENT_GROUPS":"WHOLE_DEPARTMENTS");
                if(anchored){Representative rep=parentTeams.get(parent.id()).get(j);child=withMetrics(withRepresentative(child,rep),positions.metrics(group,rep,parentTeams.get(parent.id()),parameters.proximity()));}
                children.add(child);
            }
            balances.add(new ParentBalance(parent.id(),k,Optimizer.cv(loads,0),Optimizer.cv(loads,1),Optimizer.cv(loads,2),worst,worst<=parameters.tolerance()));
            for(int m=0;m<3;m++){final int metric=m;double max=units.stream().mapToDouble(u->u.values()[metric]).max().orElse(0);if(target[m]>0&&max>target[m]*(1+parameters.tolerance()))warnings.add(parent.name()+" : une unité indivisible dépasse la cible "+List.of("CANF","visites","magasins").get(m)+". Consultez les écarts des sous-secteurs.");}
        }
        if(!anchored){List<SubSector> assignedChildren=new ArrayList<>();for(Sector parent:base.sectors()){List<SubSector> local=children.stream().filter(c->c.parentId().equals(parent.id())).toList();assignedChildren.addAll(assign(local,parentTeams.get(parent.id()),bySector.get(parent.id()),assignment));}children=assignedChildren;}
        if(assignment.size()!=clients.size())throw new IllegalStateException("La subdivision ne conserve pas le périmètre client.");
        if(balances.stream().anyMatch(b->!b.withinTolerance()))warnings.add("La tolérance n'est pas atteinte dans tous les secteurs. Les écarts locaux sont affichés pour chaque sous-secteur.");
        if(children.stream().anyMatch(c->c.metrics().etp()>1))warnings.add("Certains sous-secteurs dépassent 1 ETP à "+Math.round(capacity)+" visites/an.");
        if(anchored){int fallback=children.stream().mapToInt(c->c.proximityMetrics().departmentClients()).sum();if(fallback>0)warnings.add(fallback+" clients sans centre postal connu : distance estimée au niveau du département.");if(children.stream().anyMatch(c->!c.connected()))warnings.add("Certains supports départementaux sont discontinus. Les contraintes de proximité restent respectées ; les frontières réelles des portefeuilles ne sont pas connues.");}
        if(request.allowDepartmentSharing())warnings.add("Départements partagés entre sous-secteurs : les portefeuilles sont répartis par codes postaux et groupes clients. Les contours intradépartementaux et les trajets ne sont pas connus ; la carte affiche le sous-secteur dominant et les parts de portefeuille.");
        List<double[]> loads=children.stream().map(c->new double[]{c.metrics().ca(),c.metrics().visits(),c.metrics().clients()}).toList();double[] global={clients.stream().mapToDouble(Client::ca).sum()/children.size(),clients.stream().mapToDouble(Client::visits).sum()/children.size(),(double)clients.size()/children.size()};
        double globalWorst=loads.stream().mapToDouble(v->Math.max(Math.abs(Optimizer.deviation(v[0],global[0])),Math.max(Math.abs(Optimizer.deviation(v[1],global[1])),Math.abs(Optimizer.deviation(v[2],global[2]))))).max().orElse(0);
        HierarchyQuality quality=new HierarchyQuality(team.size(),team.size(),children.size(),Optimizer.cv(loads,0),Optimizer.cv(loads,1),Optimizer.cv(loads,2),globalWorst,List.copyOf(balances),List.copyOf(warnings));
        List<SubSector> finalChildren=children;List<Sector> parents=base.sectors().stream().map(s->new Sector(s.id(),s.name(),s.departments(),s.metrics(),s.caDeviation(),s.visitsDeviation(),s.clientsDeviation(),s.connected(),s.longitude(),s.latitude(),null,finalChildren.stream().filter(c->c.parentId().equals(s.id())).count()+" commerciaux",0)).toList();
        Quality old=base.quality();Quality parentQuality=new Quality(old.caCv(),old.visitsCv(),old.clientsCv(),old.worstDeviation(),old.withinTolerance(),old.objective(),old.starts(),old.durationMs(),old.warnings().stream().filter(w->!w.startsWith("La charge dépasse 1 ETP")&&!w.startsWith("Effectif insuffisant")).toList(),old.baselineCaCv(),old.baselineVisitsCv(),old.baselineClientsCv());
        return new Scenario(base.id(),base.datasetId(),base.name(),base.createdAt(),parameters,parents,base.assignment(),parentQuality,team,children,assignment,quality);
    }
    private Map<String,List<Representative>> homeTeams(Scenario base,List<Representative> team,Map<String,List<Client>> rows){
        Map<String,List<Representative>> result=new LinkedHashMap<>();base.sectors().forEach(s->result.put(s.id(),new ArrayList<>()));
        for(Representative rep:team){String parent=base.assignment().get(rep.department());if(parent==null)parent=base.sectors().stream().min(Comparator.comparingDouble(s->rows.get(s.id()).stream().mapToDouble(c->positions.distance(c,rep)).min().orElse(Double.POSITIVE_INFINITY))).orElseThrow().id();result.get(parent).add(rep);}
        for(Sector empty:base.sectors())if(result.get(empty.id()).isEmpty()){
            Representative closest=team.stream().filter(r->result.values().stream().anyMatch(local->local.size()>1&&local.contains(r))).min(Comparator.comparingDouble(r->rows.get(empty.id()).stream().mapToDouble(c->positions.distance(c,r)).min().orElse(Double.POSITIVE_INFINITY))).orElseThrow();result.values().forEach(local->local.remove(closest));result.get(empty.id()).add(closest);
        }
        for(Sector parent:base.sectors())if(result.get(parent.id()).size()>rows.get(parent.id()).size())throw new IllegalArgumentException(parent.name()+" : plus de commerciaux que de clients. Adaptez l'équipe ou les nombres de sous-secteurs.");
        return result;
    }
    private double[] postalCenter(List<Client> rows){return new double[]{rows.stream().mapToDouble(c->positions.locate(c).longitude()).average().orElse(0),rows.stream().mapToDouble(c->positions.locate(c).latitude()).average().orElse(0)};}
    private SubSector withMetrics(SubSector c,ProximityMetrics metrics){return new SubSector(c.id(),c.parentId(),c.name(),c.departments(),c.metrics(),c.caDeviation(),c.visitsDeviation(),c.clientsDeviation(),c.connected(),c.longitude(),c.latitude(),c.representativeId(),c.representativeName(),c.representativeDistanceKm(),c.layers(),c.departmentDetails(),c.unitMode(),metrics);}
    public List<Client> selected(OptimizationRequest p){return data.dataset().clients().stream().filter(c->!p.takeOnly()||ExcelImporter.key(c.status()).equals("prendre")).filter(c->p.departments()==null||p.departments().isEmpty()||p.departments().contains(c.department())).filter(c->p.nationalLayers()==null||p.nationalLayers().isEmpty()||p.nationalLayers().contains(c.nationalLayer())).filter(c->p.regionalLayers()==null||p.regionalLayers().isEmpty()||p.regionalLayers().contains(c.regionalLayer())).toList();}

    private int[] allocate(List<Sector> sectors,int total,boolean sharing,Map<String,Integer> requested,OptimizationRequest parameters){
        int n=sectors.size();int[] counts=new int[n],capacity=new int[n];double[] quota=new double[n];double clients=sectors.stream().mapToInt(s->s.metrics().clients()).sum(),ca=sectors.stream().mapToDouble(s->s.metrics().ca()).sum(),visits=sectors.stream().mapToDouble(s->s.metrics().visits()).sum();
        double weightSum=parameters.caWeight()+parameters.visitsWeight()+parameters.clientsWeight();
        for(int i=0;i<n;i++){Sector s=sectors.get(i);counts[i]=1;capacity[i]=sharing?s.metrics().clients():s.departments().size();quota[i]=total*(parameters.caWeight()*s.metrics().ca()/Math.max(ca,1)+parameters.visitsWeight()*s.metrics().visits()/Math.max(visits,1)+parameters.clientsWeight()*s.metrics().clients()/clients)/weightSum;}
        if(Arrays.stream(capacity).sum()<total)throw new IllegalArgumentException("Il y a plus de commerciaux que d'unités disponibles. Autorisez le partage des départements ou réduisez l'équipe.");
        if(requested!=null&&!requested.isEmpty()){
            Set<String> valid=sectors.stream().map(Sector::id).collect(Collectors.toSet());if(!valid.equals(requested.keySet()))throw new IllegalArgumentException("Renseignez le nombre de sous-secteurs pour chaque grand secteur.");
            for(int i=0;i<n;i++){Integer value=requested.get(sectors.get(i).id());if(value==null||value<1||value>capacity[i])throw new IllegalArgumentException("Nombre de sous-secteurs invalide pour "+sectors.get(i).name());counts[i]=value;}
            if(Arrays.stream(counts).sum()!=total)throw new IllegalArgumentException("Le total des sous-secteurs doit correspondre à l'effectif de l'équipe ("+total+").");return counts;
        }
        for(int filled=n;filled<total;filled++){int chosen=-1;double best=Double.NEGATIVE_INFINITY;for(int i=0;i<n;i++)if(counts[i]<capacity[i]){double benefit=Math.pow(counts[i]-quota[i],2)-Math.pow(counts[i]+1-quota[i],2);if(benefit>best){best=benefit;chosen=i;}}if(chosen<0)throw new IllegalArgumentException("Effectif impossible à répartir.");counts[chosen]++;}return counts;
    }
    private List<Unit> units(List<Client> clients,int k,boolean sharing,OptimizationRequest p){
        Map<String,List<Client>> groups=clients.stream().collect(Collectors.groupingBy(c->sharing?c.department()+"/"+(c.postalCode().isBlank()?c.id():c.postalCode()):c.department(),TreeMap::new,Collectors.toList()));
        double[] target={clients.stream().mapToDouble(Client::ca).sum()/k,clients.stream().mapToDouble(Client::visits).sum()/k,(double)clients.size()/k};List<Unit> units=new ArrayList<>();
        groups.forEach((key,rows)->{
            Metrics m=DataService.metrics(rows,949);double ratio=Math.max(m.ca()/Math.max(target[0],1),Math.max(m.visits()/Math.max(target[1],1),m.clients()/Math.max(target[2],1)));
            int chunks=sharing?Math.min(rows.size(),Math.max(1,(int)Math.ceil(ratio/.35))):1;List<List<Client>> pieces=new ArrayList<>();double[][] loads=new double[chunks][3];for(int i=0;i<chunks;i++)pieces.add(new ArrayList<>());
            for(Client c:rows.stream().sorted(Comparator.comparingDouble(Client::ca).reversed().thenComparing(Client::id)).toList()){int chosen=0;double best=Double.POSITIVE_INFINITY;for(int i=0;i<chunks;i++){double score=loads[i][0]/Math.max(target[0],1)+loads[i][1]/Math.max(target[1],1)+loads[i][2]/Math.max(target[2],1);if(score<best){best=score;chosen=i;}}pieces.get(chosen).add(c);loads[chosen][0]+=c.ca();loads[chosen][1]+=c.visits();loads[chosen][2]++;}
            for(int i=0;i<pieces.size();i++)if(!pieces.get(i).isEmpty()){List<Client> piece=pieces.get(i);Metrics metric=DataService.metrics(piece,949);units.add(new Unit(key+"/"+i,piece.get(0).department(),piece,new double[]{metric.ca(),metric.visits(),metric.clients()}));}
        });
        while(units.size()<k){Unit largest=units.stream().filter(u->u.clients().size()>1).max(Comparator.comparingInt(u->u.clients().size())).orElseThrow(()->new IllegalArgumentException("Pas assez de clients pour créer les sous-secteurs."));units.remove(largest);int half=largest.clients().size()/2;for(int i=0;i<2;i++){List<Client> rows=largest.clients().subList(i==0?0:half,i==0?half:largest.clients().size());Metrics m=DataService.metrics(rows,949);units.add(new Unit(largest.key()+"/split"+i,largest.department(),rows,new double[]{m.ca(),m.visits(),m.clients()}));}}
        return units;
    }
    private Partition partition(List<Unit> units,int k,Map<String,Set<String>> graph,double[] target,double[] weights,double geography,Random random,List<Representative> team){
        int n=units.size();int[] owners=new int[n];Arrays.fill(owners,-1);double[][] loads=new double[k][3];List<Map<String,Integer>> support=new ArrayList<>();for(int z=0;z<k;z++)support.add(new TreeMap<>());double[][] anchors=new double[k][2];for(int z=0;z<k;z++){anchors[z][0]=team.get(z).longitude();anchors[z][1]=team.get(z).latitude();}
        Set<Integer> seeded=new HashSet<>();
        for(int z=0;z<k;z++){int chosen=-1;double best=Double.POSITIVE_INFINITY;for(int u=0;u<n;u++)if(!seeded.contains(u)){double score=distance(units.get(u).department(),anchors[z])*(.8+.4*random.nextDouble())+random.nextDouble()*2;if(score<best){best=score;chosen=u;}}
            seeded.add(chosen);owners[chosen]=z;add(loads[z],units.get(chosen).values(),1);support.get(z).merge(units.get(chosen).department(),1,Integer::sum);}
        List<Integer> order=IntStream.range(0,n).boxed().sorted(Comparator.<Integer>comparingDouble(u->magnitude(units.get(u).values(),target,weights)).reversed().thenComparing(u->units.get(u).key())).toList();int left=n-k;
        while(left>0){boolean changed=false;for(int u:order)if(owners[u]<0){Unit unit=units.get(u);int chosen=-1;double best=Double.POSITIVE_INFINITY;for(int z=0;z<k;z++)if(touches(unit.department(),support.get(z),graph)){double score=0;for(int m=0;m<3;m++){double ratio=(loads[z][m]+unit.values()[m])/Math.max(Math.abs(target[m]),1);score+=weights[m]*(ratio*ratio+3*Math.pow(Math.max(0,ratio-1),2));}score+=geography*.08*Math.pow(distance(unit.department(),anchors[z])/250,2)+random.nextDouble()*.001;if(score<best){best=score;chosen=z;}}if(chosen>=0){owners[u]=chosen;add(loads[chosen],unit.values(),1);support.get(chosen).merge(unit.department(),1,Integer::sum);left--;changed=true;}}
            if(!changed)return null;
        }
        double totalClients=units.stream().mapToDouble(v->v.values()[2]).sum();double current=score(loads,target,weights)+geography*spread(units,owners,anchors);List<Integer> shuffled=new ArrayList<>(order);
        for(int pass=0;pass<18;pass++){Collections.shuffle(shuffled,random);int changes=0;
            for(int u:shuffled){int from=owners[u];Unit unit=units.get(u);if(loads[from][2]<=unit.values()[2])continue;Map<String,Integer> original=support.get(from);boolean drops=original.get(unit.department())==1;
                if(drops){original.remove(unit.department());boolean valid=Optimizer.connected(original.keySet(),graph);original.put(unit.department(),1);if(!valid)continue;}
                int chosen=-1;double best=current;double balanceBefore=score(loads,target,weights);
                for(int to=0;to<k;to++)if(to!=from&&touches(unit.department(),support.get(to),graph)){
                    add(loads[from],unit.values(),-1);add(loads[to],unit.values(),1);double delta=geography*unit.values()[2]/totalClients*(Math.pow(distance(unit.department(),anchors[to])/1000,2)-Math.pow(distance(unit.department(),anchors[from])/1000,2));
                    double candidate=score(loads,target,weights)+(current-balanceBefore)+delta;
                    add(loads[from],unit.values(),1);add(loads[to],unit.values(),-1);if(candidate<best-1e-10){best=candidate;chosen=to;}}
                if(chosen>=0){add(loads[from],unit.values(),-1);add(loads[chosen],unit.values(),1);original.compute(unit.department(),(d,count)->count==1?null:count-1);support.get(chosen).merge(unit.department(),1,Integer::sum);owners[u]=chosen;current=best;changes++;}
            }
            if(changes==0)break;
        }
        List<List<Client>> groups=new ArrayList<>();for(int z=0;z<k;z++)groups.add(new ArrayList<>());for(int u=0;u<n;u++)groups.get(owners[u]).addAll(units.get(u).clients());return new Partition(groups,current);
    }
    private static void add(double[] a,double[] b,int sign){for(int m=0;m<3;m++)a[m]+=sign*b[m];}
    private static double magnitude(double[] values,double[] target,double[] weights){double result=0;for(int m=0;m<3;m++)result+=weights[m]*values[m]/Math.max(Math.abs(target[m]),1);return result;}
    private static double score(double[][] loads,double[] target,double[] weights){double result=0,worst=0;for(double[] load:loads)for(int m=0;m<3;m++){double delta=Optimizer.deviation(load[m],target[m]);result+=weights[m]*delta*delta;worst=Math.max(worst,Math.abs(delta));}return result/loads.length+.35*worst*worst;}
    private boolean touches(String dep,Map<String,Integer> support,Map<String,Set<String>> graph){return support.containsKey(dep)||!Collections.disjoint(support.keySet(),graph.getOrDefault(dep,Set.of()));}
    private double distance(String department,double[] point){var d=geo.departments().get(department);return Geography.km(d.longitude(),d.latitude(),point[0],point[1]);}
    private Map<String,List<Representative>> parentTeams(List<Sector> parents,int[] counts,List<Representative> team,List<Client> clients,Map<String,String> assignment){
        Map<String,Map<String,Integer>> retained=new HashMap<>();for(Client c:clients)retained.computeIfAbsent(assignment.get(c.department()),id->new HashMap<>()).merge(c.commercial(),1,Integer::sum);
        List<Sector> slots=new ArrayList<>();for(int i=0;i<parents.size();i++)for(int j=0;j<counts[i];j++)slots.add(parents.get(i));
        Map<String,String> originalNames=originalNames();
        double[][] cost=new double[slots.size()][team.size()];for(int i=0;i<slots.size();i++)for(int j=0;j<team.size();j++){Sector s=slots.get(i);Representative r=team.get(j);cost[i][j]=Geography.km(s.longitude(),s.latitude(),r.longitude(),r.latitude())+50*(1-(double)retained.get(s.id()).getOrDefault(originalNames.getOrDefault(r.id(),r.name()),0)/s.metrics().clients());}
        int[] chosen=RepresentativeAssignment.hungarian(cost);Map<String,List<Representative>> result=new LinkedHashMap<>();for(int i=0;i<slots.size();i++)result.computeIfAbsent(slots.get(i).id(),id->new ArrayList<>()).add(team.get(chosen[i]));return result;
    }
    private double spread(List<Unit> units,int[] owners,double[][] anchors){double sum=0,total=0;for(int i=0;i<units.size();i++){Unit u=units.get(i);total+=u.values()[2];sum+=u.values()[2]*Math.pow(distance(u.department(),anchors[owners[i]])/1000,2);}return sum/total;}
    private double[] center(List<Client> rows){double x=0,y=0;for(Client c:rows){var d=geo.departments().get(c.department());x+=d.longitude();y+=d.latitude();}return new double[]{x/rows.size(),y/rows.size()};}
    private List<LayerSummary> layers(List<Client> rows,String id,double capacity){Set<String> labels=new TreeSet<>(rows.stream().map(Client::nationalLayer).toList());labels.addAll(rows.stream().map(Client::regionalLayer).toList());return labels.stream().map(l->new LayerSummary(id,l,DataService.metrics(rows.stream().filter(c->c.nationalLayer().equals(l)).toList(),capacity),DataService.metrics(rows.stream().filter(c->c.regionalLayer().equals(l)).toList(),capacity))).toList();}
    private List<DepartmentSummary> departmentDetails(List<Client> clients,double capacity,String column){Map<String,List<Client>> groups=clients.stream().collect(Collectors.groupingBy(Client::department,TreeMap::new,Collectors.toList()));return groups.entrySet().stream().map(e->{var g=geo.departments().get(e.getKey());var rows=e.getValue();return new DepartmentSummary(e.getKey(),g.name(),DataService.dominant(rows,c->c.divisions().getOrDefault(column,"Non renseigné")),DataService.distinct(rows,c->c.divisions().getOrDefault(column,"Non renseigné")),DataService.dominant(rows,Client::adminRegion),DataService.metrics(rows,capacity),DataService.distinct(rows,Client::commercial).size(),DataService.counts(rows,Client::nationalLayer),DataService.counts(rows,Client::regionalLayer));}).toList();}
    private List<SubSector> assign(List<SubSector> children,List<Representative> team,List<Client> clients,Map<String,String> clientAssignment){
        Map<String,Map<String,Integer>> retained=new HashMap<>();for(Client c:clients)retained.computeIfAbsent(clientAssignment.get(c.id()),id->new HashMap<>()).merge(c.commercial(),1,Integer::sum);
        Map<String,String> originalNames=originalNames();
        double[][] cost=new double[children.size()][team.size()];for(int i=0;i<children.size();i++)for(int j=0;j<team.size();j++){var child=children.get(i);var rep=team.get(j);cost[i][j]=Geography.km(child.longitude(),child.latitude(),rep.longitude(),rep.latitude())+50*(1-(double)retained.get(child.id()).getOrDefault(originalNames.getOrDefault(rep.id(),rep.name()),0)/child.metrics().clients());}
        int[] chosen=RepresentativeAssignment.hungarian(cost);List<SubSector> result=new ArrayList<>();for(int i=0;i<children.size();i++)result.add(withRepresentative(children.get(i),team.get(chosen[i])));return result;
    }
    private Map<String,String> originalNames(){return data.representatives().stream().collect(Collectors.toMap(Representative::id,Representative::name));}
    public SubSector withRepresentative(SubSector c,Representative r){return new SubSector(c.id(),c.parentId(),c.name(),c.departments(),c.metrics(),c.caDeviation(),c.visitsDeviation(),c.clientsDeviation(),c.connected(),c.longitude(),c.latitude(),r.id(),r.name(),Geography.km(c.longitude(),c.latitude(),r.longitude(),r.latitude()),c.layers(),c.departmentDetails(),c.unitMode());}
    public Scenario swap(Scenario scenario,String childId,String repId){
        if(scenario.subsectors().isEmpty())throw new IllegalArgumentException("Cette simulation n'a pas de sous-secteurs.");
        SubSector selected=scenario.subsectors().stream().filter(c->c.id().equals(childId)).findFirst().orElseThrow(()->new IllegalArgumentException("Sous-secteur inconnu."));
        Representative rep=scenario.team().stream().filter(r->r.id().equals(repId)).findFirst().orElseThrow(()->new IllegalArgumentException("Commercial absent de l'équipe de simulation."));
        Representative previous=scenario.team().stream().filter(r->r.id().equals(selected.representativeId())).findFirst().orElseThrow();ProximityOptions options=scenario.parameters().proximity();
        if(options!=null&&scenario.subsectors().stream().anyMatch(c->c.representativeId().equals(repId)&&!c.parentId().equals(selected.parentId())))throw new IllegalArgumentException("Le commercial doit rester dans son secteur parent. Modifiez l'équipe puis rééquilibrez pour changer cette répartition.");
        List<SubSector> children=new ArrayList<>();
        for(SubSector c:scenario.subsectors()){
            Representative assigned=c.id().equals(childId)?rep:c.representativeId().equals(repId)?previous:null;SubSector changed=assigned==null?c:withRepresentative(c,assigned);
            if(assigned!=null&&options!=null){var localIds=scenario.subsectors().stream().filter(child->child.parentId().equals(c.parentId())).map(SubSector::representativeId).toList();var local=scenario.team().stream().filter(r->localIds.contains(r.id())).toList();var rows=data.dataset().clients().stream().filter(client->c.id().equals(scenario.clientAssignment().get(client.id()))).toList();var metrics=positions.metrics(rows,assigned,local,options);if(metrics.violations()>0)throw new IllegalArgumentException("Cet échange placerait "+metrics.violations()+" clients hors des contraintes de proximité. Modifiez l'équipe puis rééquilibrez les sous-secteurs.");changed=withMetrics(changed,metrics);}
            children.add(changed);
        }
        return new Scenario(scenario.id(),scenario.datasetId(),scenario.name(),scenario.createdAt(),scenario.parameters(),scenario.sectors(),scenario.assignment(),scenario.quality(),scenario.team(),children,scenario.clientAssignment(),scenario.hierarchyQuality());
    }
}
