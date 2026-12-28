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
import retrofit2.http.Streaming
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

internal class CloudHttpException(val status: Int, val version: CloudVersion? = null) : IOException("Cloud HTTP status $status")

internal class CloudClient(context: Context) {
    private val sessionFile = SessionFile(context)
    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    fun signedIn(): Boolean = sessionFile.exists()

    fun account(): String = sessionFile.load().account

    fun login(authUrl: String, backupUrl: String, email: String, password: String) {
        val auth = endpoint(authUrl)
        val backups = endpoint(backupUrl)
        val body = JSONObject().put("email", email).put("password", password).requestBody()
        val tokens = authService(auth).login(body).execute().requireBody().json()
        sessionFile.save(Session(auth, backups, tokens.getString("accessToken"), tokens.getString("refreshToken")))
    }

    fun signOut() = sessionFile.delete()

    fun latest(): CloudVersion? = try {
        authorized { api, token -> api.latest(token) }.json().version()
    } catch (failure: CloudHttpException) {
        if (failure.status == 404) null else throw failure
    }

    fun upload(archive: File, baseRevision: Long): CloudVersion =
        authorized { api, token ->
            api.upload(token, baseRevision, RequestBody.create(MediaType.get("application/zip"), archive))
        }.json().version()

    fun download(revision: Long, destination: File) {
        authorized { api, token -> api.archive(token, revision) }.use { body ->
            destination.outputStream().use { body.byteStream().copyBounded(it, MAX_ARCHIVE_BYTES) }
        }
    }

    private fun authorized(call: (BackupApi, String) -> Call<ResponseBody>): ResponseBody {
        val session = sessionFile.load()
        val api = retrofit(session.backupUrl).create(BackupApi::class.java)
        val response = call(api, "Bearer ${session.accessToken}").execute()
        if (response.code() != 401) return response.requireBody()
        response.errorBody()?.close()
        val request = JSONObject().put("refreshToken", session.refreshToken).requestBody()
        try {
            val tokens = authService(session.authUrl).refresh(request).execute().requireBody().json()
            val renewed = session.copy(
                accessToken = tokens.getString("accessToken"), refreshToken = tokens.getString("refreshToken"),
            )
            if (renewed.account != session.account) throw IOException("Cloud account changed during refresh")
            sessionFile.save(renewed)
            return call(api, "Bearer ${renewed.accessToken}").execute().requireBody()
        } catch (failure: CloudHttpException) {
            if (failure.status in setOf(400, 401, 403)) {
                sessionFile.delete()
                throw CloudHttpException(401)
            }
            throw failure
        }
    }

    private fun endpoint(value: String): String {
        val url = HttpUrl.parse(value.trim()) ?: throw IOException("Invalid server URL")
        val local = url.host() in setOf("10.0.2.2", "localhost", "127.0.0.1")
        if ((!url.isHttps && !local) || url.username().isNotEmpty() || url.password().isNotEmpty() ||
            url.query() != null || url.fragment() != null
        ) throw IOException("Invalid server URL")
        return url.toString().trimEnd('/') + "/"
    }

    private fun authService(url: String): AuthApi = retrofit(url).create(AuthApi::class.java)

    private fun retrofit(url: String): Retrofit = Retrofit.Builder().baseUrl(url).client(http).build()

    private interface AuthApi {
        @POST("auth/login")
        fun login(@Body credentials: RequestBody): Call<ResponseBody>

        @POST("auth/refresh")
        fun refresh(@Body token: RequestBody): Call<ResponseBody>
    }

    private interface BackupApi {
        @GET("backups/latest")
        fun latest(@Header("Authorization") token: String): Call<ResponseBody>

        @PUT("backups/latest")
        fun upload(
            @Header("Authorization") token: String,
            @Header("X-Base-Revision") revision: Long,
            @Body archive: RequestBody,
        ): Call<ResponseBody>

        @Streaming
        @GET("backups/{revision}/archive")
        fun archive(@Header("Authorization") token: String, @Path("revision") revision: Long): Call<ResponseBody>
    }

    private data class Session(
        val authUrl: String,
        val backupUrl: String,
        val accessToken: String,
        val refreshToken: String,
    ) {
        val account: String
            get() {
                val payload = accessToken.split('.').getOrNull(1) ?: throw IOException("Invalid access token")
                val subject = JSONObject(String(Base64.decode(payload, Base64.URL_SAFE), Charsets.UTF_8)).getString("sub")
                if (subject.toLongOrNull()?.let { it > 0 } != true) throw IOException("Invalid account ID")
                return org.json.JSONArray(listOf(authUrl, backupUrl, subject)).toString()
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
