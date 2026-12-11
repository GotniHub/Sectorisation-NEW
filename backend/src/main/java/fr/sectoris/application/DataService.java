package fr.sectoris.application;

import fr.sectoris.domain.Models.*;
import fr.sectoris.infrastructure.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import jakarta.annotation.PostConstruct;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

@Service
public class DataService {
    private volatile Dataset dataset;
    private final ExcelImporter importer; private final Geography geography; private final String initialPath; private final Path importedPath;
    private final Optional<PostgresStore> postgres;
    private volatile List<Representative> representatives=List.of();
    public DataService(ExcelImporter importer, Geography geography, @Value("${sectoris.workbook}") String path,
                       @Value("${sectoris.imported-workbook}") String imported, Optional<PostgresStore> postgres) {
        this.importer = importer;
        this.geography = geography;
        this.initialPath = path;
        this.importedPath = Path.of(imported);
        this.postgres = postgres;
    }
    @PostConstruct
    public void init() throws Exception {
        if (postgres.isPresent()) {
            Path temp = Files.createTempFile("sectoris-restore-", ".xlsx");
            try {
                Optional<String> name = postgres.get().restoreWorkbook(temp);
                if (name.isPresent()) activate(importer.read(temp, name.get()));
            } finally {
                Files.deleteIfExists(temp);
            }
            return;
        }
        Path source = Files.exists(importedPath) ? importedPath : Path.of(initialPath);
        if (Files.exists(source)) activate(importer.read(source, source.getFileName().toString()));
    }

    public boolean hasDataset() {
        return dataset != null;
    }

    private Dataset activate(Dataset next) {
        representatives = buildRepresentatives(next);
        dataset = next;
        return next;
    }

