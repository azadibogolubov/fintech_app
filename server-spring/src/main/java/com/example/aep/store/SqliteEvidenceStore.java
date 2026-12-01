package com.example.aep.store;

import com.example.aep.core.Artifact;
import com.example.aep.core.Json;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.sql.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.NoSuchElementException;

import static com.example.aep.core.Json.canon;
import static com.example.aep.core.Json.map;

/**
 * SQLite implementation. Immutability is enforced by triggers in ledger-schema.sql, not only by this class,
 * so raw SQL cannot rewrite history either. Needs a SQLite JDBC driver (org.xerial:sqlite-jdbc) at runtime.
 */
public final class SqliteEvidenceStore implements EvidenceStore {
    private final String url;

    public SqliteEvidenceStore(Path dbFile) {
        try { Files.createDirectories(dbFile.toAbsolutePath().getParent()); }
        catch (IOException e) { throw new UncheckedIOException(e); }
        this.url = "jdbc:sqlite:" + dbFile.toAbsolutePath();
        try (var c = open(); var st = c.createStatement()) {
            for (String ddl : schema()) st.execute(ddl);
        } catch (SQLException e) { throw new IllegalStateException("cannot initialise ledger: " + e.getMessage(), e); }
    }

    private static List<String> schema() {
        try (InputStream in = SqliteEvidenceStore.class.getResourceAsStream("/ledger-schema.sql")) {
            if (in == null) throw new IllegalStateException("ledger-schema.sql not on classpath");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return Arrays.stream(text.split("(?m)^-- ;;\\s*$")).map(String::trim)
                    .filter(s -> s.lines().anyMatch(l -> !l.isBlank() && !l.startsWith("--"))).toList();
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private Connection open() throws SQLException {
        var c = DriverManager.getConnection(url);
        try (var st = c.createStatement()) { st.execute("PRAGMA foreign_keys = ON"); }
        return c;
    }

    @Override
    public void registerChain(String chainId, String txnType, PublicKey key) {
        try (var c = open(); var ps = c.prepareStatement(
                "INSERT INTO chains(chain_id, txn_type, server_public_key, created_at) VALUES (?,?,?,?)")) {
            ps.setString(1, chainId);
            ps.setString(2, txnType);
            ps.setString(3, Base64.getEncoder().encodeToString(key.getEncoded()));
            ps.setString(4, Instant.now().toString());
            ps.executeUpdate();
        } catch (SQLException e) { throw rejected(e); }
    }

    @Override
    public void append(String chainId, Artifact a) {
        try (var c = open()) {
            c.setAutoCommit(false);
            try {
                try (var ps = c.prepareStatement("INSERT INTO artifacts(chain_id, seq, artifact_type, actor_type, actor_id, "
                        + "interaction_channel, payload_json, metadata_json, previous_hash, timestamp, current_hash, server_sig) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?)")) {
                    ps.setString(1, chainId);
                    ps.setInt(2, a.seq());
                    ps.setString(3, a.type());
                    ps.setString(4, a.actorType());
                    ps.setString(5, a.actorId());
                    ps.setString(6, a.channel());
                    ps.setString(7, canon(a.payload()));
                    ps.setString(8, a.metadata() == null ? null : canon(a.metadata()));
                    ps.setString(9, a.previousHash());
                    ps.setString(10, a.timestamp());
                    ps.setString(11, a.currentHash());
                    ps.setString(12, a.serverSig());
                    ps.executeUpdate();
                }
                if (a.type().equals("authorization")) {
                    try (var ps = c.prepareStatement("INSERT INTO seals(chain_id, sealed_bundle_hash, sealed_at) VALUES (?,?,?)")) {
                        ps.setString(1, chainId);
                        ps.setString(2, a.currentHash());
                        ps.setString(3, Instant.now().toString());
                        ps.executeUpdate();
                    }
                }
                c.commit();
            } catch (SQLException e) { c.rollback(); throw e; }
        } catch (SQLException e) { throw rejected(e); }
    }

    @Override
    public List<Artifact> load(String chainId) {
        var out = new ArrayList<Artifact>();
        try (var c = open(); var ps = c.prepareStatement("SELECT seq, artifact_type, actor_type, actor_id, interaction_channel, "
                + "payload_json, metadata_json, previous_hash, timestamp, current_hash, server_sig "
                + "FROM artifacts WHERE chain_id = ? ORDER BY seq")) {
            ps.setString(1, chainId);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    String meta = rs.getString(7);
                    out.add(new Artifact(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                            map(Json.parse(rs.getString(6))), meta == null ? null : map(Json.parse(meta)),
                            rs.getString(8), rs.getString(9), rs.getString(10), rs.getString(11)));
                }
            }
        } catch (SQLException e) { throw rejected(e); }
        if (out.isEmpty()) throw new NoSuchElementException("no ledger rows for chain " + chainId);
        return out;
    }

    @Override
    public PublicKey serverPublicKey(String chainId) {
        try (var c = open(); var ps = c.prepareStatement("SELECT server_public_key FROM chains WHERE chain_id = ?")) {
            ps.setString(1, chainId);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) throw new NoSuchElementException("no such chain in ledger " + chainId);
                byte[] der = Base64.getDecoder().decode(rs.getString(1));
                return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(der));
            }
        } catch (SQLException | GeneralSecurityException e) { throw new IllegalStateException(e.getMessage(), e); }
    }

    @Override
    public List<TransactionSummary> summaries() {
        var out = new ArrayList<TransactionSummary>();
        try (var c = open(); var st = c.createStatement(); var rs = st.executeQuery(
                "SELECT chain_id, txn_type, created_at, artifact_count, last_artifact_type, sealed_bundle_hash "
                + "FROM transaction_summary ORDER BY created_at DESC")) {
            while (rs.next())
                out.add(new TransactionSummary(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4),
                        rs.getString(5), rs.getString(6)));
        } catch (SQLException e) { throw rejected(e); }
        return out;
    }

    @Override
    public void attemptUpdateForDemo(String chainId) {
        try (var c = open(); var ps = c.prepareStatement(
                "UPDATE artifacts SET payload_json = '{\"total\":1}' WHERE chain_id = ? AND artifact_type = 'cart'")) {
            ps.setString(1, chainId);
            int rows = ps.executeUpdate();
            throw new IllegalStateException(rows == 0 ? "no cart row to update yet" : "UPDATE unexpectedly succeeded");
        } catch (SQLException e) {
            throw new IllegalStateException("database rejected the UPDATE: " + e.getMessage(), e);
        }
    }

    private static IllegalStateException rejected(SQLException e) {
        return new IllegalStateException("ledger rejected the operation: " + e.getMessage(), e);
    }
}
