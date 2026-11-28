package es.clavei.coworkrag.adapters.store;

import es.clavei.coworkrag.domain.error.ConfigurationException;
import es.clavei.coworkrag.domain.error.ProviderException;
import es.clavei.coworkrag.domain.model.Chunk;
import es.clavei.coworkrag.domain.model.Document;
import es.clavei.coworkrag.domain.model.DocumentMetadata;
import es.clavei.coworkrag.domain.model.DocumentStatus;
import es.clavei.coworkrag.domain.model.IndexedDocument;
import es.clavei.coworkrag.domain.model.RetrievedChunk;
import es.clavei.coworkrag.domain.port.ChunkStore;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.pgvector.PGvector;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Registro, fragmentos y vectores en PostgreSQL. Un perfil de embeddings por instancia.
 */
public final class JdbcChunkStore implements ChunkStore {

    private static final String SELECT_CHUNK = """
            SELECT c.chunk_id, c.doc_id, c.chunk_index, c.section_path, c.page, c.text,
                   d.title AS doc_title, d.status AS doc_status
            """;

    private static final String TEXT_QUERY = """
            to_tsquery('simple', (
                SELECT string_agg(quote_literal(lexeme), ' | ')
                FROM unnest(tsvector_to_array(to_tsvector('spanish', :query))) AS lexeme
            ))
            """;

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final String profileId;
    private final String provider;
    private final String model;
    private final int dimension;

    public JdbcChunkStore(
            JdbcClient jdbc,
            TransactionTemplate transactions,
            String profileId,
            String provider,
            String model,
            int dimension) {
        if (blank(profileId) || blank(provider) || blank(model)) {
            throw new IllegalArgumentException("profileId, provider and model are required");
        }
        if (dimension < 8 || dimension > 4096) {
            throw new IllegalArgumentException("dimension must be between 8 and 4096");
        }
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.profileId = profileId;
        this.provider = provider;
        this.model = model;
        this.dimension = dimension;
    }

    @Override
    public Map<String, String> getDocumentHashes() {
        return withDatabase(() -> {
            Map<String, String> hashes = new LinkedHashMap<>();
            jdbc.sql("SELECT doc_id, sha256 FROM documents")
                    .query((rs, rowNum) -> Map.entry(rs.getString("doc_id"), rs.getString("sha256")))
                    .list()
                    .forEach(entry -> hashes.put(entry.getKey(), entry.getValue()));
            return hashes;
        });
    }

    @Override
    public int upsertDocument(Document document, List<Chunk> chunks, List<float[]> embeddings) {
        if (chunks.size() != embeddings.size()) {
            throw new IllegalArgumentException(chunks.size() + " chunks but " + embeddings.size() + " embeddings");
        }
        for (float[] vector : embeddings) {
            if (vector == null || vector.length != dimension) {
                throw new IllegalArgumentException("every embedding must have " + dimension + " values");
            }
        }
        withDatabase(() -> {
            transactions.executeWithoutResult(status -> {
                ensureProfile();
                writeDocument(document);
                jdbc.sql("DELETE FROM chunks WHERE doc_id = ?").param(document.docId()).update();
                for (int index = 0; index < chunks.size(); index++) {
                    insertChunk(chunks.get(index), embeddings.get(index));
                }
            });
            return null;
        });
        return chunks.size();
    }

    @Override
    public void setStatus(String docId, DocumentStatus status) {
        withDatabase(() -> {
            jdbc.sql("UPDATE documents SET status = ? WHERE doc_id = ?")
                    .param(statusValue(status))
                    .param(docId)
                    .update();
            return null;
        });
    }

    @Override
    public void deleteDocument(String docId) {
        withDatabase(() -> {
            jdbc.sql("DELETE FROM documents WHERE doc_id = ?").param(docId).update();
            return null;
        });
    }