    public synchronized Dataset replace(InputStream input,String filename) throws Exception {
        return activate(importer.read(input,filename));
    }
    public synchronized Dataset importWorkbook(InputStream input,String filename) throws Exception {
        Path temp;
        if (postgres.isPresent()) {
            temp = Files.createTempFile("sectoris-import-", ".xlsx");
        } else {
            Path directory = importedPath.toAbsolutePath().getParent();
            Files.createDirectories(directory);
            temp = Files.createTempFile(directory, "workbook-", ".xlsx");
        }
        try {
            Files.copy(input, temp, StandardCopyOption.REPLACE_EXISTING);
            Dataset next = importer.read(temp, filename);
            List<Representative> reps=buildRepresentatives(next);
            if (postgres.isPresent()) {
                postgres.get().saveWorkbook(temp, filename);
            } else {
                try{Files.move(temp,importedPath,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(temp,importedPath,StandardCopyOption.REPLACE_EXISTING);}
            }
            representatives=reps;dataset=next;return next;
        } finally {Files.deleteIfExists(temp);}
    }
    public Dataset dataset(){Dataset d=dataset;if(d==null)throw new IllegalStateException("Importez le classeur Excel pour commencer.");return d;}
    public List<Representative> representatives(){return representatives;}
    public List<Client> filter(Filter f){return dataset().clients().stream().filter(c->matches(c,f)).toList();}
    private boolean matches(Client c,Filter f){return eq(c.department(),f.department())&&eq(c.divisions().getOrDefault(f.column(),"Non renseigné"),f.division())&&eq(c.adminRegion(),f.adminRegion())&&eq(c.nationalLayer(),f.nationalLayer())&&eq(c.regionalLayer(),f.regionalLayer())&&eq(c.commercial(),f.commercial())&&(!f.takeOnly()||ExcelImporter.key(c.status()).equals("prendre"));}
    private static boolean eq(String value,String wanted){return wanted==null||wanted.isBlank()||Objects.equals(value,wanted);}
    public static Metrics metrics(List<Client> clients,double capacity){return new Metrics(clients.size(),clients.stream().mapToDouble(Client::ca).sum(),clients.stream().mapToDouble(Client::visits).sum(),clients.stream().mapToDouble(Client::visits).sum()/capacity);}
    public Overview overview(Filter f) {
        Dataset snapshot=dataset();List<Client> all=snapshot.clients(),selected=all.stream().filter(c->matches(c,f)).toList();
        Map<String,List<Client>> byDep=selected.stream().collect(Collectors.groupingBy(Client::department,TreeMap::new,Collectors.toList()));
        List<DepartmentSummary> deps=new ArrayList<>();
        byDep.forEach((code,rows)->{List<String> divisions=distinct(rows,c->c.divisions().getOrDefault(f.column(),"Non renseigné"));
            String dominant=dominant(rows,c->c.divisions().getOrDefault(f.column(),"Non renseigné"));var geo=geography.departments().get(code);
            deps.add(new DepartmentSummary(code,geo.name(),dominant,divisions,dominant(rows,Client::adminRegion),metrics(rows,f.capacity()),distinct(rows,Client::commercial).size(),counts(rows,Client::nationalLayer),counts(rows,Client::regionalLayer)));});
        List<LayerSummary> layers=new ArrayList<>();
        for(String div:distinct(selected,c->c.divisions().getOrDefault(f.column(),"Non renseigné"))) {
            List<Client> group=selected.stream().filter(c->c.divisions().getOrDefault(f.column(),"Non renseigné").equals(div)).toList();
            Set<String> labels=new TreeSet<>(distinct(group,Client::nationalLayer));labels.addAll(distinct(group,Client::regionalLayer));
            for(String layer:labels)layers.add(new LayerSummary(div,layer,metrics(group.stream().filter(c->c.nationalLayer().equals(layer)).toList(),f.capacity()),metrics(group.stream().filter(c->c.regionalLayer().equals(layer)).toList(),f.capacity())));
        }
        List<String> divColumns=snapshot.columns().stream().filter(c->ExcelImporter.key(c).startsWith("bassin")).toList();
        return new Overview(snapshot.id(),metrics(selected,f.capacity()),deps,layers,distinct(all,c->c.divisions().getOrDefault(f.column(),"Non renseigné")),distinct(all,Client::adminRegion),distinct(all,Client::nationalLayer),distinct(all,Client::regionalLayer),distinct(all,Client::commercial),divColumns,snapshot.warnings(),(int)deps.stream().filter(d->d.divisions().size()>1).count());
    }
    static Map<String,Integer> counts(List<Client> rows,java.util.function.Function<Client,String> field){Map<String,Integer> m=new TreeMap<>();rows.forEach(c->m.merge(field.apply(c),1,Integer::sum));return m;}
    static String dominant(List<Client> rows,java.util.function.Function<Client,String> field){return counts(rows,field).entrySet().stream().sorted(Comparator.<Map.Entry<String,Integer>>comparingInt(Map.Entry::getValue).reversed().thenComparing(Map.Entry::getKey)).map(Map.Entry::getKey).findFirst().orElse("");}
    static List<String> distinct(List<Client> rows,java.util.function.Function<Client,String> field){return rows.stream().map(field).filter(Objects::nonNull).filter(s->!s.isBlank()).distinct().sorted().toList();}
    private List<Representative> buildRepresentatives(Dataset d){
        List<Representative> reps=new ArrayList<>();
        Map<String,List<Client>> groups=d.clients().stream().filter(c->!c.commercial().isBlank()).collect(Collectors.groupingBy(Client::commercial,TreeMap::new,Collectors.toList()));
        groups.forEach((name,rows)->{String dep=dominant(rows,Client::department);String region=dominant(rows.stream().filter(c->c.department().equals(dep)).toList(),Client::adminRegion);double[] p=geography.simulatedPoint(dep,name);
            String id=UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            reps.add(new Representative(id,name,dep,region,p[0],p[1],"Adresse fictive — "+geography.departments().get(dep).name()+" ("+dep+"), "+region,true,rows.size(),rows.stream().mapToDouble(Client::ca).sum(),rows.stream().mapToDouble(Client::visits).sum()));});
        return List.copyOf(reps);
    }
}
