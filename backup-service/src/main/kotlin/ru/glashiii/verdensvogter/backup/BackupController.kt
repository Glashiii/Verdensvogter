package ru.glashiii.verdensvogter.backup

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipInputStream

@RestController
@RequestMapping("/backups")
class BackupController(private val backups: BackupRepository) {
    @GetMapping("/worlds")
    fun list(@AuthenticationPrincipal token: Jwt): ResponseEntity<List<BackupWorld>> =
        ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(backups.list(token.subject.toLong()))

    @GetMapping("/latest")
    fun latest(@AuthenticationPrincipal token: Jwt): ResponseEntity<BackupWorld> {
        val version = backups.latest(token.subject.toLong(), LEGACY_ID) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(version)
    }

    @PutMapping("/latest", consumes = ["application/zip"])
    fun upload(
        @AuthenticationPrincipal token: Jwt,
        @RequestHeader("X-Base-Revision") baseRevision: Long,
        request: HttpServletRequest,
    ): ResponseEntity<BackupWorld> = save(token, LEGACY_ID, baseRevision, "Мой мир", request)

    @PutMapping("/worlds/{id}/latest", consumes = ["application/zip"])
    fun uploadWorld(
        @AuthenticationPrincipal token: Jwt,
        @PathVariable id: UUID,
        @RequestHeader("X-Base-Revision") baseRevision: Long,
        @RequestParam(required = false) title: String?,
        request: HttpServletRequest,
    ): ResponseEntity<BackupWorld> = save(token, id, baseRevision, title, request)

    private fun save(
        token: Jwt, id: UUID, baseRevision: Long, title: String?, request: HttpServletRequest,
    ): ResponseEntity<BackupWorld> {
        if (baseRevision < 0 || baseRevision == Long.MAX_VALUE) throw ResponseStatusException(HttpStatus.BAD_REQUEST)
        val name = title?.trim()
        if (name != null && name.length !in 1..80) throw ResponseStatusException(HttpStatus.BAD_REQUEST)
        if (request.contentLengthLong > MAX_ARCHIVE_BYTES) throw ResponseStatusException(TOO_LARGE)
        val archive = request.inputStream.readNBytes(MAX_ARCHIVE_BYTES + 1)
        if (archive.size > MAX_ARCHIVE_BYTES) throw ResponseStatusException(TOO_LARGE)
        val hasManifest = try {
            ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
                zip.nextEntry?.let { !it.isDirectory && it.name == "world.json" } == true
            }
        } catch (_: IOException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
        if (!hasManifest) throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing world manifest")
        return when (val result = backups.save(token.subject.toLong(), id, baseRevision, name, archive)) {
            is BackupSaveResult.Saved ->
                ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(result.world)
            is BackupSaveResult.Conflict ->
                ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore()).body(result.latest)
            BackupSaveResult.Missing -> throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
    }

    @GetMapping("/{revision}/archive", produces = ["application/zip"])
    fun download(
        @AuthenticationPrincipal token: Jwt,
        @PathVariable revision: Long,
    ): ResponseEntity<ByteArray> = download(token, LEGACY_ID, revision)

    @GetMapping("/worlds/{id}/{revision}/archive", produces = ["application/zip"])
    fun downloadWorld(
        @AuthenticationPrincipal token: Jwt,
        @PathVariable id: UUID,
        @PathVariable revision: Long,
    ): ResponseEntity<ByteArray> = download(token, id, revision)

    private fun download(token: Jwt, id: UUID, revision: Long): ResponseEntity<ByteArray> {
        val archive = backups.archive(token.subject.toLong(), id, revision)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(ZIP).body(archive)
    }

    private companion object {
        val LEGACY_ID: UUID = UUID(0, 0)
        const val MAX_ARCHIVE_BYTES = 64 * 1024 * 1024
        val TOO_LARGE: HttpStatusCode = HttpStatusCode.valueOf(413)
        val ZIP: MediaType = MediaType.parseMediaType("application/zip")
    }
}
