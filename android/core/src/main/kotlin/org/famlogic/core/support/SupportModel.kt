package org.famlogic.core.support

import org.famlogic.core.session.Hardened
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import org.famlogic.core.api.apis.IdentityApi
import org.famlogic.core.api.apis.SystemApi
import org.famlogic.core.api.infrastructure.ApiClient
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.ReportApp
import org.famlogic.core.api.models.SupportReportRequest
import org.famlogic.core.session.ShellProblem

/** The same words as web/src/support/ReportProblem.svelte. */
object SupportWords {
    const val INTRO = "This makes a short report of the version, your device and recent errors, with no names, messages or family records in it. Nothing is sent anywhere and nothing is kept: read it, then copy it or save it and share it however you like."
    const val WORDS = "What happened (optional)"
    const val COULD_NOT_MAKE = "Could not make the report."
    const val COULD_NOT_COPY = "Could not copy. Select the text and copy it by hand."
    const val COPIED = "Copied."
    const val SAVED = "The report was saved."
    const val FILE_NAME = "famlogic-report.txt"
    const val MAX_WORDS = 2000
}

interface SupportBackend {
    suspend fun report(words: String): String
    /** Tells the server which app and version this device runs, so a report and the device list can say so. */
    suspend fun reportApp(app: String, version: String)
}

object NoSupportBackend : SupportBackend {
    override suspend fun report(words: String): String = error("no server")
    override suspend fun reportApp(app: String, version: String) {}
}

class ApiSupportBackend(baseUrl: String, client: Call.Factory = Hardened.client) : SupportBackend {
    private val system = SystemApi(baseUrl, client)
    private val identity = IdentityApi(baseUrl, client)
    override suspend fun report(words: String): String = guarded { system.makeSupportReport(SupportReportRequest(words = words.takeIf { it.isNotBlank() })).text }
    override suspend fun reportApp(app: String, version: String) { guarded { identity.reportMyApp(ReportApp(app, version)) } }

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: ClientException) {
        throw if (e.statusCode == 401) ShellProblem("You were signed out. Sign in again.", signedOut = true) else ShellProblem(SupportWords.COULD_NOT_MAKE)
    } catch (e: IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    }
}

data class SupportState(
    val words: String = "",
    val text: String = "",
    val busy: Boolean = false,
    val error: String = "",
    /** "Copied." or the saved line, shown once after the person copies or saves. */
    val note: String = "",
)

class SupportModel(
    private val backend: () -> SupportBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(SupportState())
    val state: StateFlow<SupportState> = _state
    fun clear() { _state.value = SupportState() }
    fun edit(words: String) = _state.update { it.copy(words = words.take(SupportWords.MAX_WORDS)) }
    fun note(text: String) = _state.update { it.copy(note = text, error = "") }
    fun problem(text: String) = _state.update { it.copy(error = text, note = "") }

    fun make() {
        val words = _state.value.words.trim()
        _state.update { it.copy(busy = true, error = "", note = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                val t = b.report(words)
                _state.update { it.copy(text = t) }
            } catch (e: ShellProblem) {
                if (e.signedOut) onSignedOut()
                _state.update { it.copy(error = e.message ?: SupportWords.COULD_NOT_MAKE) }
            }
            _state.update { it.copy(busy = false) }
        }
    }
}
