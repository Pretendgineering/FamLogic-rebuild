package org.famlogic.core.session

import kotlinx.coroutines.CoroutineExceptionHandler
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.Response
import org.famlogic.core.api.infrastructure.ApiClient
import java.io.IOException

/** The server, or something in front of it, answered with an error page instead of FamLogic's own answer (a 5xx, or an HTML page). */
open class NotFamLogicAnswer(message: String) : IOException(message)

/** A 5xx answer. Kept apart so a screen that needs to tell "the service behind the server is down" from "no connection" still can. */
class ServerRefused(val code: Int) : NotFamLogicAnswer("The server answered $code")

/**
 * A "not allowed" (401 or 403) that is not FamLogic's own: it has no JSON body, so it came from something in front of the server
 * (an access list, a firewall, a login wall). Some homes only allow the server on home Wi-Fi or over a VPN. It is treated as "cannot
 * reach the server": the sign-in stays, saved content stays, unsent changes wait, and it works again once the phone is back at home.
 */
class AddressRefused(val code: Int) : NotFamLogicAnswer("The server's address answered $code")

/**
 * The one place that keeps a bad answer from ending the app.
 *
 * Every call goes through [client]. A server error (5xx) or an HTML page (what a proxy or a login wall sends) is turned into an
 * [IOException], which every screen already treats as "cannot reach the server". A 4xx answer stays as it is: its words, or a
 * plain line when there are none (see [ApiProblem]). [quiet] is the last net for work that runs with no screen to tell.
 */
object Hardened {
    val client: Call.Factory by lazy { ApiClient.defaultClient.newBuilder().addInterceptor(Check).build() }

    /** For background work (widgets, services): a failed call must never end the process. Logs the kind of failure, never its words. */
    val quiet = CoroutineExceptionHandler { _, e ->
        runCatching { android.util.Log.w("FamLogic", "A background call failed: ${e.javaClass.simpleName}") }
    }

    private object Check : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val r = chain.proceed(chain.request())
            if (r.code >= 500) { r.close(); throw ServerRefused(r.code) }
            val type = r.body?.contentType()
            if ((r.code == 401 || r.code == 403) && !(type != null && type.subtype.contains("json", ignoreCase = true))) {
                r.close()
                throw AddressRefused(r.code)
            }
            if (r.code != 204 && r.code != 304 && type != null && type.subtype.equals("html", ignoreCase = true) && r.code < 400) {
                r.close()
                throw NotFamLogicAnswer("The address answered with a web page, not FamLogic")
            }
            return r
        }
    }
}
