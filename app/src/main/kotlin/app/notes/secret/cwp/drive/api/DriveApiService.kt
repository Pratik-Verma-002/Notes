package app.notes.secret.cwp.drive.api

import app.notes.secret.cwp.drive.DriveException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

data class DriveFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long?,
    val modifiedTime: String?,
    val md5Checksum: String?,
    val version: String?,
    val parents: List<String>,
    val appProperties: Map<String, String>,
)

data class DriveFilePage(val files: List<DriveFile>, val nextPageToken: String?)

/**
 * Thin Drive API v3 client. Every call needs only the `drive.file` scope, so queries only ever see
 * files this app created (or that the user opened with it). Retry/backoff is applied by the caller via withRetry.
 */
class DriveApiService(
    private val tokenProvider: suspend () -> String,
    private val client: OkHttpClient = defaultClient(),
    private val apiBase: String = "https://www.googleapis.com/drive/v3",
    private val uploadBase: String = "https://www.googleapis.com/upload/drive/v3",
) {
    private val json = Json { ignoreUnknownKeys = true }

    // ---- metadata -------------------------------------------------------------------------------------------

    suspend fun createFolder(name: String, parentId: String? = null, appProperties: Map<String, String> = emptyMap()): DriveFile {
        val body = metadata(name, FOLDER_MIME, parentId, appProperties)
        return call(Request.Builder().url(filesUrl().addQueryParameter("fields", FIELDS).build()).post(body.jsonBody())) { parseFile(it) }
    }

    suspend fun getFile(fileId: String): DriveFile =
        call(Request.Builder().url(filesUrl(fileId).addQueryParameter("fields", FIELDS).build()).get()) { parseFile(it) }

    suspend fun exists(fileId: String): Boolean = try {
        val f = call(Request.Builder().url(filesUrl(fileId).addQueryParameter("fields", "id,trashed").build()).get()) { json.parseToJsonElement(it).jsonObject }
        f["trashed"]?.jsonPrimitive?.contentOrNull != "true"
    } catch (_: DriveException.NotFound) { false }

    /** One page of files matching [query] (Drive q syntax). Use [listAll] for all pages. */
    suspend fun list(query: String, pageToken: String? = null, pageSize: Int = 100): DriveFilePage {
        val url = filesUrl().addQueryParameter("q", query)
            .addQueryParameter("pageSize", pageSize.toString())
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("orderBy", "createdTime desc")
            .addQueryParameter("fields", "nextPageToken,files($FIELDS)")
            .apply { pageToken?.let { addQueryParameter("pageToken", it) } }
            .build()
        return call(Request.Builder().url(url).get()) { raw ->
            val o = json.parseToJsonElement(raw).jsonObject
            DriveFilePage(
                files = (o["files"] as? JsonArray).orEmpty().map { parseFile(it.jsonObject) },
                nextPageToken = o["nextPageToken"]?.jsonPrimitive?.contentOrNull,
            )
        }
    }

    suspend fun listAll(query: String): List<DriveFile> {
        val out = mutableListOf<DriveFile>()
        var token: String? = null
        do {
            val page = list(query, token)
            out += page.files
            token = page.nextPageToken
        } while (token != null)
        return out
    }

    suspend fun updateMetadata(fileId: String, name: String? = null, appProperties: Map<String, String>? = null): DriveFile {
        val body = buildJsonObject {
            name?.let { put("name", it) }
            appProperties?.let { put("appProperties", JsonObject(it.mapValues { (_, v) -> JsonPrimitive(v) })) }
        }
        return call(Request.Builder().url(filesUrl(fileId).addQueryParameter("fields", FIELDS).build()).patch(body.jsonBody())) { parseFile(it) }
    }

    /** Lets anyone who has the (unguessable) link read the file. Used for end-to-end encrypted chat media only. */
    suspend fun makePublic(fileId: String) {
        val body = buildJsonObject { put("role", "reader"); put("type", "anyone") }
        val url = "$apiBase/files/$fileId/permissions".toHttpUrl().newBuilder().addQueryParameter("fields", "id").build()
        call(Request.Builder().url(url).post(body.jsonBody())) { }
    }

    /** Permanently deletes a file this app created. Callers must have confirmed with the user. */
    suspend fun delete(fileId: String) {
        call(Request.Builder().url(filesUrl(fileId).build()).delete()) { }
    }

    suspend fun storageQuota(): Pair<Long?, Long?> =
        call(Request.Builder().url("$apiBase/about".toHttpUrl().newBuilder().addQueryParameter("fields", "storageQuota").build()).get()) { raw ->
            val q = json.parseToJsonElement(raw).jsonObject["storageQuota"]?.jsonObject
            q?.get("usage")?.jsonPrimitive?.contentOrNull?.toLongOrNull() to q?.get("limit")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        }

    // ---- upload ---------------------------------------------------------------------------------------------

    /** Multipart upload for small payloads (<= [SIMPLE_UPLOAD_LIMIT]). Creates or, when [existingFileId] is set, updates content. */
    suspend fun uploadSmall(
        name: String, mimeType: String, bytes: ByteArray, parentId: String?, appProperties: Map<String, String> = emptyMap(),
        existingFileId: String? = null,
    ): DriveFile {
        require(bytes.size <= SIMPLE_UPLOAD_LIMIT) { "Use uploadResumable for large files" }
        val meta = if (existingFileId == null) metadata(name, mimeType, parentId, appProperties)
        else buildJsonObject { put("name", name); put("appProperties", JsonObject(appProperties.mapValues { JsonPrimitive(it.value) })) }
        val boundary = "notesapp-${System.nanoTime()}"
        val payload = okio.Buffer().apply {
            writeUtf8("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n")
            writeUtf8(meta.toString())
            writeUtf8("\r\n--$boundary\r\nContent-Type: $mimeType\r\n\r\n")
            write(bytes)
            writeUtf8("\r\n--$boundary--")
        }.readByteArray()
        val body = payload.toRequestBody("multipart/related; boundary=$boundary".toMediaType())
        val url = (if (existingFileId == null) "$uploadBase/files" else "$uploadBase/files/$existingFileId").toHttpUrl().newBuilder()
            .addQueryParameter("uploadType", "multipart").addQueryParameter("fields", FIELDS).build()
        val req = Request.Builder().url(url).let { if (existingFileId == null) it.post(body) else it.patch(body) }
        return call(req) { parseFile(it) }
    }

    /**
     * Resumable upload from a file, in 256 KiB-aligned chunks. If a chunk fails with a recoverable error the
     * session is queried for the committed offset and the upload continues from there, so an interruption never
     * restarts from zero. [onProgress] receives (bytesSent, total).
     */
    suspend fun uploadResumable(
        name: String, mimeType: String, file: File, parentId: String?, appProperties: Map<String, String> = emptyMap(),
        existingFileId: String? = null, onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): DriveFile = withContext(Dispatchers.IO) {
        val total = file.length()
        val meta = if (existingFileId == null) metadata(name, mimeType, parentId, appProperties)
        else buildJsonObject { put("name", name); put("appProperties", JsonObject(appProperties.mapValues { JsonPrimitive(it.value) })) }
        val initUrl = (if (existingFileId == null) "$uploadBase/files" else "$uploadBase/files/$existingFileId").toHttpUrl().newBuilder()
            .addQueryParameter("uploadType", "resumable").addQueryParameter("fields", FIELDS).build()
        val initReq = Request.Builder().url(initUrl)
            .header("X-Upload-Content-Type", mimeType).header("X-Upload-Content-Length", total.toString())
            .let { if (existingFileId == null) it.post(meta.jsonBody()) else it.patch(meta.jsonBody()) }
        val session = execute(initReq) { resp -> resp.header("Location") ?: throw DriveException.Api(resp.code, "Missing upload session URL") }

        var offset = 0L
        var failures = 0
        RandomAccessFile(file, "r").use { raf ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val size = minOf(CHUNK, total - offset).toInt()
                val buf = ByteArray(size).also { raf.seek(offset); raf.readFully(it) }
                val range = if (total == 0L) "bytes */0" else "bytes $offset-${offset + size - 1}/$total"
                val req = Request.Builder().url(session).put(buf.toRequestBody(null, 0, size)).header("Content-Range", range).build()
                try {
                    val outcome = executeRaw(req) { resp ->
                        when (resp.code) {
                            200, 201 -> Chunk.Done(parseFile(json.parseToJsonElement(resp.body.string()).jsonObject))
                            308 -> Chunk.More(resp.header("Range")?.substringAfter("-")?.toLongOrNull()?.plus(1) ?: 0L)
                            else -> throw errorFrom(resp)
                        }
                    }
                    failures = 0
                    when (outcome) {
                        is Chunk.Done -> { onProgress(total, total); return@withContext outcome.file }
                        is Chunk.More -> { offset = outcome.committed; onProgress(offset, total) }
                    }
                } catch (e: DriveException) {
                    if (!e.isRecoverable || ++failures > MAX_CHUNK_FAILURES) throw e
                    kotlinx.coroutines.delay(1_000L shl (failures - 1))
                    offset = queryCommitted(session, total) ?: return@withContext (queryDone(session, total) ?: throw e)
                }
            }
            @Suppress("UNREACHABLE_CODE")
            throw IllegalStateException("unreachable")
        }
    }

    private sealed interface Chunk {
        data class Done(val file: DriveFile) : Chunk
        data class More(val committed: Long) : Chunk
    }

    /** Asks the session how many bytes it has. Null means the upload already completed. */
    private suspend fun queryCommitted(session: String, total: Long): Long? {
        val req = Request.Builder().url(session).put(ByteArray(0).toRequestBody(null)).header("Content-Range", "bytes */$total").build()
        return executeRaw(req) { resp ->
            when (resp.code) {
                308 -> resp.header("Range")?.substringAfter("-")?.toLongOrNull()?.plus(1) ?: 0L
                200, 201 -> null
                else -> throw errorFrom(resp)
            }
        }
    }

    private suspend fun queryDone(session: String, total: Long): DriveFile? {
        val req = Request.Builder().url(session).put(ByteArray(0).toRequestBody(null)).header("Content-Range", "bytes */$total").build()
        return executeRaw(req) { resp -> if (resp.code in 200..201) parseFile(json.parseToJsonElement(resp.body.string()).jsonObject) else null }
    }

    // ---- download -------------------------------------------------------------------------------------------

    /** Streams file content into [sink]. Returns bytes written. [onProgress] receives (written, totalOrMinus1). */
    suspend fun download(fileId: String, sink: OutputStream, onProgress: (Long, Long) -> Unit = { _, _ -> }): Long =
        withContext(Dispatchers.IO) {
            val ctx = currentCoroutineContext() // captured here: the read loop below runs in a non-suspend callback
            val req = Request.Builder().url(filesUrl(fileId).addQueryParameter("alt", "media").build()).get()
            execute(req) { resp ->
                val len = resp.body.contentLength()
                var written = 0L
                resp.body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        ctx.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        sink.write(buf, 0, n); written += n; onProgress(written, len)
                    }
                }
                written
            }
        }

    suspend fun downloadBytes(fileId: String): ByteArray = java.io.ByteArrayOutputStream().also { download(fileId, it) }.toByteArray()

    // ---- plumbing -------------------------------------------------------------------------------------------

    private fun filesUrl(id: String? = null) = "$apiBase/files${id?.let { "/$it" } ?: ""}".toHttpUrl().newBuilder()

    private fun metadata(name: String, mime: String, parentId: String?, props: Map<String, String>) = buildJsonObject {
        put("name", name)
        put("mimeType", mime)
        parentId?.let { put("parents", JsonArray(listOf(JsonPrimitive(it)))) }
        if (props.isNotEmpty()) put("appProperties", JsonObject(props.mapValues { JsonPrimitive(it.value) }))
    }

    private fun JsonObject.jsonBody(): RequestBody = toString().toRequestBody("application/json; charset=UTF-8".toMediaType())

    private fun parseFile(raw: String) = parseFile(json.parseToJsonElement(raw).jsonObject)

    private fun parseFile(o: JsonObject) = DriveFile(
        id = o.getValue("id").jsonPrimitive.content,
        name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        mimeType = o["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        size = o["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
        modifiedTime = o["modifiedTime"]?.jsonPrimitive?.contentOrNull,
        md5Checksum = o["md5Checksum"]?.jsonPrimitive?.contentOrNull,
        version = o["version"]?.jsonPrimitive?.contentOrNull,
        parents = (o["parents"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content },
        appProperties = (o["appProperties"] as? JsonObject).orEmpty().mapValues { it.value.jsonPrimitive.content },
    )

    private suspend fun <T> call(builder: Request.Builder, parse: (String) -> T): T =
        withContext(Dispatchers.IO) { execute(builder) { resp -> parse(resp.body.string()) } }

    /** Adds auth, runs the request, maps errors. */
    private suspend fun <T> execute(builder: Request.Builder, handle: (Response) -> T): T =
        executeRaw(builder.header("Authorization", "Bearer ${tokenProvider()}").build()) { resp ->
            if (!resp.isSuccessful) throw errorFrom(resp)
            handle(resp)
        }

    private suspend fun <T> executeRaw(request: Request, handle: (Response) -> T): T {
        val req = if (request.header("Authorization") == null)
            request.newBuilder().header("Authorization", "Bearer ${tokenProvider()}").build() else request
        return withContext(Dispatchers.IO) {
            try {
                client.newCall(req).execute().use(handle)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                throw DriveException.Network(e)
            }
        }
    }

    private fun errorFrom(resp: Response): DriveException {
        val raw = runCatching { resp.body.string() }.getOrDefault("")
        val reason = runCatching {
            json.parseToJsonElement(raw).jsonObject["error"]?.jsonObject?.get("errors")?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("reason")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        val message = runCatching { json.parseToJsonElement(raw).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }
            .getOrNull() ?: resp.message
        return when {
            resp.code == 401 -> DriveException.AuthExpired()
            resp.code == 404 -> DriveException.NotFound()
            reason == "storageQuotaExceeded" -> DriveException.QuotaExceeded()
            reason == "accessNotConfigured" || reason == "SERVICE_DISABLED" -> DriveException.ApiDisabled()
            resp.code == 429 || reason in RATE_REASONS ->
                DriveException.RateLimited(resp.header("Retry-After")?.toLongOrNull()?.times(1000))
            resp.code == 403 && reason == "insufficientPermissions" -> DriveException.AuthExpired("Drive permission was revoked. Please reconnect.")
            else -> DriveException.Api(resp.code, message)
        }
    }

    companion object {
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
        const val SIMPLE_UPLOAD_LIMIT = 5 * 1024 * 1024
        private const val CHUNK = 256L * 1024 * 8 // 2 MiB, multiple of 256 KiB as required
        private const val MAX_CHUNK_FAILURES = 5
        private val RATE_REASONS = setOf("rateLimitExceeded", "userRateLimitExceeded", "backendError")
        private const val FIELDS = "id,name,mimeType,size,modifiedTime,md5Checksum,version,parents,appProperties"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
