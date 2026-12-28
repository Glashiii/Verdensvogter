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
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.zip.ZipInputStream

@RestController
@RequestMapping("/backups")
class BackupController(private val backups: BackupRepository) {
    @GetMapping("/latest")
    fun latest(@AuthenticationPrincipal token: Jwt): ResponseEntity<BackupVersion> {
        val version = backups.latest(token.subject.toLong()) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(version)
    }

    @PutMapping("/latest", consumes = ["application/zip"])
    fun upload(
        @AuthenticationPrincipal token: Jwt,
        @RequestHeader("X-Base-Revision") baseRevision: Long,
        request: HttpServletRequest,
    ): ResponseEntity<BackupVersion> {
        if (baseRevision < 0 || baseRevision == Long.MAX_VALUE) throw ResponseStatusException(HttpStatus.BAD_REQUEST)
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
        val owner = token.subject.toLong()
        val version = backups.save(owner, baseRevision, archive)
        if (version == null) {
            return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore())
                .body(backups.latest(owner))
        }
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(version)
    }

    @GetMapping("/{revision}/archive", produces = ["application/zip"])
    fun download(
        @AuthenticationPrincipal token: Jwt,
        @PathVariable revision: Long,
    ): ResponseEntity<ByteArray> {
        val archive = backups.archive(token.subject.toLong(), revision)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(ZIP).body(archive)
    }

    private companion object {
        const val MAX_ARCHIVE_BYTES = 64 * 1024 * 1024
        val TOO_LARGE: HttpStatusCode = HttpStatusCode.valueOf(413)
        val ZIP: MediaType = MediaType.parseMediaType("application/zip")
    }
}
