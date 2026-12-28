package ru.glashiii.verdensvogter.backup

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

data class BackupWorld(val id: UUID, val title: String, val revision: Long, val savedAt: Long)

sealed interface BackupSaveResult {
    data class Saved(val world: BackupWorld) : BackupSaveResult
    data class Conflict(val latest: BackupWorld) : BackupSaveResult
    data object Missing : BackupSaveResult
}

@Component
class BackupRepository(
    private val jdbc: JdbcTemplate,
    private val transaction: TransactionTemplate,
) {
    fun list(owner: Long): List<BackupWorld> = jdbc.query(
        """
        SELECT world.id, world.title, latest.revision, latest.saved_at
        FROM backup_worlds world
        JOIN LATERAL (
            SELECT revision, saved_at FROM backup_snapshots
            WHERE owner_id = world.owner_id AND world_id = world.id
            ORDER BY revision DESC LIMIT 1
        ) latest ON TRUE
        WHERE world.owner_id = ?
        ORDER BY latest.saved_at DESC, latest.revision DESC
        """.trimIndent(),
        worldMapper,
        owner,
    )

    fun latest(owner: Long, id: UUID): BackupWorld? = jdbc.query(
        """
        SELECT world.id, world.title, snapshot.revision, snapshot.saved_at
        FROM backup_worlds world
        JOIN backup_snapshots snapshot ON snapshot.owner_id = world.owner_id AND snapshot.world_id = world.id
        WHERE world.owner_id = ? AND world.id = ?
        ORDER BY snapshot.revision DESC LIMIT 1
        """.trimIndent(),
        worldMapper,
        owner,
        id,
    ).singleOrNull()

    fun save(owner: Long, id: UUID, baseRevision: Long, title: String?, archive: ByteArray): BackupSaveResult =
        requireNotNull(transaction.execute {
            jdbc.update("INSERT INTO backup_heads (owner_id, revision) VALUES (?, 0) ON CONFLICT DO NOTHING", owner)
            // Serialize revisions for this account, and compare the base only with the selected world.
            val head = requireNotNull(jdbc.queryForObject(
                "SELECT revision FROM backup_heads WHERE owner_id = ? FOR UPDATE", Long::class.java, owner,
            ))
            val latest = latest(owner, id)
            val worldTitle = if (latest == null) {
                if (title == null || baseRevision != 0L) return@execute BackupSaveResult.Missing
                jdbc.update("INSERT INTO backup_worlds (owner_id, id, title) VALUES (?, ?, ?)", owner, id, title)
                title
            } else {
                if (latest.revision != baseRevision) return@execute BackupSaveResult.Conflict(latest)
                latest.title
            }

            val version = BackupWorld(id, worldTitle, head + 1, System.currentTimeMillis())
            jdbc.update(
                "INSERT INTO backup_snapshots (owner_id, world_id, revision, saved_at, archive) VALUES (?, ?, ?, ?, ?)",
                owner, id, version.revision, version.savedAt, archive,
            )
            jdbc.update("UPDATE backup_heads SET revision = ? WHERE owner_id = ?", version.revision, owner)
            BackupSaveResult.Saved(version)
        })

    fun archive(owner: Long, id: UUID, revision: Long): ByteArray? = jdbc.query(
        "SELECT archive FROM backup_snapshots WHERE owner_id = ? AND world_id = ? AND revision = ?",
        RowMapper { row, _ -> row.getBytes("archive") },
        owner, id, revision,
    ).singleOrNull()

    private val worldMapper = RowMapper { row, _ ->
        BackupWorld(row.getObject("id", UUID::class.java), row.getString("title"), row.getLong("revision"), row.getLong("saved_at"))
    }
}
