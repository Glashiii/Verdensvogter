package ru.glashiii.Verdensvogter.cloud

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.ResponseBody
import org.json.JSONException
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.Call
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming
import ru.glashiii.Verdensvogter.BuildConfig
import ru.glashiii.Verdensvogter.maps.MAX_ARCHIVE_BYTES
import ru.glashiii.Verdensvogter.maps.copyBounded
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class CloudVersion(val revision: Long, val savedAt: Long)

internal data class CloudWorld(val id: String, val title: String, val version: CloudVersion)

internal class CloudHttpException(val status: Int, val version: CloudVersion? = null) : IOException("Cloud HTTP status $status")

internal class CloudEmailInUse : IOException("An account already uses this email")

internal data class CloudEndpoints(val auth: HttpUrl, val backups: HttpUrl) {
    companion object {
        fun configured(): CloudEndpoints? {
            val auth = HttpUrl.parse(BuildConfig.CLOUD_AUTH_URL) ?: return null
            val backups = HttpUrl.parse(BuildConfig.CLOUD_BACKUP_URL) ?: return null
            return CloudEndpoints(auth, backups)
        }
    }
}

internal class CloudClient(context: Context, private val endpoints: CloudEndpoints? = CloudEndpoints.configured()) {
    private val sessionFile = SessionFile(context)
    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val auth by lazy { retrofit(requireEndpoints().auth).create(AuthApi::class.java) }
    private val backups by lazy { retrofit(requireEndpoints().backups).create(BackupApi::class.java) }

    val configured: Boolean
        get() = endpoints != null

    fun signedInEmail(): String? {
        if (!configured || !sessionFile.exists()) return null
        return try {
            loadSession().email
        } catch (_: IOException) {
            signOut()
            null
        } catch (_: JSONException) {
            signOut()
            null
        } catch (_: IllegalArgumentException) {
            signOut()
            null
        }
    }

    fun account(): String = loadSession().account

    fun register(name: String, email: String, password: String) {
        val request = JSONObject().put("username", name).put("email", email).put("password", password)
        val response = auth.register(request.requestBody()).execute()
        if (response.code() == 409) {
            response.errorBody()?.close()
            throw CloudEmailInUse()
        }
        // The current auth service returns HTTP 200 and plain text for both outcomes.
        response.requireBody().use {
            when (it.string().trim()) {
                "User added successfully" -> Unit
                "User with this email already exists" -> throw CloudEmailInUse()
                else -> throw IOException("Unrecognized registration response")
            }
        }
    }

    fun login(email: String, password: String): String {
        val config = requireEndpoints()
        val body = JSONObject().put("email", email).put("password", password).requestBody()
        val tokens = auth.login(body).execute().requireBody().json()
        val session = Session(
            config.auth.toString(), config.backups.toString(), tokens.getString("accessToken"), tokens.getString("refreshToken"),
        )
        val accountEmail = session.email
        sessionFile.save(session)
        return accountEmail
    }

    fun signOut() = sessionFile.delete()

    fun worlds(): List<CloudWorld> = authorized { api, token -> api.worlds(token) }.use { response ->
        val entries = JSONArray(response.string())
        List(entries.length()) { entries.getJSONObject(it).world() }
    }

    fun upload(archive: File, worldId: String, baseRevision: Long, title: String?): CloudWorld =
        authorized { api, token ->
            api.upload(token, worldId, baseRevision, title, RequestBody.create(MediaType.get("application/zip"), archive))
        }.json().world().also { if (it.id != worldId) throw IOException("Cloud returned a different world") }

    fun download(world: CloudWorld, destination: File) {
        authorized { api, token -> api.archive(token, world.id, world.version.revision) }.use { body ->
            destination.outputStream().use { body.byteStream().copyBounded(it, MAX_ARCHIVE_BYTES) }
        }
    }

    private fun authorized(call: (BackupApi, String) -> Call<ResponseBody>): ResponseBody {
        val session = loadSession()
        val response = call(backups, "Bearer ${session.accessToken}").execute()
        if (response.code() != 401) return response.requireBody()
        response.errorBody()?.close()
        val request = JSONObject().put("refreshToken", session.refreshToken).requestBody()
        val tokens = try {
            auth.refresh(request).execute().requireBody().json()
        } catch (failure: CloudHttpException) {
            if (failure.status in setOf(400, 401, 403)) {
                sessionFile.delete()
                throw CloudHttpException(401)
            }
            throw failure
        }
        val renewed = session.copy(
            accessToken = tokens.getString("accessToken"), refreshToken = tokens.getString("refreshToken"),
        )
        if (renewed.account != session.account) {
            signOut()
            throw CloudHttpException(401)
        }
        sessionFile.save(renewed)
        return call(backups, "Bearer ${renewed.accessToken}").execute().requireBody()
    }