    @Override
    public List<RetrievedChunk> searchVector(float[] embedding, int topK, boolean includeObsolete) {
        PGvector vector = new PGvector(embedding);
        return withDatabase(() -> jdbc.sql("""
                        %s, 1 - (e.embedding <=> ?::vector) AS score
                        FROM chunks c
                        JOIN documents d USING (doc_id)
                        JOIN chunk_embeddings e ON e.chunk_id = c.chunk_id
                        WHERE e.profile_id = ? AND (? OR d.status = 'current')
                        ORDER BY e.embedding <=> ?::vector, c.chunk_id
                        LIMIT ?
                        """.formatted(SELECT_CHUNK))
                .param(vector)
                .param(profileId)
                .param(includeObsolete)
                .param(vector)
                .param(topK)
                .query((rs, rowNum) -> toRetrieved(rs, rs.getDouble("score"), null))
                .list());
    }

    @Override
    public List<RetrievedChunk> searchText(String query, int topK, boolean includeObsolete) {
        return withDatabase(() -> {
            List<RetrievedChunk> rows = jdbc.sql("""
                            WITH q AS (SELECT %s AS tsq)
                            %s, ts_rank_cd(c.tsv, q.tsq) AS score
                            FROM chunks c JOIN documents d USING (doc_id), q
                            WHERE c.tsv @@ q.tsq AND (:includeObsolete OR d.status = 'current')
                            ORDER BY score DESC, c.chunk_id
                            LIMIT :topK
                            """.formatted(TEXT_QUERY, SELECT_CHUNK))
                    .param("query", query)
                    .param("includeObsolete", includeObsolete)
                    .param("topK", topK)
                    .query((rs, rowNum) -> toRetrieved(rs, null, null))
                    .list();
            List<RetrievedChunk> ranked = new java.util.ArrayList<>(rows.size());
            for (int index = 0; index < rows.size(); index++) {
                RetrievedChunk row = rows.get(index);
                ranked.add(new RetrievedChunk(
                        row.chunk(),
                        row.docTitle(),
                        row.docStatus(),
                        row.vectorScore(),
                        index + 1,
                        0.0));
            }
            return List.copyOf(ranked);
        });
    }

    @Override
    public List<IndexedDocument> listDocuments() {
        return withDatabase(() -> jdbc.sql("""
                        SELECT doc_id, path, title, sha256, code, version, valid_from, valid_to,
                               replaces, owner, updated_on, superseded, status
                        FROM documents
                        ORDER BY doc_id
                        """)
                .query((rs, rowNum) -> new IndexedDocument(
                        rs.getString("doc_id"),
                        rs.getString("path"),
                        rs.getString("title"),
                        rs.getString("sha256"),
                        new DocumentMetadata(
                                rs.getString("code"),
                                rs.getString("version"),
                                rs.getObject("valid_from", java.time.LocalDate.class),
                                rs.getObject("valid_to", java.time.LocalDate.class),
                                rs.getString("replaces"),
                                rs.getString("owner"),
                                rs.getObject("updated_on", java.time.LocalDate.class),
                                rs.getBoolean("superseded")),
                        DocumentStatus.valueOf(rs.getString("status").toUpperCase(Locale.ROOT))))
                .list());
    }

    @Override
    public List<Chunk> chunksMissingEmbeddings(String docId) {
        return withDatabase(() -> jdbc.sql("""
                        SELECT c.chunk_id, c.doc_id, c.chunk_index, c.section_path, c.page, c.text
                        FROM chunks c
                        WHERE c.doc_id = ?
                          AND NOT EXISTS (
                              SELECT 1 FROM chunk_embeddings e
                              WHERE e.chunk_id = c.chunk_id AND e.profile_id = ?
                          )
                        ORDER BY c.chunk_index
                        """)
                .param(docId)
                .param(profileId)
                .query((rs, rowNum) -> new Chunk(
                        rs.getString("chunk_id"),
                        rs.getString("doc_id"),
                        rs.getInt("chunk_index"),
                        rs.getString("section_path"),
                        rs.getObject("page", Integer.class),
                        rs.getString("text")))
                .list());
    }

    @Override
    public int saveEmbeddings(List<Chunk> chunks, List<float[]> embeddings) {
        if (chunks.size() != embeddings.size()) {
            throw new IllegalArgumentException(chunks.size() + " chunks but " + embeddings.size() + " embeddings");
        }
        for (float[] vector : embeddings) {
            if (vector == null || vector.length != dimension) {
                throw new IllegalArgumentException("every embedding must have " + dimension + " values");
            }
        }
        withDatabase(() -> {
            transactions.executeWithoutResult(status -> {
                ensureProfile();
                for (int index = 0; index < chunks.size(); index++) {
                    jdbc.sql("""
                                    INSERT INTO chunk_embeddings (chunk_id, profile_id, embedding)
                                    VALUES (?, ?, ?::vector)
                                    ON CONFLICT (chunk_id, profile_id) DO UPDATE SET embedding = EXCLUDED.embedding
                                    """)
                            .param(chunks.get(index).chunkId())
                            .param(profileId)
                            .param(new PGvector(embeddings.get(index)))
                            .update();
                }
            });
            return null;
        });
        return chunks.size();
    }

