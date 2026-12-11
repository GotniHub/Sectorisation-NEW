package fr.sectoris.infrastructure;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import fr.sectoris.domain.Models.Representative;
import fr.sectoris.domain.Models.Scenario;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Operator-only entry point invoked by scripts/migrate-supabase.ps1. Never exposed over HTTP. */
public final class InitialMigration {
    private InitialMigration() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 4 || !(args[3].equals("preview") || args[3].equals("apply"))) {
            throw new IllegalArgumentException("Arguments attendus : classeur, dossier des scénarios, fond cartographique, preview ou apply.");
        }
        Path workbook = Path.of(args[0]);
        Path directory = Path.of(args[1]);
        String filename = workbook.getFileName().toString();
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        Path snapshot = Files.createTempFile("sectoris-migration-", ".xlsx");
        try {
            Files.copy(workbook, snapshot, StandardCopyOption.REPLACE_EXISTING);
            var importer = new ExcelImporter(new Geography(mapper, args[2]));
            var dataset = importer.read(snapshot, filename);
            List<Scenario> compatible = new ArrayList<>();
            int skipped = 0;
            try (var files = Files.newDirectoryStream(directory, "*.json")) {
                for (Path file : files) {
                    Scenario scenario = mapper.readValue(file.toFile(), Scenario.class);
                    if (!dataset.id().equals(scenario.datasetId())) {
                        skipped++;
                        continue;
                    }
                    if (!file.getFileName().toString().equals(scenario.id() + ".json")) {
                        throw new IllegalArgumentException("Identifiant incohérent dans le dossier des scénarios.");
                    }
                    compatible.add(scenario);
                }
            }
            Path teamFile = directory.resolve("teams").resolve(dataset.id() + ".json");
            Optional<List<Representative>> team = Files.exists(teamFile)
                    ? Optional.of(Arrays.asList(mapper.readValue(teamFile.toFile(), Representative[].class)))
                    : Optional.empty();
            System.out.printf("Sélection locale : %d clients, %d scénarios compatibles, %d autres scénarios écartés. Équipe modifiée : %s.%n",
                    dataset.clients().size(), compatible.size(), skipped, team.isPresent() ? "oui" : "non");
            if (args[3].equals("preview")) {
                System.out.println("Aperçu terminé. Aucune connexion à la base.");
                return;
            }
            var store = new PostgresStore(mapper, required("SECTORIS_DB_URL"), required("SECTORIS_DB_USER"),
                    required("SECTORIS_DB_PASSWORD"), System.getenv().getOrDefault("SECTORIS_DB_ROOT_CERT", ""));
            store.initialize();
            if (store.importIfEmpty(snapshot, filename, dataset.id(), compatible, team)) {
                System.out.println("Migration initiale enregistrée. Redémarrez le service Java pour charger le classeur.");
            } else {
                System.out.println("La base contient déjà des données Sectoris. Aucune donnée modifiée.");
            }
        } finally {
            Files.deleteIfExists(snapshot);
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Configuration manquante : " + name);
        return value;
    }
}
