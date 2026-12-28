package ru.glashiii.Verdensvogter.cloud

import android.content.Context
import android.content.ContextWrapper
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class CloudAccountTest {
    @get:Rule
    val temporary = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    @Test
    fun registersSignsInRefreshesAndSignsOut() = withServers { auth, backups ->
        val context = sessionContext()
        val configuration = CloudEndpoints(auth.url("/"), backups.url("/"))
        val client = CloudClient(context, configuration)
        val access = token("first")
        val renewed = token("second")
        auth.enqueue(MockResponse().setBody("User added successfully"))
        auth.enqueue(tokenResponse(access, "initial-refresh"))
        auth.enqueue(tokenResponse(renewed, "rotated-refresh"))
        backups.enqueue(MockResponse().setResponseCode(401))
        backups.enqueue(MockResponse().setBody("""[{"id":"$WORLD_ID","title":"Мой мир","revision":7,"savedAt":100}]"""))

        assertNull(client.signedInEmail())
        client.register("Author", EMAIL, "example-password")
        assertEquals(EMAIL, client.login(EMAIL, "example-password"))

        val register = requireNotNull(auth.takeRequest(5, TimeUnit.SECONDS))
        assertEquals("/auth/register", register.path)
        assertEquals("Author", JSONObject(register.body.readUtf8()).getString("username"))
        val login = requireNotNull(auth.takeRequest(5, TimeUnit.SECONDS))
        assertEquals("/auth/login", login.path)
        assertEquals(EMAIL, JSONObject(login.body.readUtf8()).getString("email"))

        val reopened = CloudClient(context, configuration)
        assertEquals(EMAIL, reopened.signedInEmail())
        assertEquals(listOf(CloudWorld(WORLD_ID, "Мой мир", CloudVersion(7, 100))), reopened.worlds())
        assertEquals("Bearer $access", backups.takeRequest(5, TimeUnit.SECONDS)?.getHeader("Authorization"))
        assertEquals("Bearer $renewed", backups.takeRequest(5, TimeUnit.SECONDS)?.getHeader("Authorization"))
        val refresh = requireNotNull(auth.takeRequest(5, TimeUnit.SECONDS))
        assertEquals("/auth/refresh", refresh.path)
        assertEquals("initial-refresh", JSONObject(refresh.body.readUtf8()).getString("refreshToken"))
        reopened.signOut()
        assertNull(CloudClient(context, configuration).signedInEmail())
    }

    @Test
    fun namedSaveAndDownloadUseTheSelectedWorld() = withServers { auth, backups ->
        val client = CloudClient(sessionContext(), CloudEndpoints(auth.url("/"), backups.url("/")))
        auth.enqueue(tokenResponse(token("first"), "initial-refresh"))
        client.login(EMAIL, "example-password")
        val input = temporary.newFile().apply { writeText("archive bytes") }
        val name = "Мир у моря"
        backups.enqueue(MockResponse().setBody("""{"id":"$WORLD_ID","title":"$name","revision":2,"savedAt":123}"""))
        val world = client.upload(input, WORLD_ID, 0, name)
        assertEquals(CloudWorld(WORLD_ID, name, CloudVersion(2, 123)), world)
        val upload = requireNotNull(backups.takeRequest(5, TimeUnit.SECONDS))
        assertEquals("/backups/worlds/$WORLD_ID/latest", upload.requestUrl?.encodedPath())
        assertEquals(name, upload.requestUrl?.queryParameter("title"))
        assertEquals("0", upload.getHeader("X-Base-Revision"))
        backups.enqueue(MockResponse().setBody("archive bytes"))
        val destination = temporary.newFile()
        client.download(world, destination)
        assertEquals("/backups/worlds/$WORLD_ID/2/archive", backups.takeRequest(5, TimeUnit.SECONDS)?.path)
        assertEquals(input.readText(), destination.readText())
    }

    @Test
    fun duplicateEmailIsAnErrorEvenWhenAuthReturnsHttp200() = withServers { auth, backups ->
        val client = CloudClient(sessionContext(), CloudEndpoints(auth.url("/"), backups.url("/")))
        auth.enqueue(MockResponse().setBody("User with this email already exists"))
        assertThrows(CloudEmailInUse::class.java) { client.register("Author", EMAIL, "example-password") }
        assertNull(client.signedInEmail())
        assertEquals(1, auth.requestCount)
    }

    @Test
    fun sessionFromDifferentServerIsNotUsed() = withServers { auth, backups ->
        val context = sessionContext()
        val client = CloudClient(context, CloudEndpoints(auth.url("/"), backups.url("/")))
        auth.enqueue(tokenResponse(token("first"), "initial-refresh"))
        assertEquals(EMAIL, client.login(EMAIL, "example-password"))
        val moved = CloudClient(context, CloudEndpoints(auth.url("/"), backups.url("/new-prefix/")))
        assertNull(moved.signedInEmail())
        assertEquals(0, backups.requestCount)
        assertNull(client.signedInEmail())
    }

    private fun sessionContext(): Context {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = temporary.newFolder()
        return object : ContextWrapper(target) {
            override fun getNoBackupFilesDir(): File = directory
        }
    }

    private fun withServers(block: (MockWebServer, MockWebServer) -> Unit) {
        val loopback = InetAddress.getByName("127.0.0.1")
        MockWebServer().use { auth ->
            MockWebServer().use { backups ->
                auth.start(loopback, 0)
                backups.start(loopback, 0)
                block(auth, backups)
            }
        }
    }

    private fun tokenResponse(access: String, refresh: String) = MockResponse().setBody(
        JSONObject().put("accessToken", access).put("refreshToken", refresh).toString(),
    )

    private fun token(signature: String): String {
        val claims = JSONObject().put("sub", "23").put("email", EMAIL).toString().toByteArray()
        return "header.${Base64.encodeToString(claims, Base64.URL_SAFE or Base64.NO_WRAP)}.$signature"
    }

    private companion object {
        const val EMAIL = "author@example.org"
        const val WORLD_ID = "647d36e5-e5dc-4bd9-bdfa-62bb40ff4a99"
    }
}