    private void ensureProfile() {
        jdbc.sql("""
                        INSERT INTO embedding_profiles (profile_id, provider, model, dimension)
                        VALUES (?, ?, ?, ?)
                        ON CONFLICT (profile_id) DO NOTHING
                        """)
                .param(profileId)
                .param(provider)
                .param(model)
                .param(dimension)
                .update();
        int stored = jdbc.sql("SELECT dimension FROM embedding_profiles WHERE profile_id = ?")
                .param(profileId)
                .query(Integer.class)
                .single();
        if (stored != dimension) {
            throw new ConfigurationException(
                    "The embedding profile " + profileId + " stores vectors of size " + stored
                            + ", but the configured dimension is " + dimension
                            + ". Re-index: drop the tables (or the volume) and ingest again.");
        }
    }

    private void writeDocument(Document document) {
        DocumentMetadata meta = document.metadata();
        jdbc.sql("""
                        INSERT INTO documents (doc_id, path, title, sha256, code, version, valid_from,
                            valid_to, replaces, owner, updated_on, superseded, status, ingested_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
                        ON CONFLICT (doc_id) DO UPDATE SET
                            path = EXCLUDED.path, title = EXCLUDED.title, sha256 = EXCLUDED.sha256,
                            code = EXCLUDED.code, version = EXCLUDED.version,
                            valid_from = EXCLUDED.valid_from, valid_to = EXCLUDED.valid_to,
                            replaces = EXCLUDED.replaces, owner = EXCLUDED.owner,
                            updated_on = EXCLUDED.updated_on, superseded = EXCLUDED.superseded,
                            status = EXCLUDED.status, ingested_at = now()
                        """)
                .param(document.docId())
                .param(document.path())
                .param(document.title())
                .param(document.sha256())
                .param(meta.code())
                .param(meta.version())
                .param(meta.validFrom())
                .param(meta.validTo())
                .param(meta.replaces())
                .param(meta.owner())
                .param(meta.updatedOn())
                .param(meta.superseded())
                .param(statusValue(document.status()))
                .update();
    }

    private void insertChunk(Chunk chunk, float[] embedding) {
        jdbc.sql("""
                        INSERT INTO chunks (chunk_id, doc_id, chunk_index, section_path, page, text)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """)
                .param(chunk.chunkId())
                .param(chunk.docId())
                .param(chunk.chunkIndex())
                .param(chunk.sectionPath())
                .param(chunk.page())
                .param(chunk.text())
                .update();
        jdbc.sql("INSERT INTO chunk_embeddings (chunk_id, profile_id, embedding) VALUES (?, ?, ?::vector)")
                .param(chunk.chunkId())
                .param(profileId)
                .param(new PGvector(embedding))
                .update();
    }

    private static RetrievedChunk toRetrieved(ResultSet rs, Double vectorScore, Integer textRank) throws SQLException {
        Chunk chunk = new Chunk(
                rs.getString("chunk_id"),
                rs.getString("doc_id"),
                rs.getInt("chunk_index"),
                rs.getString("section_path"),
                rs.getObject("page", Integer.class),
                rs.getString("text"));
        return new RetrievedChunk(
                chunk,
                rs.getString("doc_title"),
                DocumentStatus.valueOf(rs.getString("doc_status").toUpperCase(Locale.ROOT)),
                vectorScore,
                textRank,
                0.0);
    }

    private static String statusValue(DocumentStatus status) {
        return status.name().toLowerCase(Locale.ROOT);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private <T> T withDatabase(java.util.function.Supplier<T> action) {
        try {
            return action.get();
        } catch (DataAccessException exception) {
            throw new ProviderException("Database unavailable: " + exception.getMessage(), exception);
        }
    }
}
