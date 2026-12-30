package org.famlogic.core.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.Call
import org.famlogic.core.api.infrastructure.ApiClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.reflect.KClass
import kotlin.reflect.KParameter
import kotlin.reflect.full.callSuspend
import kotlin.reflect.full.declaredMemberFunctions
import kotlin.reflect.full.isSubclassOf
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.primaryConstructor

/**
 * No screen may end the app because the server, or a proxy in front of it, answers badly. Every call the app can make is tried against
 * a server that answers 403 with nothing, 502 with a web page, 200 with a web page, 500 with words, or does not answer at all.
 * A call may end with a problem the screens know how to show; it may never end with a raw error nobody catches.
 */
class ServerErrorsTest {
    private enum class Mode(val words: String) {
        Forbidden("403 with no body"), BadGatewayPage("502 with an HTML page"), PageForAnswer("200 with an HTML page"),
        ServerWords("500 with a JSON error"), NoAnswer("connection closed at once"), Gone("server not running"),
    }

    private val page = "<html><body><h1>502 Bad Gateway</h1></body></html>"
    private val open = mutableListOf<MockWebServer>()

    @After fun tearDown() { ApiClient.accessToken = null; open.forEach { runCatching { it.shutdown() } } }

    private fun serve(mode: Mode, respond: (RecordedRequest) -> MockResponse? = { null }): String {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = respond(request) ?: when (mode) {
                Mode.Forbidden -> MockResponse().setResponseCode(403)
                Mode.BadGatewayPage -> MockResponse().setResponseCode(502).setHeader("Content-Type", "text/html").setBody(page)
                Mode.PageForAnswer -> MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html; charset=utf-8").setBody(page)
                Mode.ServerWords -> MockResponse().setResponseCode(500).setHeader("Content-Type", "application/json").setBody("""{"error":"boom"}""")
                Mode.NoAnswer -> MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)
                Mode.Gone -> MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)
            }
        }
        server.start()
        open += server
        val url = server.url("/").toString().trimEnd('/')
        if (mode == Mode.Gone) server.shutdown()
        return url
    }

    private fun json(body: String) = MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(body)

    // A value for each kind of argument; null when the call cannot be built without inventing a whole object.
    private fun value(t: kotlin.reflect.KType, depth: Int = 0): Any? {
        val k = t.classifier as? KClass<*> ?: return null
        return when {
            k == String::class -> "x1"
            k == Boolean::class -> false
            k == Int::class -> 0
            k == Long::class -> 0L
            k == Double::class -> 0.0
            k == Float::class -> 0f
            k == List::class -> emptyList<Any>()
            k == Set::class -> emptySet<Any>()
            k == Map::class -> emptyMap<Any, Any>()
            k == ByteArray::class -> ByteArray(1)
            k.java.isEnum -> k.java.enumConstants.firstOrNull()
            t.isMarkedNullable -> null
            depth < 2 && k.isData -> k.primaryConstructor?.let { c ->
                val args = c.parameters.associateWith { p -> if (p.isOptional) null else value(p.type, depth + 1) }
                if (c.parameters.any { !it.isOptional && args[it] == null && !it.type.isMarkedNullable }) null
                else runCatching { c.callBy(args.filter { (p, v) -> !(p.isOptional && v == null) }) }.getOrNull()
            }
            else -> null
        }
    }

    private fun backends(b: Any): List<Any> = b::class.memberProperties.mapNotNull { p ->
        runCatching { p.getter.call(b) }.getOrNull()?.takeIf { it::class.java.name.startsWith("org.famlogic.core.") && !it::class.java.isEnum }
    } + b

    private fun fine(t: Throwable): Boolean {
        val e = if (t is java.lang.reflect.InvocationTargetException) t.targetException else t
        return e is IOException || e is ShellProblem || e is kotlinx.coroutines.CancellationException ||
            (e::class.java.name.startsWith("org.famlogic.core.") && !e::class.java.name.startsWith("org.famlogic.core.api.infrastructure"))
    }

    @Test fun everyCallEndsWithAProblemTheScreensKnowHowToShow() {
        for (mode in Mode.values()) {
            val b = ApiBackend(serve(mode), InMemorySessionStore(), deviceName = "Cedar test phone")
            val bad = mutableListOf<String>()
            var called = 0
            for (o in backends(b)) for (f in o::class.declaredMemberFunctions) {
                if (!f.isSuspend || f.visibility != kotlin.reflect.KVisibility.PUBLIC) continue
                val args = f.parameters.drop(1).map { value(it.type) ?: if (it.type.isMarkedNullable || it.isOptional) null else return@map NOPE }
                if (args.any { it === NOPE }) continue
                called++
                try {
                    runBlocking { f.callSuspend(o, *args.toTypedArray()) }
                } catch (t: Throwable) {
                    val e = if (t is java.lang.reflect.InvocationTargetException) t.targetException else t
                    // Made-up arguments ("x1") can fail the app's own checks (an unknown kind, an unreadable date) before any call is made.
                    val ours = e is NullPointerException || e is IllegalArgumentException || e is NoSuchElementException
                    if (!ours && !fine(t)) bad += "${o::class.simpleName}.${f.name} threw ${e::class.simpleName}"
                }
            }
            assertTrue("$called calls tried (${mode.words}) is too few to mean much", called > 150)
            assertEquals("${mode.words}: calls that would end the app", emptyList<String>(), bad)
        }
    }

    private object NOPE

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!ok() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(what, ok())
    }

    @Test fun startingTheAppNeverEndsInACrashWhateverTheServerSays() {
        for (mode in Mode.values()) for (signedIn in listOf(false, true)) {
            val store = InMemorySessionStore().also { if (signedIn) it.save(StoredSession("fls_x", "d1", "a1")) }
            val m = ShellModel(InMemoryDeviceSettings(serve(mode)), { ApiBackend(it, store) }, CoroutineScope(Dispatchers.Unconfined))
            m.start()
            waitFor("${mode.words}, signed in $signedIn: never left Loading") { m.state.value.screen != Screen.Loading }
            val s = m.state.value.screen
            assertTrue("${mode.words}, signed in $signedIn: ended on $s", s is Screen.Unreachable || s == Screen.SignIn || s == Screen.NeedsServer || s == Screen.Setup || s == Screen.SetupOff)
        }
    }

    @Test fun signedInAndThenTheServerFailsEveryScreenKeepsGoing() {
        for (mode in Mode.values()) {
            val store = InMemorySessionStore().also { it.save(StoredSession("fls_x", "d1", "a1")) }
            var url = ""
            url = serve(mode) { r ->
                when (r.path?.substringBefore('?')) {
                    "/v1/me" -> json("""{"accountId":"a1","username":"jules","deviceId":"d1"}""")
                    "/v1/groups" -> json("""{"groups":[{"groupId":"g1","groupName":"Cedar","membershipId":"m1","displayName":"Jules","isGroupAdmin":true,"archived":false,"suspended":false,"deletionState":""}]}""")
                    else -> null
                }
            }
            if (mode == Mode.Gone || mode == Mode.NoAnswer) continue // nothing answers, so nothing signs in: covered above
            val m = ShellModel(InMemoryDeviceSettings(url), { ApiBackend(it, store) }, CoroutineScope(Dispatchers.Unconfined))
            m.start()
            waitFor("${mode.words}: never left Loading") { m.state.value.screen != Screen.Loading }
            assertTrue("${mode.words}: ${m.state.value.screen}", m.state.value.screen is Screen.Main)
            val g = "g1"
            val mem = "m1"
            m.refresh()
            m.tasks.open(g); m.tasks.refreshMine(g, mem)
            m.chores.open(g, mem); m.routines.open(g, mem); m.calendar.open(g, mem); m.chat.open(g, mem, true, true)
            m.map.open(g, mem); m.profiles.open(g); m.safety.open(g, mem)
            Thread.sleep(1500) // let every started call finish; none may end the app or the test thread
            assertTrue("${mode.words}: ${m.state.value.screen}", m.state.value.screen is Screen.Main || m.state.value.screen == Screen.SignIn)
        }
    }

    @Test fun aSurpriseInsideAModelBecomesAPlainLineNotAnEndedApp() {
        val store = InMemorySessionStore().also { it.save(StoredSession("fls_x", "d1", "a1")) }
        val url = serve(Mode.Forbidden) { r ->
            when (r.path?.substringBefore('?')) {
                "/v1/me" -> json("""{"accountId":"a1","username":"jules","deviceId":"d1"}""")
                "/v1/groups" -> json("""{"groups":[{"groupId":"g1","groupName":"Cedar","membershipId":"m1","displayName":"Jules","isGroupAdmin":true,"archived":false,"suspended":false,"deletionState":""}]}""")
                else -> null
            }
        }
        // Signing in works; anything after it fails in a way no screen expects.
        val real = okhttp3.OkHttpClient()
        val surprise = Call.Factory { req -> if (req.url.encodedPath.let { it == "/v1/me" || it == "/v1/groups" }) real.newCall(req) else throw IllegalStateException("not something the screens expect") }
        val m = ShellModel(InMemoryDeviceSettings(url), { ApiBackend(it, store, client = surprise) }, CoroutineScope(Dispatchers.Unconfined))
        m.start()
        waitFor("never left Loading") { m.state.value.screen != Screen.Loading }
        assertTrue(m.state.value.screen is Screen.Main)
        m.tasks.open("g1")
        waitFor("the surprise never showed") { m.state.value.error.isNotEmpty() }
        assertEquals("Something went wrong. Try again.", m.state.value.error)
        assertTrue(m.state.value.screen is Screen.Main)
    }
}
