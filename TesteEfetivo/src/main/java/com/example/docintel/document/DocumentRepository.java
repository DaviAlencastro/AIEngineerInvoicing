package com.example.docintel.document;

import com.example.docintel.processing.TextChunk;
import com.example.docintel.retrieval.StoredChunk;
import com.example.docintel.shared.ApiException;
import java.nio.ByteBuffer;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class DocumentRepository {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public DocumentRepository(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    public List<DocumentRecord> list() {
        return jdbc.query("SELECT * FROM documents ORDER BY created_at, id", this::map);
    }

    public Optional<DocumentRecord> find(UUID id) {
        return jdbc.query("SELECT * FROM documents WHERE id=?", this::map, id).stream().findFirst();
    }

    public Optional<DocumentRecord> findHash(String hash) {
        return jdbc.query("SELECT * FROM documents WHERE sha256=?", this::map, hash).stream().findFirst();
    }

    public int count() { return jdbc.queryForObject("SELECT COUNT(*) FROM documents", Integer.class); }

    public DocumentRecord insert(UUID id, String name, String type, long size, String hash, String storageName) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbc.update("""
                INSERT INTO documents(id,name,media_type,byte_size,sha256,storage_name,state,created_at,updated_at)
                VALUES (?,?,?,?,?,?,'PENDING',?,?)
                """, id, name, type, size, hash, storageName, now, now);
        return find(id).orElseThrow();
    }

    public boolean start(UUID id) {
        return jdbc.update("UPDATE documents SET state='PROCESSING', updated_at=? WHERE id=? AND state='PENDING'",
                OffsetDateTime.now(ZoneOffset.UTC), id) == 1;
    }

    public void fail(UUID id, String code, String message) {
        jdbc.update("UPDATE documents SET state='FAILED',failure_code=?,failure_message=?,updated_at=? WHERE id=?",
                code, message, OffsetDateTime.now(ZoneOffset.UTC), id);
    }

    public int interruptUnfinished() {
        return jdbc.update("""
                UPDATE documents SET state='FAILED',failure_code='PROCESSING_INTERRUPTED',
                failure_message='Processing was interrupted by an application restart.',updated_at=?
                WHERE state IN ('PENDING','PROCESSING')
                """, OffsetDateTime.now(ZoneOffset.UTC));
    }

    public synchronized void complete(UUID id, List<TextChunk> chunks, List<float[]> vectors,
            String fingerprint, int pages, int characters, String limitation) {
        if (chunks.isEmpty() || chunks.size() != vectors.size()) {
            throw new IllegalArgumentException("Invalid embedding batch size.");
        }
        int dimensions = vectors.getFirst().length;
        for (float[] vector : vectors) validateVector(vector, dimensions);
        transactions.executeWithoutResult(status -> {
            verifyConfiguration(fingerprint, dimensions);
            Integer configured = jdbc.queryForObject("SELECT COUNT(*) FROM embedding_configuration", Integer.class);
            if (configured == 0) {
                jdbc.update("INSERT INTO embedding_configuration(id,fingerprint,dimensions) VALUES(1,?,?)", fingerprint, dimensions);
            }
            for (int i = 0; i < chunks.size(); i++) {
                TextChunk chunk = chunks.get(i);
                jdbc.update("""
                        INSERT INTO chunks(id,document_id,ordinal,content,page_number,line_start,line_end,embedding)
                        VALUES(?,?,?,?,?,?,?,?)
                        """, chunk.id(), id, chunk.ordinal(), chunk.content(), chunk.page(), chunk.lineStart(), chunk.lineEnd(), encode(vectors.get(i)));
            }
            int changed = jdbc.update("""
                    UPDATE documents SET state='READY',page_count=?,character_count=?,limitation=?,updated_at=?
                    WHERE id=? AND state='PROCESSING'
                    """, pages == 0 ? null : pages, characters, limitation, OffsetDateTime.now(ZoneOffset.UTC), id);
            if (changed != 1) throw new IllegalStateException("Document is not processing.");
        });
    }

    public void verifyConfiguration(String fingerprint, Integer dimensions) {
        jdbc.query("SELECT fingerprint,dimensions FROM embedding_configuration WHERE id=1", rs -> {
            if (!rs.getString("fingerprint").equals(fingerprint)
                    || (dimensions != null && rs.getInt("dimensions") != dimensions)) {
                throw new ApiException(HttpStatus.CONFLICT, "EMBEDDING_CONFIGURATION_MISMATCH",
                        "Configured embeddings are incompatible with the persisted vectors.");
            }
        });
    }

    public List<StoredChunk> readyChunks() {
        return jdbc.query("""
                SELECT c.*,d.name AS document_name FROM chunks c JOIN documents d ON c.document_id=d.id
                WHERE d.state='READY' ORDER BY d.created_at,c.ordinal
                """, (rs, row) -> new StoredChunk(rs.getObject("id", UUID.class), rs.getObject("document_id", UUID.class),
                rs.getString("document_name"), rs.getString("content"), (Integer) rs.getObject("page_number"),
                (Integer) rs.getObject("line_start"), (Integer) rs.getObject("line_end"), decode(rs.getBytes("embedding"))));
    }

    public static void validateVector(float[] vector, int dimensions) {
        if (dimensions < 1 || vector == null || vector.length != dimensions) throw invalidVector();
        double norm = 0;
        for (float value : vector) {
            if (!Float.isFinite(value)) throw invalidVector();
            norm += (double) value * value;
        }
        if (norm == 0) throw invalidVector();
    }

    private static ApiException invalidVector() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "INVALID_EMBEDDING_RESPONSE", "Provider returned an invalid embedding.");
    }

    private byte[] encode(float[] vector) {
        ByteBuffer bytes = ByteBuffer.allocate(vector.length * Float.BYTES);
        for (float value : vector) bytes.putFloat(value);
        return bytes.array();
    }

    private float[] decode(byte[] bytes) {
        if (bytes.length == 0 || bytes.length % Float.BYTES != 0) throw new IllegalStateException("Invalid stored vector.");
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        float[] result = new float[bytes.length / Float.BYTES];
        for (int i = 0; i < result.length; i++) result[i] = buffer.getFloat();
        validateVector(result, result.length);
        return result;
    }

    private DocumentRecord map(ResultSet rs, int row) throws SQLException {
        return new DocumentRecord(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("media_type"),
                rs.getLong("byte_size"), rs.getString("sha256"), rs.getString("storage_name"),
                DocumentRecord.State.valueOf(rs.getString("state")), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class), (Integer) rs.getObject("page_count"),
                (Integer) rs.getObject("character_count"), rs.getString("limitation"), rs.getString("failure_code"), rs.getString("failure_message"));
    }
}
