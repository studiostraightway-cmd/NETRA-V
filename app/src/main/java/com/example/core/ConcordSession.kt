package com.example.core

import com.yalda.vpn.FrameReceiver
import com.yalda.vpn.Mobile
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/**
 * JSON-RPC 2.0 session for Concord's upstream callback-based C ABI.
 * Notifications and stream events are handled separately from request/response messages.
 */
internal class ConcordSession : FrameReceiver, Closeable {
    private val incoming = LinkedBlockingQueue<ByteArray>()
    private val pending = ConcurrentHashMap<Int, CompletableFuture<JSONObject>>()
    private val nextId = AtomicInteger(1)
    @Volatile private var sessionHandle: Long = 0L
    @Volatile private var closed = false
    @Volatile private var reader: Thread? = null
    @Volatile var onEvent: ((subscriptionId: Long, event: JSONObject) -> Unit)? = null

    val isActive: Boolean get() = !closed && sessionHandle != 0L

    @Throws(Exception::class)
    fun start(home: String, sdkInt: Int): JSONObject {
        if (!ConcordNativeBridge.ensureLoaded()) {
            throw IOException(ConcordNativeBridge.getLoadError() ?: "Concord JNI could not load")
        }
        val opened = Mobile.openSession(this)
        if (opened == 0L) throw IOException("Concord refused to open a JSON-RPC session")
        sessionHandle = opened
        reader = Thread({ readLoop() }, "netra-concord-rpc").apply {
            isDaemon = true
            start()
        }

        val protocol = JSONObject().put("min", 1).put("max", 1)
        val client = JSONObject().put("name", "netra").put("version", "1.4.0")
        val hello = call("core.hello", JSONObject().put("protocol", protocol).put("client", client), 15_000L)
        call("core.init", JSONObject().put("home", home).put("sdkInt", sdkInt), 30_000L)
        return hello
    }

    @Throws(Exception::class)
    fun call(method: String, params: JSONObject? = null, timeoutMs: Long = 30_000L): JSONObject {
        if (!isActive) throw IOException("Concord session is not active")
        val id = nextId.getAndIncrement()
        val request = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method)
        if (params != null) request.put("params", params)
        val response = CompletableFuture<JSONObject>()
        pending[id] = response
        if (!send(request)) {
            pending.remove(id)
            throw IOException("Concord refused JSON-RPC request: $method")
        }
        try {
            val message = response.get(timeoutMs, TimeUnit.MILLISECONDS)
            if (message.has("error")) {
                val error = message.optJSONObject("error")
                val detail = error?.optString("message", "Concord RPC error") ?: message.optString("error")
                throw IllegalStateException("$method: $detail")
            }
            return message.optJSONObject("result") ?: JSONObject()
        } catch (e: TimeoutException) {
            pending.remove(id)
            throw TimeoutException("Concord RPC timed out: $method")
        } catch (e: ExecutionException) {
            val cause = e.cause
            if (cause is Exception) throw cause
            throw IOException("Concord RPC failed: $method", cause)
        } finally {
            pending.remove(id)
        }
    }

    fun notify(method: String, params: JSONObject): Boolean {
        if (!isActive) return false
        return send(JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params))
    }

    override fun onFrame(frame: ByteArray): Boolean = !closed && incoming.offer(frame)

    override fun onClosed() {
        closed = true
        failPending(IOException("Concord closed the native session"))
    }

    private fun send(message: JSONObject): Boolean {
        val handle = sessionHandle
        if (closed || handle == 0L) return false
        return runCatching {
            Mobile.sendFrame(handle, message.toString().toByteArray(StandardCharsets.UTF_8))
        }.getOrDefault(false)
    }

    private fun readLoop() {
        while (!closed) {
            val frame = try {
                incoming.poll(500, TimeUnit.MILLISECONDS) ?: continue
            } catch (_: InterruptedException) {
                return
            }
            try {
                val message = JSONObject(String(frame, StandardCharsets.UTF_8))
                if (message.has("id") && !message.isNull("id")) {
                    val id = message.optInt("id", -1)
                    pending.remove(id)?.complete(message)
                } else if (message.optString("method") == "$/event") {
                    // Concord streams are batched: {sub, seq, data:[...], dropped}.
                    val params = message.optJSONObject("params") ?: JSONObject()
                    val subscriptionId = params.optLong("sub", -1L)
                    if (subscriptionId > 0L) {
                        val batch = params.optJSONArray("data")
                        if (batch != null) {
                            for (index in 0 until batch.length()) {
                                val event = batch.optJSONObject(index) ?: continue
                                runCatching { onEvent?.invoke(subscriptionId, event) }
                            }
                        }
                        // One credit releases one batch, not one event.
                        notify("$/credit", JSONObject().put("sub", subscriptionId).put("n", 1))
                    }
                }
            } catch (_: Throwable) {
                // A malformed/late frame must not terminate the reader or fabricate a reply.
            }
        }
    }

    private fun failPending(error: Throwable) {
        val entries = pending.values.toList()
        pending.clear()
        entries.forEach { it.completeExceptionally(error) }
    }

    override fun close() {
        closed = true
        val handle = sessionHandle
        sessionHandle = 0L
        if (handle != 0L) runCatching { Mobile.closeSession(handle) }
        reader?.interrupt()
        reader = null
        failPending(IOException("Concord session closed"))
        incoming.clear()
    }
}
