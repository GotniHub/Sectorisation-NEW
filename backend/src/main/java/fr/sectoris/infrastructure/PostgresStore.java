package fr.sectoris.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import fr.sectoris.domain.Models.Representative;
import fr.sectoris.domain.Models.Scenario;
import fr.sectoris.domain.Models.ScenarioEntry;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Properties;

/** Server-only storage. Tables live outside the schema exposed by the Supabase Data API. */
@Component
@ConditionalOnProperty(name = "sectoris.db.url")
public class PostgresStore {
    private final String url;
    private final Properties credentials = new Properties();
    private final ObjectMapper mapper;

    public PostgresStore(ObjectMapper mapper, @Value("${sectoris.db.url}") String url,
                         @Value("${sectoris.db.user}") String user, @Value("${sectoris.db.password}") String password,
                         @Value("${SECTORIS_DB_ROOT_CERT:}") String rootCertificate) {
        if (!url.startsWith("jdbc:postgresql://") || user.isBlank() || password.isBlank()) {
            throw new IllegalArgumentException("Configuration PostgreSQL incomplète.");
        }
        this.url = url;
        this.mapper = mapper;
        credentials.setProperty("user", user);
        credentials.setProperty("password", password);
        credentials.setProperty("connectTimeout", "10");
        credentials.setProperty("socketTimeout", "90");
        credentials.setProperty("sslmode", "verify-full");
        if (rootCertificate.isBlank()) {
            credentials.setProperty("sslfactory", "org.postgresql.ssl.DefaultJavaSSLFactory");
        } else {
            credentials.setProperty("sslrootcert", rootCertificate);
        }
        credentials.setProperty("prepareThreshold", "0");
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection(url, credentials);
    }

    @PostConstruct
    public void initialize() throws SQLException {
        try (Connection connection = open(); var sql = connection.createStatement()) {
            connection.setAutoCommit(false);
            // Rolling redeployments can briefly have two starting instances.
            sql.execute("SELECT pg_advisory_xact_lock(1967823912)");
            boolean schemaExists;
            try (var schema = sql.executeQuery("SELECT to_regnamespace('sectoris') IS NOT NULL")) {
                schema.next();
                schemaExists = schema.getBoolean(1);
            }
            if (!schemaExists) sql.execute("CREATE SCHEMA sectoris");
            sql.execute("""
                    CREATE TABLE IF NOT EXISTS sectoris.documents (
                        kind text NOT NULL, id text NOT NULL, payload jsonb NOT NULL, summary jsonb,
                        PRIMARY KEY (kind, id))
                    """);
            sql.execute("""
                    CREATE TABLE IF NOT EXISTS sectoris.workbook (
                        slot smallint PRIMARY KEY CHECK (slot = 1), filename text NOT NULL, content bytea NOT NULL)
                    """);
            connection.commit();
        }
    }

    private void saveDocument(Connection connection, String kind, String id, String json, String summary) throws SQLException {
        try (var sql = connection.prepareStatement("""
                INSERT INTO sectoris.documents (kind, id, payload, summary) VALUES (?, ?, ?::jsonb, ?::jsonb)
                ON CONFLICT (kind, id) DO UPDATE SET payload = excluded.payload, summary = excluded.summary
                """)) {
            sql.setString(1, kind);
            sql.setString(2, id);
            sql.setString(3, json);
            sql.setString(4, summary);
            sql.executeUpdate();
        }
    }

    private Optional<String> readDocument(String kind, String id) throws SQLException {
        try (Connection connection = open(); var sql = connection.prepareStatement(
                "SELECT payload FROM sectoris.documents WHERE kind = ? AND id = ?")) {
            sql.setString(1, kind);
            sql.setString(2, id);
            try (var row = sql.executeQuery()) {
                return row.next() ? Optional.of(row.getString(1)) : Optional.empty();
            }
        }
    }

    public void saveScenario(Scenario scenario) throws Exception {
        try (Connection connection = open()) {
            saveScenario(connection, scenario);
        }
    }

    private void saveScenario(Connection connection, Scenario scenario) throws Exception {
        saveDocument(connection, "scenario", scenario.id(), mapper.writeValueAsString(scenario),
                mapper.writeValueAsString(ScenarioRepository.summary(scenario)));
    }

    public Scenario readScenario(String id) throws Exception {
        String json = readDocument("scenario", id).orElseThrow(() -> new NoSuchElementException("Scénario introuvable."));
        return mapper.readValue(json, Scenario.class);
    }

    public List<ScenarioEntry> listScenarios() throws Exception {
        try (Connection connection = open(); var sql = connection.prepareStatement("""
                SELECT summary FROM sectoris.documents WHERE kind = 'scenario'
                ORDER BY (summary->>'createdAt')::timestamptz DESC, id
                """); var rows = sql.executeQuery()) {
            List<ScenarioEntry> entries = new ArrayList<>();
            while (rows.next()) entries.add(mapper.readValue(rows.getString(1), ScenarioEntry.class));
            return entries;
        }
    }

    public Optional<List<Representative>> readTeam(String dataset) throws Exception {
        Optional<String> json = readDocument("team", dataset);
        if (json.isEmpty()) return Optional.empty();
        return Optional.of(Arrays.asList(mapper.readValue(json.get(), Representative[].class)));
    }

    public void saveTeam(String dataset, List<Representative> team) throws Exception {
        try (Connection connection = open()) {
            saveDocument(connection, "team", dataset, mapper.writeValueAsString(team), null);
        }
    }

    public void saveWorkbook(Path file, String filename) throws Exception {
        try (Connection connection = open()) {
            saveWorkbook(connection, file, filename);
        }
    }

    private void saveWorkbook(Connection connection, Path file, String filename) throws Exception {
        try (var input = Files.newInputStream(file);
             var sql = connection.prepareStatement("""
                INSERT INTO sectoris.workbook (slot, filename, content) VALUES (1, ?, ?)
                ON CONFLICT (slot) DO UPDATE SET filename = excluded.filename, content = excluded.content
                """)) {
            sql.setString(1, filename);
            sql.setBinaryStream(2, input, Files.size(file));
            sql.executeUpdate();
        }
    }

    public Optional<String> restoreWorkbook(Path file) throws Exception {
        try (Connection connection = open(); var sql = connection.prepareStatement(
                "SELECT filename, content FROM sectoris.workbook WHERE slot = 1"); var row = sql.executeQuery()) {
            if (!row.next()) return Optional.empty();
            try (InputStream content = row.getBinaryStream(2)) {
                Files.copy(content, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return Optional.of(row.getString(1));
        }
    }

    public boolean importIfEmpty(Path workbook, String filename, String datasetId,
                                 List<Scenario> scenarios, Optional<List<Representative>> team) throws Exception {
        try (Connection connection = open(); var sql = connection.createStatement()) {
            connection.setAutoCommit(false);
            // The emptiness check and inserts form one operation even if the app imports concurrently.
            sql.execute("LOCK TABLE sectoris.workbook, sectoris.documents IN EXCLUSIVE MODE");
            try (var rows = sql.executeQuery("""
                    SELECT EXISTS (SELECT FROM sectoris.workbook) OR EXISTS (SELECT FROM sectoris.documents)
                    """)) {
                rows.next();
                if (rows.getBoolean(1)) {
                    connection.rollback();
                    return false;
                }
            }
            saveWorkbook(connection, workbook, filename);
            for (Scenario scenario : scenarios) saveScenario(connection, scenario);
            if (team.isPresent()) {
                saveDocument(connection, "team", datasetId, mapper.writeValueAsString(team.get()), null);
            }
            connection.commit();
            return true;
        }
    }
}
