package kr.co.unipoint.asset.importing.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.importing.application.AttachmentQueries;
import kr.co.unipoint.asset.importing.application.AttachmentView;
import kr.co.unipoint.asset.importing.application.AttachmentView.AttachmentTarget;
import kr.co.unipoint.asset.importing.application.AttachmentView.UserRef;
import kr.co.unipoint.asset.importing.domain.AttachmentTargetType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link AttachmentQueries}의 JdbcClient 구현. 대상 label은 project 테이블을 읽기만 한다(directory-structure 5절). */
@Repository
class JdbcAttachmentQueries implements AttachmentQueries {

    private static final String SELECT = """
            SELECT f.id, f.target_type, f.target_id, f.original_name, f.content_type, f.size_bytes, f.uploaded_by,
                   u.name AS uploaded_by_name, f.uploaded_at, f.note,
                   d.document_no || ' · ' || pt.partner_name || ' · ' || p.project_name AS target_label
            FROM importing.files f
            LEFT JOIN auth.users u ON u.id = f.uploaded_by
            LEFT JOIN project.trade_documents d ON f.target_type = 'TRADE_DOCUMENT' AND d.id = f.target_id
            LEFT JOIN partner.partners pt ON pt.id = d.partner_id
            LEFT JOIN project.projects p ON p.id = d.project_id
            """;

    private final JdbcClient jdbc;

    JdbcAttachmentQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<AttachmentView> findByTarget(AttachmentTargetType targetType, UUID targetId, Pageable pageable) {
        String where = " WHERE f.target_type = :type AND f.target_id = :target AND f.deleted_at IS NULL";
        long total = jdbc.sql("SELECT count(*) FROM importing.files f" + where)
                .param("type", targetType.name())
                .param("target", targetId)
                .query(Long.class)
                .single();
        List<AttachmentView> items = jdbc.sql(
                        SELECT + where + " ORDER BY f.uploaded_at, f.id LIMIT :limit OFFSET :offset")
                .param("type", targetType.name())
                .param("target", targetId)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query(JdbcAttachmentQueries::view)
                .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public List<AttachmentView> findByContentHash(String contentHash) {
        return jdbc.sql(SELECT + " WHERE f.content_hash = :hash AND f.deleted_at IS NULL ORDER BY f.uploaded_at, f.id")
                .param("hash", contentHash)
                .query(JdbcAttachmentQueries::view)
                .list();
    }

    @Override
    public Optional<AttachmentView> findById(UUID id) {
        return jdbc.sql(SELECT + " WHERE f.id = :id")
                .param("id", id)
                .query(JdbcAttachmentQueries::view)
                .optional();
    }

    @Override
    public Optional<StoredAttachment> findStored(UUID id) {
        return jdbc.sql(SELECT.replace("SELECT f.id,", "SELECT f.storage_key, f.id,")
                        + " WHERE f.id = :id AND f.deleted_at IS NULL")
                .param("id", id)
                .query((rs, n) -> new StoredAttachment(view(rs, n), rs.getString("storage_key")))
                .optional();
    }

    private static AttachmentView view(ResultSet rs, int rowNum) throws SQLException {
        return new AttachmentView(
                rs.getObject("id", UUID.class),
                new AttachmentTarget(
                        AttachmentTargetType.valueOf(rs.getString("target_type")),
                        rs.getObject("target_id", UUID.class),
                        rs.getString("target_label")),
                rs.getString("original_name"),
                rs.getString("content_type"),
                rs.getLong("size_bytes"),
                new UserRef(rs.getObject("uploaded_by", UUID.class), rs.getString("uploaded_by_name")),
                rs.getTimestamp("uploaded_at").toInstant(),
                rs.getString("note"));
    }
}
