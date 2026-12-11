package fr.sectoris.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import fr.sectoris.domain.Models.*;
import fr.sectoris.infrastructure.Geography;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.stream.*;

@Service
public class ClientGeography {
    private final Map<String,double[]> centers=new HashMap<>();private final Geography geography;
    public ClientGeography(ObjectMapper mapper,Geography geography)throws Exception{
        this.geography=geography;
        try(var input=new ClassPathResource("geography/postal-centers.json").getInputStream()){
            mapper.readTree(input).fields().forEachRemaining(e->centers.put(e.getKey(),new double[]{e.getValue().get(0).asDouble(),e.getValue().get(1).asDouble()}));
        }
    }
    public static String postal(String value){String digits=value==null?"":value.replaceAll("[^0-9]","");return digits.isEmpty()||digits.length()>5?"": "0".repeat(5-digits.length())+digits;}
    public ClientPosition locate(Client c){double[] point=centers.get(c.department()+"/"+postal(c.postalCode()));if(point!=null)return new ClientPosition(point[0],point[1],"POSTAL_ESTIMATE");var d=geography.departments().get(c.department());return new ClientPosition(d.longitude(),d.latitude(),"DEPARTMENT_ESTIMATE");}
    public double distance(Client c,Representative r){var p=locate(c);return Geography.km(p.longitude(),p.latitude(),r.longitude(),r.latitude());}
    public double nearest(Client c,List<Representative> team){return team.stream().mapToDouble(r->distance(c,r)).min().orElse(Double.POSITIVE_INFINITY);}
    public ProximityMetrics metrics(List<Client> clients,Representative rep,List<Representative> local,ProximityOptions options){
        double[] distances=clients.stream().mapToDouble(c->distance(c,rep)).sorted().toArray();double extra=0;int violations=0,postal=0;
        for(Client c:clients){double d=distance(c,rep),near=nearest(c,local);extra=Math.max(extra,d-near);if(options!=null&&!options.allows(d,near))violations++;if(locate(c).precision().equals("POSTAL_ESTIMATE"))postal++;}
        int n=distances.length;return new ProximityMetrics(Arrays.stream(distances).average().orElse(0),n==0?0:distances[Math.max(0,(int)Math.ceil(.95*n)-1)],n==0?0:distances[n-1],extra,violations,postal,n-postal);
    }
    public List<PortfolioPoint> points(List<Client> clients,Scenario s){
        Map<String,List<Client>> groups=clients.stream().filter(c->s.clientAssignment().containsKey(c.id())).collect(Collectors.groupingBy(c->c.department()+"/"+postal(c.postalCode()),TreeMap::new,Collectors.toList()));
        return groups.values().stream().map(rows->{Client c=rows.get(0);var p=locate(c);var shares=rows.stream().collect(Collectors.groupingBy(r->s.clientAssignment().get(r.id()),TreeMap::new,Collectors.toList())).entrySet().stream().map(e->new PortfolioShare(e.getKey(),DataService.metrics(e.getValue(),s.parameters().etpCapacity()>0?s.parameters().etpCapacity():949))).toList();return new PortfolioPoint(c.department(),postal(c.postalCode()),p.longitude(),p.latitude(),p.precision(),shares);}).toList();
    }
}
