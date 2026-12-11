package fr.sectoris.infrastructure;

import com.fasterxml.jackson.databind.*;
import fr.sectoris.domain.Models.Department;
import org.locationtech.jts.geom.*;
import org.locationtech.jts.io.geojson.GeoJsonReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.nio.file.*;
import java.util.*;

@Component
public class Geography {
    private final Map<String,Department> departments = new TreeMap<>();
    private final Map<String,Geometry> shapes = new TreeMap<>();
    private final JsonNode geojson;
    public Geography(ObjectMapper mapper, @Value("${sectoris.geography}") String path) throws Exception {
        geojson = mapper.readTree(Files.readString(Path.of(path)));
        GeoJsonReader reader = new GeoJsonReader();
        for (JsonNode feature : geojson.path("features")) {
            String code = feature.path("properties").path("code").asText();
            Geometry g = reader.read(feature.path("geometry").toString());
            if (!g.isValid()) g = g.buffer(0);
            shapes.put(code, g);
            Point p = g.getInteriorPoint();
            departments.put(code, new Department(code, feature.path("properties").path("nom").asText(), p.getX(), p.getY(), new TreeSet<>()));
        }
        var codes = new ArrayList<>(departments.keySet());
        for (int i=0;i<codes.size();i++) for(int j=i+1;j<codes.size();j++) {
            String a=codes.get(i), b=codes.get(j);
            Geometry x=shapes.get(a), y=shapes.get(b);
            if (!x.getEnvelopeInternal().intersects(y.getEnvelopeInternal())) continue;
            if (x.getBoundary().intersection(y.getBoundary()).getLength()>0.00001) {
                departments.get(a).neighbors().add(b); departments.get(b).neighbors().add(a);
            }
        }
    }
    public JsonNode geojson() { return geojson; }
    public Map<String,Department> departments() { return Collections.unmodifiableMap(departments); }
    public boolean contains(String code) { return departments.containsKey(code); }
    public double[] simulatedPoint(String department, String seed) {
        Geometry g=shapes.get(department); Point center=g.getInteriorPoint(); Envelope e=g.getEnvelopeInternal();
        Random r=new Random(seed.hashCode()*31L+2025);
        for(int i=0;i<400;i++) {
            double x=center.getX()+(r.nextDouble()-.5)*e.getWidth()*.35;
            double y=center.getY()+(r.nextDouble()-.5)*e.getHeight()*.35;
            if(g.contains(g.getFactory().createPoint(new Coordinate(x,y)))) return new double[]{x,y};
        }
        return new double[]{center.getX(),center.getY()};
    }
    public Map<String,Set<String>> graph(Set<String> codes, boolean corsica) {
        Map<String,Set<String>> graph=new TreeMap<>();
        for(String code:codes) { Set<String> n=new TreeSet<>(departments.get(code).neighbors()); n.retainAll(codes); graph.put(code,n); }
        if(corsica) for(String island:List.of("2A","2B")) for(String coast:List.of("06","83")) {
            if(graph.containsKey(island)&&graph.containsKey(coast)) {graph.get(island).add(coast);graph.get(coast).add(island);}
        }
        return graph;
    }
    public static double km(double lon1,double lat1,double lon2,double lat2) {
        double p=Math.PI/180, a=Math.pow(Math.sin((lat2-lat1)*p/2),2)+Math.cos(lat1*p)*Math.cos(lat2*p)*Math.pow(Math.sin((lon2-lon1)*p/2),2);
        return 6371*2*Math.atan2(Math.sqrt(a),Math.sqrt(Math.max(0,1-a)));
    }
}
