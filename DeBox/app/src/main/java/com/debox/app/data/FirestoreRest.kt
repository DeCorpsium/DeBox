package com.debox.app.data

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * Minimal Firestore client over the REST API, authorised with the Firebase user's ID token.
 * (The Firestore Android SDK can't be used together with NewPipeExtractor because both ship protobuf classes.)
 * Security rules apply exactly as with the SDK.
 */
class FirestoreRest(private val http: OkHttpClient, projectId: String) {

    private val base = "https://firestore.googleapis.com/v1/projects/$projectId/databases/(default)/documents"
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    data class Doc(val id: String, val fields: Map<String, Any?>)

    private suspend fun token(): String =
        FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
            ?: throw IOException("Not signed in")

    private fun url(path: String): HttpUrl {
        val b = base.toHttpUrl().newBuilder()
        path.split('/').filter { it.isNotEmpty() }.forEach { b.addPathSegment(it) }
        return b.build()
    }

    private suspend fun call(builder: Request.Builder): Pair<Int, String> {
        val t = token()
        return withContext(Dispatchers.IO) {
            http.newCall(builder.header("Authorization", "Bearer $t").build()).execute().use {
                it.code to it.body?.string().orEmpty()
            }
        }
    }

    private fun check(code: Int, body: String) {
        if (code !in 200..299) {
            val msg = runCatching {
                json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            throw IOException(msg ?: "Firestore error $code")
        }
    }

    /** Reads one document, or null if it doesn't exist. */
    suspend fun get(path: String): Doc? {
        val (code, body) = call(Request.Builder().url(url(path)).get())
        if (code == 404) return null
        check(code, body)
        return parseDoc(json.parseToJsonElement(body).jsonObject)
    }

    /** Lists all documents of a collection. */
    suspend fun list(collectionPath: String): List<Doc> {
        val out = mutableListOf<Doc>()
        var pageToken: String? = null
        do {
            val u = url(collectionPath).newBuilder().addQueryParameter("pageSize", "300")
            pageToken?.let { u.addQueryParameter("pageToken", it) }
            val (code, body) = call(Request.Builder().url(u.build()).get())
            if (code == 404) return out
            check(code, body)
            val obj = json.parseToJsonElement(body).jsonObject
            (obj["documents"] as? JsonArray)?.forEach { out += parseDoc(it.jsonObject) }
            pageToken = (obj["nextPageToken"] as? JsonPrimitive)?.contentOrNull
        } while (pageToken != null)
        return out
    }

    /** Creates or replaces a document. */
    suspend fun set(path: String, fields: Map<String, Any?>) {
        val payload = buildJsonObject { put("fields", encodeFields(fields)) }.toString()
        val (code, body) = call(Request.Builder().url(url(path)).patch(payload.toRequestBody(jsonType)))
        check(code, body)
    }

    suspend fun delete(path: String) {
        val (code, body) = call(Request.Builder().url(url(path)).delete())
        if (code != 404) check(code, body)
    }

    // ---------- Firestore value encoding ----------

    private fun encodeFields(fields: Map<String, Any?>): JsonObject = buildJsonObject {
        fields.forEach { (k, v) -> put(k, encode(v)) }
    }

    private fun encode(v: Any?): JsonObject = when (v) {
        null -> buildJsonObject { put("nullValue", JsonNull) }
        is String -> buildJsonObject { put("stringValue", v) }
        is Boolean -> buildJsonObject { put("booleanValue", v) }
        is Int, is Long -> buildJsonObject { put("integerValue", v.toString()) }
        is Number -> buildJsonObject { put("doubleValue", v.toDouble()) }
        is List<*> -> buildJsonObject {
            put("arrayValue", buildJsonObject { put("values", buildJsonArray { v.forEach { add(encode(it)) } }) })
        }
        is Map<*, *> -> buildJsonObject {
            put("mapValue", buildJsonObject {
                put("fields", buildJsonObject { v.forEach { (k, x) -> put(k.toString(), encode(x)) } })
            })
        }
        else -> buildJsonObject { put("stringValue", v.toString()) }
    }

    private fun parseDoc(obj: JsonObject): Doc {
        val name = (obj["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val fields = (obj["fields"] as? JsonObject)?.mapValues { (_, v) -> decode(v) }.orEmpty()
        return Doc(name.substringAfterLast('/'), fields)
    }

    private fun decode(e: JsonElement): Any? {
        val o = e as? JsonObject ?: return null
        val (type, value) = o.entries.firstOrNull() ?: return null
        return when (type) {
            "stringValue" -> value.jsonPrimitive.contentOrNull
            "booleanValue" -> value.jsonPrimitive.booleanOrNull
            "integerValue" -> value.jsonPrimitive.contentOrNull?.toLongOrNull()
            "doubleValue" -> value.jsonPrimitive.doubleOrNull
            "timestampValue" -> value.jsonPrimitive.contentOrNull
            "arrayValue" -> (value.jsonObject["values"] as? JsonArray)?.map { decode(it) }.orEmpty()
            "mapValue" -> (value.jsonObject["fields"] as? JsonObject)?.mapValues { (_, v) -> decode(v) }.orEmpty()
            else -> null
        }
    }
}
