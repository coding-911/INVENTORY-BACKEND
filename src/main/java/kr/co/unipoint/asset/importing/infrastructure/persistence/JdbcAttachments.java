package kr.co.unipoint.asset.importing.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.importing.domain.Attachments;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link Attachments}의 JdbcClient 구현. */
@Repository
class JdbcAttachments implements Attachments {

    private final JdbcClient jdbc;

    JdbcAttachments(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public UUID newId() {
        return jdbc.sql("SELECT uuidv7()").query(UUID.class).single();
    }

    @Override
    public void insert(NewAttachment a) {
        jdbc.sql("""
                        INSERT INTO importing.files
                            (id, target_type, target_id, original_name, content_type, storage_key, content_hash,
                             size_bytes, note, uploaded_by)
                        VALUES (:id, :type, :target, :name, :contentType, :key, :hash, :size, :note, :actor)
                        """)
                .param("id", a.id())
                .param("type", a.targetType().name())
                .param("target", a.targetId())
                .param("name", a.originalName())
                .param("contentType", a.contentType())
                .param("key", a.storageKey())
                .param("hash", a.contentHash())
                .param("size", a.sizeBytes())
                .param("note", a.note())
                .param("actor", a.uploadedBy())
                .update();
    }

    @Override
    public boolean detach(UUID id, UUID actorId) {
        return jdbc.sql("""
                        UPDATE importing.files SET deleted_at = now(), deleted_by = :actor
                        WHERE id = :id AND deleted_at IS NULL
                        """).param("id", id).param("actor", actorId).update() == 1;
    }
}
