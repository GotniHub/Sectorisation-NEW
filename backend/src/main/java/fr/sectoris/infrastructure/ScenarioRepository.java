package fr.sectoris.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import fr.sectoris.domain.Models.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import java.nio.file.*;
import java.util.*;

@Repository
public class ScenarioRepository {
    private final ObjectMapper mapper;
    private final Path directory;
    private final Optional<PostgresStore> postgres;

    public ScenarioRepository(ObjectMapper mapper, @Value("${sectoris.storage}") String path,
                              Optional<PostgresStore> postgres) throws Exception {
        this.mapper = mapper;
        this.directory = Path.of(path);
        this.postgres = postgres;
        if (postgres.isEmpty()) Files.createDirectories(directory);
    }

    static ScenarioEntry summary(Scenario s) {
        return new ScenarioEntry(s.id(), s.name(), s.createdAt(), s.sectors().size(), s.quality().worstDeviation(), s.datasetId());
    }
    private Path path(String id){if(id==null||!id.matches("[0-9a-fA-F-]{36}"))throw new IllegalArgumentException("Identifiant de scénario invalide.");return directory.resolve(id+".json");}
    public synchronized Scenario save(Scenario scenario)throws Exception{
        Path destination = path(scenario.id());
        if (postgres.isPresent()) {
            postgres.get().saveScenario(scenario);
            return scenario;
        }
        Path temp=Files.createTempFile(directory,"scenario-",".tmp");
        try{mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(),scenario);try{Files.move(temp,destination,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(temp,destination,StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(temp);}return scenario;}
    public Scenario find(String id)throws Exception{
        Path file = path(id);
        if (postgres.isPresent()) return postgres.get().readScenario(id);
        if(!Files.exists(file))throw new NoSuchElementException("Scénario introuvable.");
        return mapper.readValue(file.toFile(),Scenario.class);
    }
    public List<ScenarioEntry> list()throws Exception{
        if (postgres.isPresent()) return postgres.get().listScenarios();
        List<ScenarioEntry> entries=new ArrayList<>();try(var files=Files.list(directory)){for(Path file:files.filter(p->p.toString().endsWith(".json")).toList()){
        Scenario s=mapper.readValue(file.toFile(),Scenario.class);entries.add(summary(s));}}entries.sort(Comparator.comparing(ScenarioEntry::createdAt).reversed());return entries;}
}