    private fun loadSession(): Session {
        val config = requireEndpoints()
        if (!sessionFile.exists()) throw CloudHttpException(401)
        val session = sessionFile.load()
        if (session.authUrl != config.auth.toString() || session.backupUrl != config.backups.toString()) {
            signOut()
            throw CloudHttpException(401)
        }
        return session
    }

    private fun requireEndpoints(): CloudEndpoints = endpoints ?: throw IOException("Cloud is not configured")

    private fun retrofit(url: HttpUrl): Retrofit = Retrofit.Builder().baseUrl(url).client(http).build()

    private interface AuthApi {
        @POST("auth/register")
        fun register(@Body account: RequestBody): Call<ResponseBody>

        @POST("auth/login")
        fun login(@Body credentials: RequestBody): Call<ResponseBody>

        @POST("auth/refresh")
        fun refresh(@Body token: RequestBody): Call<ResponseBody>
    }

    private interface BackupApi {
        @GET("backups/worlds")
        fun worlds(@Header("Authorization") token: String): Call<ResponseBody>

        @PUT("backups/worlds/{id}/latest")
        fun upload(
            @Header("Authorization") token: String,
            @Path("id") id: String,
            @Header("X-Base-Revision") revision: Long,
            @Query("title") title: String?,
            @Body archive: RequestBody,
        ): Call<ResponseBody>

        @Streaming
        @GET("backups/worlds/{id}/{revision}/archive")
        fun archive(
            @Header("Authorization") token: String,
            @Path("id") id: String,
            @Path("revision") revision: Long,
        ): Call<ResponseBody>
    }

    private data class Session(
        val authUrl: String,
        val backupUrl: String,
        val accessToken: String,
        val refreshToken: String,
    ) {
        val email: String
            get() = claims().getString("email")

        val account: String
            get() {
                val subject = claims().getString("sub")
                if (subject.toLongOrNull()?.let { it > 0 } != true) throw IOException("Invalid account ID")
                return JSONArray(listOf(authUrl, backupUrl, subject)).toString()
            }

        private fun claims(): JSONObject {
            val payload = accessToken.split('.').getOrNull(1) ?: throw IOException("Invalid access token")
            return JSONObject(String(Base64.decode(payload, Base64.URL_SAFE), Charsets.UTF_8))
        }

        fun encode(): ByteArray = JSONObject().put("auth", authUrl).put("backup", backupUrl)
            .put("access", accessToken).put("refresh", refreshToken).toString().toByteArray(Charsets.UTF_8)

    }

    private class SessionFile(context: Context) {
        private val file = AtomicFile(File(context.noBackupFilesDir, "cloud-session"))

        fun exists(): Boolean = file.baseFile.exists()

        fun delete() = file.delete()

        fun save(session: Session) {
            session.account
            val encoded = keystoreOperation {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key())
                cipher.iv + cipher.doFinal(session.encode())
            }
            val output = file.startWrite()
            try {
                output.write(encoded)
                file.finishWrite(output)
            } catch (failure: IOException) {
                file.failWrite(output)
                throw failure
            }
        }

        fun load(): Session = keystoreOperation {
            val bytes = file.readFully()
            if (bytes.size <= IV_BYTES) throw IOException("Invalid cloud session")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
            val json = JSONObject(String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8))
            Session(json.getString("auth"), json.getString("backup"), json.getString("access"), json.getString("refresh"))
        }

        private fun key(): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
            val properties = KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(properties.build())
                generateKey()
            }
        }

        private fun <T> keystoreOperation(action: () -> T): T = try {
            action()
        } catch (failure: GeneralSecurityException) {
            throw IOException("Cloud session is unavailable", failure)
        } catch (failure: JSONException) {
            throw IOException("Invalid cloud session", failure)
        }

        private companion object {
            const val KEY_ALIAS = "verdensvogter-cloud-session"
            const val IV_BYTES = 12
        }
    }
}

private fun JSONObject.requestBody(): RequestBody = RequestBody.create(MediaType.get("application/json"), toString())

private fun Response<ResponseBody>.requireBody(): ResponseBody {
    if (isSuccessful) return body() ?: throw IOException("Empty cloud response")
    val version = errorBody()?.use {
        if (code() == 409) {
            try {
                JSONObject(it.string()).version()
            } catch (_: JSONException) {
                null
            }
        } else null
    }
    throw CloudHttpException(code(), version)
}

private fun ResponseBody.json(): JSONObject = use { JSONObject(it.string()) }

private fun JSONObject.version(): CloudVersion = CloudVersion(getLong("revision"), getLong("savedAt"))

private fun JSONObject.world(): CloudWorld = CloudWorld(getString("id"), getString("title"), version())
