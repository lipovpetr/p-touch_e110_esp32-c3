package mod.ptouch.esp32.net

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Plain HTTP client for the firmware's JSON API. */
class Api(private val net: () -> Network?) {

    class Reply(val code: Int, val body: String) {
        val ok get() = code in 200..299
        fun json(): JSONObject = JSONObject(body)
    }

    suspend fun call(
        method: String,
        path: String,
        body: ByteArray? = null,
        timeoutMs: Int = 6000,
        retries: Int = 0,
        progress: ((Int, Int) -> Unit)? = null,
    ): Reply = withContext(Dispatchers.IO) {
        var last: Exception? = null
        repeat(retries + 1) { attempt ->
            try {
                return@withContext once(method, path, body, timeoutMs, progress)
            } catch (e: IOException) {
                last = e
                if (attempt < retries) delay(400L * (attempt + 1))
            }
        }
        throw last ?: IOException("request failed")
    }

    private fun once(method: String, path: String, body: ByteArray?, timeoutMs: Int,
                     progress: ((Int, Int) -> Unit)?): Reply {
        val url = URL(Esp.BASE + path)
        val n = net()
        val c = (n?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 3000
            c.readTimeout = timeoutMs
            c.useCaches = false
            if (method == "POST") {
                c.doOutput = true
                val b = body ?: ByteArray(0)
                c.setRequestProperty("Content-Type", "application/octet-stream")
                c.setFixedLengthStreamingMode(b.size)
                c.outputStream.use { o ->
                    var off = 0
                    while (off < b.size) {
                        val k = minOf(4096, b.size - off)
                        o.write(b, off, k)
                        off += k
                        progress?.invoke(off, b.size)
                    }
                }
            }
            val code = c.responseCode
            val s = (if (code >= 400) c.errorStream else c.inputStream)?.use { input ->
                val out = ByteArrayOutputStream()
                input.copyTo(out)
                out.toString("UTF-8")
            } ?: ""
            return Reply(code, s)
        } finally {
            c.disconnect()
        }
    }

    /** Quick reachability test through a specific network (or the default one). */
    suspend fun probe(n: Network?): Boolean = withContext(Dispatchers.IO) {
        try {
            val url = URL(Esp.BASE + "/api/status")
            val c = (n?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
            c.connectTimeout = 1500
            c.readTimeout = 1500
            val ok = c.responseCode == 200 && c.inputStream.use { it.readBytes() }.decodeToString().contains("\"ver\"")
            c.disconnect()
            ok
        } catch (_: Exception) { false }
    }

    suspend fun get(path: String, retries: Int = 1) = call("GET", path, retries = retries)
    suspend fun post(path: String, body: ByteArray? = null, timeoutMs: Int = 8000) =
        call("POST", path, body, timeoutMs)
}
