package ru.glashiii.verdensvogter.backup

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

data class BackupVersion(val revision: Long, val savedAt: Long)

@Component
class BackupRepository(
    private val jdbc: JdbcTemplate,
    private val transaction: TransactionTemplate,
) {
    fun latest(owner: Long): BackupVersion? = jdbc.query(
        """
        SELECT revision, saved_at FROM backup_snapshots
        WHERE owner_id = ? ORDER BY revision DESC LIMIT 1
        """.trimIndent(),
        RowMapper { row, _ -> BackupVersion(row.getLong("revision"), row.getLong("saved_at")) },
        owner,
    ).singleOrNull()

    fun save(owner: Long, baseRevision: Long, archive: ByteArray): BackupVersion? = transaction.execute {
        jdbc.update("INSERT INTO backup_heads (owner_id, revision) VALUES (?, 0) ON CONFLICT DO NOTHING", owner)
        val updated = jdbc.update(
            "UPDATE backup_heads SET revision = revision + 1 WHERE owner_id = ? AND revision = ?",
            owner, baseRevision,
        )
        if (updated == 0) return@execute null

        val version = BackupVersion(baseRevision + 1, System.currentTimeMillis())
        jdbc.update(
            "INSERT INTO backup_snapshots (owner_id, revision, saved_at, archive) VALUES (?, ?, ?, ?)",
            owner, version.revision, version.savedAt, archive,
        )
        version
    }

    fun archive(owner: Long, revision: Long): ByteArray? = jdbc.query(
        "SELECT archive FROM backup_snapshots WHERE owner_id = ? AND revision = ?",
        RowMapper { row, _ -> row.getBytes("archive") },
        owner, revision,
    ).singleOrNull()
}
