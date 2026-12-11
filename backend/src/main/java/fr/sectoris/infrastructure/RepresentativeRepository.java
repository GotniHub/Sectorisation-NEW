package fr.sectoris.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import fr.sectoris.domain.Models.Representative;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import java.nio.file.*;
import java.util.*;

@Repository
public class RepresentativeRepository {
    private final ObjectMapper mapper;
    private final Path directory;
    private final Optional<PostgresStore> postgres;

    public RepresentativeRepository(ObjectMapper mapper, @Value("${sectoris.storage}") String storage,
                                    Optional<PostgresStore> postgres) throws Exception {
        this.mapper = mapper;
        this.directory = Path.of(storage).resolve("teams");
        this.postgres = postgres;
        if (postgres.isEmpty()) Files.createDirectories(directory);
    }
    private Path path(String dataset){if(!dataset.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Source invalide.");return directory.resolve(dataset+".json");}
    public Optional<List<Representative>> read(String dataset)throws Exception {
        Path file = path(dataset);
        if (postgres.isPresent()) return postgres.get().readTeam(dataset);
        return Files.exists(file)?Optional.of(Arrays.asList(mapper.readValue(file.toFile(),Representative[].class))):Optional.empty();
    }
    public synchronized void save(String dataset,List<Representative> team)throws Exception {
        Path file = path(dataset);
        if (postgres.isPresent()) {
            postgres.get().saveTeam(dataset, team);
            return;
        }
        Path temp=Files.createTempFile(directory,"team-",".tmp");try{mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(),team);try{Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(temp);}
    }
}
