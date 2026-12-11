package fr.sectoris.api;

import fr.sectoris.application.*;
import fr.sectoris.infrastructure.*;
import fr.sectoris.domain.Models.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.util.stream.*;

@RestController
@RequestMapping("/api")
public class ApiController {
    private final DataService data;private final Geography geography;private final OptimizationJobs jobs;private final ScenarioRepository scenarios;private final RepresentativeService registry;private final HierarchyService hierarchy;private final ClientGeography positions;
    public ApiController(DataService data,Geography geography,OptimizationJobs jobs,ScenarioRepository scenarios,RepresentativeService registry,HierarchyService hierarchy,ClientGeography positions){this.data=data;this.geography=geography;this.jobs=jobs;this.scenarios=scenarios;this.registry=registry;this.hierarchy=hierarchy;this.positions=positions;}
    @GetMapping("/health") public Map<String,Object> health(){return Map.of("status","UP","engine","Java 21 / Spring Boot","busy",jobs.busy());}
    @GetMapping("/dataset/status") public Map<String,Boolean> datasetStatus(){return Map.of("loaded",data.hasDataset());}
    @GetMapping("/dataset") public Map<String,Object> dataset(){Dataset d=data.dataset();return Map.of("id",d.id(),"filename",d.filename(),"sheet",d.sheet(),"headerRow",d.headerRow(),"sourceRows",d.sourceRows(),"clients",d.clients().size(),"rejectedRows",d.rejectedRows(),"columns",d.columns(),"warnings",d.warnings(),"importedAt",d.importedAt());}
    @PostMapping(value="/dataset/import",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String,Object> importExcel(@RequestParam MultipartFile file)throws Exception{
        if(jobs.busy())throw new IllegalStateException("Attendez la fin du calcul avant de remplacer les données.");
        if(file.isEmpty()||file.getOriginalFilename()==null||!file.getOriginalFilename().toLowerCase(Locale.ROOT).endsWith(".xlsx"))throw new IllegalArgumentException("Sélectionnez un classeur .xlsx non vide.");
        try(var input=file.getInputStream()){data.importWorkbook(input,java.nio.file.Path.of(file.getOriginalFilename()).getFileName().toString());}
        catch(java.sql.SQLException | IllegalArgumentException e){throw e;}
        catch(Exception e){throw new IllegalArgumentException("Le classeur est invalide ou illisible. Vérifiez son format .xlsx et ses valeurs enregistrées.",e);}
        return dataset();
    }
    private Filter filter(String department,String division,String adminRegion,String nationalLayer,String regionalLayer,String commercial,boolean takeOnly,String divisionColumn,double etpCapacity){return new Filter(department,division,adminRegion,nationalLayer,regionalLayer,commercial,takeOnly,divisionColumn,etpCapacity);}
    @GetMapping("/overview") public Overview overview(@RequestParam(required=false)String department,@RequestParam(required=false)String division,@RequestParam(required=false)String adminRegion,
        @RequestParam(required=false)String nationalLayer,@RequestParam(required=false)String regionalLayer,@RequestParam(required=false)String commercial,
        @RequestParam(defaultValue="false")boolean takeOnly,@RequestParam(defaultValue="Bassin_5_new_2")String divisionColumn,@RequestParam(defaultValue="949")double etpCapacity){
        if(etpCapacity<=0||!Double.isFinite(etpCapacity))throw new IllegalArgumentException("La capacité ETP doit être positive.");
        return data.overview(filter(department,division,adminRegion,nationalLayer,regionalLayer,commercial,takeOnly,divisionColumn,etpCapacity));}
    @GetMapping("/clients") public Page<Client> clients(@RequestParam(required=false)String department,@RequestParam(required=false)String division,@RequestParam(required=false)String adminRegion,
        @RequestParam(required=false)String nationalLayer,@RequestParam(required=false)String regionalLayer,@RequestParam(required=false)String commercial,@RequestParam(defaultValue="false")boolean takeOnly,
        @RequestParam(defaultValue="Bassin_5_new_2")String divisionColumn,@RequestParam(defaultValue="949")double etpCapacity,@RequestParam(defaultValue="")String search,
        @RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="50")int size){
        if(page<0||size<1||size>200)throw new IllegalArgumentException("Pagination invalide.");String query=ExcelImporter.key(search);
        List<Client> rows=data.filter(filter(department,division,adminRegion,nationalLayer,regionalLayer,commercial,takeOnly,divisionColumn,etpCapacity)).stream().filter(c->query.isBlank()||ExcelImporter.key(c.name()+c.id()).contains(query)).sorted(Comparator.comparingDouble(Client::ca).reversed()).toList();
        int from=(int)Math.min(rows.size(),(long)page*size);return new Page<>(rows.subList(from,Math.min(rows.size(),from+size)),rows.size(),page,size);}
    @GetMapping("/geography") public Object geojson(){return geography.geojson();}
    @GetMapping("/representatives") public List<Representative> representatives(){return registry.all();}
    @PostMapping("/representatives") public Representative addRepresentative(@RequestBody RepresentativeInput input)throws Exception{idle();return registry.add(input);}
    @PutMapping("/representatives/{id}") public Representative editRepresentative(@PathVariable String id,@RequestBody RepresentativeInput input)throws Exception{idle();return registry.edit(id,input);}
    @DeleteMapping("/representatives/{id}") public Map<String,String> deleteRepresentative(@PathVariable String id)throws Exception{idle();registry.delete(id);return Map.of("status","DELETED");}
    private void idle(){if(jobs.busy())throw new IllegalStateException("Attendez la fin du calcul avant de modifier l'équipe ou le scénario.");}
    @PostMapping("/scenarios/{id}/hierarchy") public OptimizationJobs.Job rebuildHierarchy(@PathVariable String id,@RequestBody HierarchyRequest request)throws Exception {return jobs.rebuild(scenarios.find(id),request);}
    public record SubsectorAssignment(String representativeId){}
    @PutMapping("/scenarios/{id}/subsectors/{subsector}/representative") public Scenario swapRepresentative(@PathVariable String id,@PathVariable String subsector,@RequestBody SubsectorAssignment request)throws Exception{idle();return scenarios.save(hierarchy.swap(scenarios.find(id),subsector,request.representativeId()));}
    @PostMapping("/optimizations") public OptimizationJobs.Job optimize(@RequestBody OptimizationRequest request){return jobs.start(request);}
    @GetMapping("/jobs/{id}") public OptimizationJobs.Job job(@PathVariable String id){return jobs.get(id);}
    @GetMapping("/scenarios") public List<ScenarioEntry> scenarios()throws Exception{return scenarios.list();}
    @GetMapping("/scenarios/{id}") public Scenario scenario(@PathVariable String id)throws Exception{return scenarios.find(id);}
    @GetMapping("/scenarios/{id}/map") public List<PortfolioPoint> portfolioPoints(@PathVariable String id)throws Exception{Scenario s=scenarios.find(id);if(!s.datasetId().equals(data.dataset().id()))throw new IllegalArgumentException("Rechargez le classeur de cette simulation.");return positions.points(data.dataset().clients(),s);}
    public record RenameRequest(String name){}
    @PatchMapping("/scenarios/{id}") public Scenario rename(@PathVariable String id,@RequestBody RenameRequest request)throws Exception{Scenario s=scenarios.find(id);
        if(request.name()==null||request.name().isBlank()||request.name().length()>120)throw new IllegalArgumentException("Nom de scénario : 1 à 120 caractères.");
        idle();return scenarios.save(s.renamed(request.name().trim()));}
    @PutMapping("/scenarios/{id}/representatives") public Scenario assign(@PathVariable String id,@RequestBody AssignmentRequest request)throws Exception{
        idle();Scenario s=scenarios.find(id);if(!s.subsectors().isEmpty())throw new IllegalArgumentException("Affectez les commerciaux aux sous-secteurs de cette simulation.");if(!s.datasetId().equals(data.dataset().id()))throw new IllegalArgumentException("Ce scénario correspond à un autre classeur.");
        Map<String,Representative> reps=data.representatives().stream().collect(Collectors.toMap(Representative::id,r->r));Set<String> used=new HashSet<>();List<Sector> sectors=new ArrayList<>();
        if(request.representatives()==null)throw new IllegalArgumentException("Affectations manquantes.");
        for(String sector:request.representatives().keySet())if(s.sectors().stream().noneMatch(z->z.id().equals(sector)))throw new IllegalArgumentException("Secteur inconnu : "+sector);
        for(Sector z:s.sectors()){String repId=request.representatives().getOrDefault(z.id(),z.representativeId());Representative rep=null;
            if(repId!=null&&!repId.isBlank()){rep=reps.get(repId);if(rep==null)throw new IllegalArgumentException("Commercial inconnu.");if(!used.add(repId))throw new IllegalArgumentException("Un commercial ne peut être affecté qu'à un secteur dans ce scénario.");}
            sectors.add(new Sector(z.id(),z.name(),z.departments(),z.metrics(),z.caDeviation(),z.visitsDeviation(),z.clientsDeviation(),z.connected(),z.longitude(),z.latitude(),rep==null?null:rep.id(),rep==null?"Non affecté":rep.name(),rep==null?0:Geography.km(z.longitude(),z.latitude(),rep.longitude(),rep.latitude())));}
        return scenarios.save(s.withSectors(sectors));
    }
    @GetMapping("/scenarios/{id}/export") public ResponseEntity<byte[]> export(@PathVariable String id)throws Exception{Scenario s=scenarios.find(id);
        StringBuilder csv=new StringBuilder("\ufeffSecteur;Commercial;Departements;Magasins;CANF;Visites;ETP;Ecart CANF;Ecart visites;Ecart magasins;Position commercial\r\n");
        for(Sector z:s.sectors())csv.append(String.join(";",safe(z.name()),safe(z.representativeName()),safe(String.join(", ",z.departments())),Integer.toString(z.metrics().clients()),Double.toString(z.metrics().ca()),Double.toString(z.metrics().visits()),Double.toString(z.metrics().etp()),Double.toString(z.caDeviation()),Double.toString(z.visitsDeviation()),Double.toString(z.clientsDeviation()),"Simulée")).append("\r\n");
        if(!s.subsectors().isEmpty()){csv.append("\r\nSecteur parent;Sous-secteur;Commercial;Departements;Magasins;CANF;Visites;ETP;Ecart CANF local;Ecart visites local;Ecart magasins local;Localisation\r\n");for(SubSector z:s.subsectors())csv.append(String.join(";",safe(z.parentId()),safe(z.id()),safe(z.representativeName()),safe(String.join(", ",z.departments())),Integer.toString(z.metrics().clients()),Double.toString(z.metrics().ca()),Double.toString(z.metrics().visits()),Double.toString(z.metrics().etp()),Double.toString(z.caDeviation()),Double.toString(z.visitsDeviation()),Double.toString(z.clientsDeviation()),"Simulée")).append("\r\n");}
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=sectorisation-"+id+".csv").contentType(new MediaType("text","csv",StandardCharsets.UTF_8)).body(csv.toString().getBytes(StandardCharsets.UTF_8));}
    @GetMapping("/scenarios/{id}/geojson") public ResponseEntity<String> exportGeo(@PathVariable String id)throws Exception{Scenario s=scenarios.find(id);var json=((com.fasterxml.jackson.databind.JsonNode)geography.geojson()).deepCopy();
        for(var feature:json.path("features")){var properties=(com.fasterxml.jackson.databind.node.ObjectNode)feature.path("properties");String sector=s.assignment().get(properties.path("code").asText());properties.put("sector",sector);
            s.sectors().stream().filter(z->z.id().equals(sector)).findFirst().ifPresent(z->{properties.put("commercial",z.representativeName());properties.put("commercial_position_simulated",true);});
            var children=properties.putArray("subsectors");for(SubSector child:s.subsectors())for(DepartmentSummary detail:child.departmentDetails())if(detail.code().equals(properties.path("code").asText())){var part=children.addObject();part.put("id",child.id());part.put("commercial",child.representativeName());part.put("clients",detail.metrics().clients());part.put("ca",detail.metrics().ca());part.put("visits",detail.metrics().visits());}properties.put("shared_between_subsectors",children.size()>1);}
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=sectorisation-"+id+".geojson").contentType(MediaType.APPLICATION_JSON).body(json.toString());}
    @GetMapping("/scenarios/{id}/clients/export") public ResponseEntity<byte[]> exportClients(@PathVariable String id)throws Exception{
        Scenario s=scenarios.find(id);if(!s.datasetId().equals(data.dataset().id()))throw new IllegalArgumentException("Rechargez le classeur source de ce scénario pour exporter ses clients.");
        Map<String,Sector> sectors=s.sectors().stream().collect(Collectors.toMap(Sector::id,z->z));
        Map<String,SubSector> children=s.subsectors().stream().collect(Collectors.toMap(SubSector::id,z->z));
        Map<String,Representative> reps=s.team().stream().collect(Collectors.toMap(Representative::id,r->r));
        StringBuilder csv=new StringBuilder("\ufeffCode client;Client;Departement;Region;Couche nationale;Couche regionale;Commercial existant;Nouveau secteur;Sous-secteur;Commercial affecte;CANF;Visites;Position commercial;Distance estimee km;Precision localisation client\r\n");
        var p=s.parameters();
        for(Client c:data.dataset().clients()){
            if(p.takeOnly()&&!ExcelImporter.key(c.status()).equals("prendre"))continue;
            if(p.nationalLayers()!=null&&!p.nationalLayers().isEmpty()&&!p.nationalLayers().contains(c.nationalLayer()))continue;
            if(p.regionalLayers()!=null&&!p.regionalLayers().isEmpty()&&!p.regionalLayers().contains(c.regionalLayer()))continue;
            String sectorId=s.assignment().get(c.department());if(sectorId==null)continue;Sector sector=sectors.get(sectorId);
            SubSector child=children.get(s.clientAssignment().get(c.id()));
            Representative assigned=child==null?null:reps.get(child.representativeId());
            csv.append(String.join(";",safe(c.id()),safe(c.name()),safe(c.department()),safe(c.adminRegion()),safe(c.nationalLayer()),safe(c.regionalLayer()),safe(c.commercial()),safe(sector.name()),safe(child==null?"":child.id()),safe(child==null?sector.representativeName():child.representativeName()),Double.toString(c.ca()),Double.toString(c.visits()),"Simulée",assigned==null?"":Double.toString(positions.distance(c,assigned)),safe(positions.locate(c).precision()))).append("\r\n");
        }
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=clients-sectorisation-"+id+".csv").contentType(new MediaType("text","csv",StandardCharsets.UTF_8)).body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }
    @GetMapping("/scenarios/{id}/subsectors/{subsector}/clients") public Page<Client> subsectorClients(@PathVariable String id,@PathVariable String subsector,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="50")int size,@RequestParam(defaultValue="")String search)throws Exception{
        if(page<0||size<1||size>200)throw new IllegalArgumentException("Pagination invalide.");Scenario s=scenarios.find(id);if(!s.datasetId().equals(data.dataset().id()))throw new IllegalArgumentException("Rechargez le classeur source de cette simulation.");if(s.subsectors().stream().noneMatch(c->c.id().equals(subsector)))throw new IllegalArgumentException("Sous-secteur inconnu.");String query=ExcelImporter.key(search);
        List<Client> rows=data.dataset().clients().stream().filter(c->subsector.equals(s.clientAssignment().get(c.id()))).filter(c->query.isBlank()||ExcelImporter.key(c.name()+c.id()).contains(query)).sorted(Comparator.comparingDouble(Client::ca).reversed()).toList();int from=(int)Math.min(rows.size(),(long)page*size);return new Page<>(rows.subList(from,Math.min(rows.size(),from+size)),rows.size(),page,size);
    }
    static String safe(String value){String text=value==null?"":value;if(text.matches("^[=+@\\-].*"))text="'"+text;return "\""+text.replace("\"","\"\"")+"\"";}
}
