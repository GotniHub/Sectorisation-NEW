package fr.sectoris.application;

import fr.sectoris.domain.Models.*;
import org.springframework.stereotype.Service;
import java.util.*;

/** Capacitated assignment around fixed representatives. Ineligible edges are never used. */
@Service
public class ProximitySectorizer {
    private final ClientGeography positions;
    public ProximitySectorizer(ClientGeography positions){this.positions=positions;}
    public List<List<Client>> solve(String parent,List<Client> rows,List<Representative> team,OptimizationRequest parameters,Map<String,Set<String>> graph){
        var options=parameters.proximity();options.validate();int n=rows.size(),k=team.size();
        double[][] distances=new double[n][k],values=new double[n][3];double[] nearest=new double[n],targets=new double[3];boolean[][] eligible=new boolean[n][k];
        int uncovered=0;double required=0;
        for(int i=0;i<n;i++){
            Client c=rows.get(i);values[i]=new double[]{c.ca(),c.visits(),1};for(int m=0;m<3;m++)targets[m]+=values[i][m];
            nearest[i]=Double.POSITIVE_INFINITY;for(int z=0;z<k;z++){distances[i][z]=positions.distance(c,team.get(z));nearest[i]=Math.min(nearest[i],distances[i][z]);}
            required=Math.max(required,nearest[i]);boolean covered=false;for(int z=0;z<k;z++){eligible[i][z]=options.allows(distances[i][z],nearest[i]);covered|=eligible[i][z];}if(!covered)uncovered++;
        }
        if(uncovered>0)throw new IllegalArgumentException(parent+" : "+uncovered+" clients hors du rayon de "+Math.round(options.maxDistanceKm())+" km. La couverture nécessite au moins "+(int)Math.ceil(required)+" km avec cette équipe. Augmentez le rayon ou adaptez les localisations/commerciaux. Aucun client distant n'a été affecté.");
        double sum=parameters.caWeight()+parameters.visitsWeight()+parameters.clientsWeight();double[] weights={parameters.caWeight()/sum,parameters.visitsWeight()/sum,parameters.clientsWeight()/sum};for(int m=0;m<3;m++)targets[m]/=k;
        double[][] seeds=new double[k][n];for(int z=0;z<k;z++)for(int i=0;i<n;i++)seeds[z][i]=eligible[i][z]?distances[i][z]:1e9;
        int[] seed=RepresentativeAssignment.hungarian(seeds);for(int z=0;z<k;z++)if(seeds[z][seed[z]]>=1e9)throw new IllegalArgumentException(parent+" : impossible d'utiliser tous les commerciaux avec ce rayon et cette marge au plus proche. Augmentez la marge ou modifiez l'équipe.");
        double best=Double.POSITIVE_INFINITY;int[] bestOwners=null;
        for(int start=0;start<Math.min(6,parameters.starts());start++){
            Random random=new Random(parameters.seed()+parent.hashCode()*31L+start*7919L);int[] owners=new int[n];Arrays.fill(owners,-1);double[][] loads=new double[k][3];List<Map<String,Integer>> support=new ArrayList<>();for(int z=0;z<k;z++)support.add(new HashMap<>());
            for(int z=0;z<k;z++){owners[seed[z]]=z;add(loads[z],values[seed[z]],1);support.get(z).merge(rows.get(seed[z]).department(),1,Integer::sum);}
            List<Integer> order=new ArrayList<>();for(int i=0;i<n;i++)order.add(i);double[] priority=new double[n];for(int i=0;i<n;i++){for(int m=0;m<3;m++)priority[i]+=weights[m]*values[i][m]/Math.max(targets[m],1);priority[i]*=1+random.nextDouble()*.1;}
            order.sort(Comparator.<Integer>comparingDouble(i->priority[i]).reversed());double geoScore=0;
            for(int i:order)if(owners[i]<0){int chosen=-1;double lowest=Double.POSITIVE_INFINITY;
                for(int z=0;z<k;z++)if(eligible[i][z]){double before=score(loads,targets,weights);add(loads[z],values[i],1);double candidate=score(loads,targets,weights)-before+(options.distanceWeight()*.1)*penalty(distances[i][z],nearest[i])/n;add(loads[z],values[i],-1);if(candidate<lowest){lowest=candidate;chosen=z;}}
                owners[i]=chosen;add(loads[chosen],values[i],1);support.get(chosen).merge(rows.get(i).department(),1,Integer::sum);
            }
            for(int i=0;i<n;i++)geoScore+=(options.distanceWeight()*.1)*penalty(distances[i][owners[i]],nearest[i])/n;
            double current=score(loads,targets,weights)+geoScore;
            for(int pass=0;pass<16;pass++){
                Collections.shuffle(order,random);int changes=0;
                for(int i:order){int from=owners[i];if(loads[from][2]<=1)continue;String dep=rows.get(i).department();boolean drops=support.get(from).get(dep)==1;
                    if(drops){support.get(from).remove(dep);boolean valid=Optimizer.connected(support.get(from).keySet(),graph);support.get(from).put(dep,1);if(!valid)continue;}
                    double balanceBefore=score(loads,targets,weights);int chosen=-1;double lowest=current;
                    for(int to=0;to<k;to++)if(to!=from&&eligible[i][to]&&touches(dep,support.get(to),graph)){
                        add(loads[from],values[i],-1);add(loads[to],values[i],1);double candidate=score(loads,targets,weights)+current-balanceBefore+(options.distanceWeight()*.1)*(penalty(distances[i][to],nearest[i])-penalty(distances[i][from],nearest[i]))/n;add(loads[from],values[i],1);add(loads[to],values[i],-1);
                        if(candidate<lowest-1e-10){lowest=candidate;chosen=to;}
                    }
                    if(chosen>=0){add(loads[from],values[i],-1);add(loads[chosen],values[i],1);decrement(support.get(from),dep);support.get(chosen).merge(dep,1,Integer::sum);owners[i]=chosen;current=lowest;changes++;}
                }
                // Pair exchanges can improve CANF and visits even when a single move would overload a portfolio.
                for(int attempt=0;attempt<Math.min(n*2,6000);attempt++){
                    int a=random.nextInt(n),b=random.nextInt(n),x=owners[a],y=owners[b];String da=rows.get(a).department(),db=rows.get(b).department();
                    if(x==y||!eligible[a][y]||!eligible[b][x])continue;
                    if(!da.equals(db)&&(support.get(x).get(da)==1||support.get(y).get(db)==1||!touches(db,support.get(x),graph)||!touches(da,support.get(y),graph)))continue;
                    double before=score(loads,targets,weights);add(loads[x],values[a],-1);add(loads[y],values[b],-1);add(loads[x],values[b],1);add(loads[y],values[a],1);
                    double candidate=score(loads,targets,weights)+current-before+(options.distanceWeight()*.1)*(penalty(distances[a][y],nearest[a])+penalty(distances[b][x],nearest[b])-penalty(distances[a][x],nearest[a])-penalty(distances[b][y],nearest[b]))/n;
                    if(candidate<current-1e-10){decrement(support.get(x),da);decrement(support.get(y),db);support.get(x).merge(db,1,Integer::sum);support.get(y).merge(da,1,Integer::sum);owners[a]=y;owners[b]=x;current=candidate;changes++;}
                    else{add(loads[x],values[b],-1);add(loads[y],values[a],-1);add(loads[x],values[a],1);add(loads[y],values[b],1);}
                }
                if(changes==0)break;
            }
            if(current<best){best=current;bestOwners=owners.clone();}
        }
        List<List<Client>> groups=new ArrayList<>();for(int z=0;z<k;z++)groups.add(new ArrayList<>());for(int i=0;i<n;i++){if(!eligible[i][bestOwners[i]])throw new IllegalStateException("Affectation hors proximité.");groups.get(bestOwners[i]).add(rows.get(i));}return groups;
    }
    private static double penalty(double distance,double nearest){return Math.pow((distance-nearest)/100,2)+.1*Math.pow(distance/100,2);}
    private static void add(double[] load,double[] value,int sign){for(int m=0;m<3;m++)load[m]+=sign*value[m];}
    private static void decrement(Map<String,Integer> support,String dep){support.compute(dep,(d,n)->n==1?null:n-1);}
    private static boolean touches(String dep,Map<String,Integer> support,Map<String,Set<String>> graph){return support.containsKey(dep)||!Collections.disjoint(support.keySet(),graph.getOrDefault(dep,Set.of()));}
    private static double score(double[][] loads,double[] targets,double[] weights){double result=0,worst=0;for(double[] load:loads)for(int m=0;m<3;m++){double d=Optimizer.deviation(load[m],targets[m]);result+=weights[m]*d*d;worst=Math.max(worst,Math.abs(d));}return result/loads.length+.35*worst*worst;}
}

