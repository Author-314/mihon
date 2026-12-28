package mihon.desktop

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal const val KEIYOUSHI = "https://github.com/keiyoushi/extensions/raw/repo/index.pb"

private const val EXTENSION_FIELDS = "pkgName name lang isInstalled hasUpdate isObsolete storeIndexUrl"
private const val CHAPTER_FIELDS = "id name isRead lastPageRead"
private const val SERIES_FIELDS = "id title thumbnailUrl description inLibrary categories { nodes { id name } }"

@Serializable
internal data class Connection<T>(val nodes: List<T>)

@Serializable
internal data class Extension(
    val pkgName: String,
    val name: String,
    val lang: String,
    val isInstalled: Boolean,
    val hasUpdate: Boolean,
    val isObsolete: Boolean,
    val storeIndexUrl: String? = null,
)

@Serializable
internal data class Store(val name: String, val indexUrl: String)

@Serializable
internal data class Source(val id: String, val displayName: String, val lang: String)

@Serializable
internal data class Category(val id: Int, val name: String)

@Serializable
internal data class Series(
    val id: Int,
    val title: String,
    val thumbnailUrl: String?,
    val description: String? = null,
    val inLibrary: Boolean = false,
    val categories: Connection<Category> = Connection(emptyList()),
    val lastReadChapter: Chapter? = null,
    val firstUnreadChapter: Chapter? = null,
)

@Serializable
internal data class Chapter(val id: Int, val name: String, val isRead: Boolean, val lastPageRead: Int)

@Serializable
internal data class SeriesDetails(val manga: Series, val chapters: List<Chapter>)

@Serializable
internal data class SearchPage(val mangas: List<Series>, val hasNextPage: Boolean)

@Serializable
internal data class ChapterPages(val pages: List<String>, val chapter: Chapter)

internal enum class ExtensionAction(val field: String) {
    Install("install"),
    Update("update"),
    Uninstall("uninstall"),
}

internal class Suwayomi(private val base: URI) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(8))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    suspend fun isReady(): Boolean = try {
        request("{ aboutServer { version } }", timeout = Duration.ofSeconds(2))
        true
    } catch (_: IOException) {
        false
    } catch (_: IllegalStateException) {
        false
    }

    suspend fun stores(): List<Store> = query<Connection<Store>>(
        "extensionStores",
        "{ extensionStores { nodes { name indexUrl } } }",
    ).nodes

    suspend fun extensions(): List<Extension> = query<Connection<Extension>>(
        "extensions",
        "{ extensions { nodes { $EXTENSION_FIELDS } } }",
    ).nodes

    suspend fun refreshExtensions() {
        request("mutation { fetchExtensions(input: {}) { __typename } }")
    }

    suspend fun addStore(url: String) {
        val address = URI(url)
        require(address.scheme.equals("https", true) && address.host != null && address.userInfo == null) {
            "Enter an HTTPS extension store URL."
        }
        storeMutation("addExtensionStore", "AddExtensionStoreInput", url)
    }

    suspend fun removeStore(url: String) = storeMutation("removeExtensionStore", "RemoveExtensionStoreInput", url)

    private suspend fun storeMutation(field: String, input: String, url: String) {
        mutate(field, input, buildJsonObject { put("indexUrl", url) })
    }

    suspend fun changeExtension(extension: Extension, action: ExtensionAction) {
        mutate("updateExtension", "UpdateExtensionInput", buildJsonObject {
            put("id", extension.pkgName)
            put("patch", buildJsonObject { put(action.field, true) })
        })
    }

    suspend fun sources(): List<Source> = query<Connection<Source>>(
        "sources",
        "{ sources { nodes { id displayName lang } } }",
    ).nodes.filter { it.id != "0" }

    suspend fun search(source: Source, term: String, page: Int): SearchPage = query(
        "fetchSourceManga",
        "mutation(\$input: FetchSourceMangaInput!) { fetchSourceManga(input: \$input) { mangas { id title thumbnailUrl } hasNextPage } }",
        input(buildJsonObject {
            put("source", source.id)
            put("type", if (term.isBlank()) "POPULAR" else "SEARCH")
            put("query", term)
            put("page", page)
        }),
    )

    suspend fun details(id: Int): SeriesDetails = query(
        "fetchMangaAndChapters",
        """
        mutation(${'$'}input: FetchMangaAndChaptersInput!) {
            fetchMangaAndChapters(input: ${'$'}input) {
                manga { $SERIES_FIELDS }
                chapters { $CHAPTER_FIELDS }
            }
        }
        """.trimIndent(),
        input(buildJsonObject {
            put("id", id)
            put("fetchManga", true)
            put("fetchChapters", true)
        }),
    )

    suspend fun library(): List<Series> = query<Connection<Series>>(
        "mangas",
        """
        { mangas(filter: { inLibrary: { equalTo: true } }) { nodes {
            $SERIES_FIELDS lastReadChapter { $CHAPTER_FIELDS } firstUnreadChapter { $CHAPTER_FIELDS }
        } } }
        """.trimIndent(),
    ).nodes

    suspend fun categories(): List<Category> = query<Connection<Category>>(
        "categories",
        "{ categories { nodes { id name } } }",
    ).nodes

    suspend fun saveSeries(id: Int, saved: Boolean) {
        mutate("updateManga", "UpdateMangaInput", buildJsonObject {
            put("id", id)
            put("patch", buildJsonObject { put("inLibrary", saved) })
        })
    }

    suspend fun createCategory(name: String) {
        mutate("createCategory", "CreateCategoryInput", buildJsonObject { put("name", name) })
    }

    suspend fun moveSeries(ids: Set<Int>, to: Int, remove: Set<Int>) {
        mutate("updateMangasCategories", "UpdateMangasCategoriesInput", buildJsonObject {
            put("ids", JsonArray(ids.map(::JsonPrimitive)))
            put("patch", buildJsonObject {
                put("addToCategories", JsonArray(listOf(JsonPrimitive(to))))
                put("removeFromCategories", JsonArray((remove - to).map(::JsonPrimitive)))
            })
        })
    }

    suspend fun chapterPages(id: Int): ChapterPages = query(
        "fetchChapterPages",
        "mutation(\$id: Int!) { fetchChapterPages(input: { chapterId: \$id }) { pages chapter { $CHAPTER_FIELDS } } }",
        buildJsonObject { put("id", id) },
    )

    suspend fun saveProgress(id: Int, page: Int, read: Boolean) {
        mutate("updateChapter", "UpdateChapterInput", buildJsonObject {
            put("id", id)
            put("patch", buildJsonObject {
                put("lastPageRead", page)
                if (read) put("isRead", true)
            })
        })
    }

    suspend fun image(path: String): ByteArray = runInterruptible(Dispatchers.IO) {
        val url = base.resolve(path)
        check(url.scheme in setOf("http", "https")) { "Unsupported image URL." }
        val request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(30)).build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofByteArray())
        if (response.statusCode() !in 200..299) throw IOException("Image load failed (HTTP ${response.statusCode()}).")
        response.body()
    }

    private fun input(value: JsonObject): JsonObject = buildJsonObject { put("input", value) }

    private suspend fun mutate(field: String, type: String, values: JsonObject) {
        val response = request("mutation(\$input: $type!) { $field(input: \$input) { __typename } }", input(values))
        check(response[field] != null && response[field] != JsonNull) { "The engine did not confirm the change." }
    }

    private suspend inline fun <reified T> query(field: String, text: String, variables: JsonObject = JsonObject(emptyMap())): T {
        val result = request(text, variables)[field]
        check(result != null && result != JsonNull) { "The engine returned no result for $field." }
        return json.decodeFromJsonElement(kotlinx.serialization.serializer<T>(), result)
    }

    private suspend fun request(
        text: String,
        variables: JsonObject = JsonObject(emptyMap()),
        timeout: Duration = Duration.ofSeconds(75),
    ): JsonObject = runInterruptible(Dispatchers.IO) {
        val body = buildJsonObject {
            put("query", text)
            put("variables", variables)
        }
        val request = HttpRequest.newBuilder(base.resolve("api/graphql"))
            .timeout(timeout)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) throw IOException("Engine request failed (HTTP ${response.statusCode()}).")
        val result = json.parseToJsonElement(response.body()).jsonObject
        val errors = (result["errors"] as? JsonArray).orEmpty()
        check(errors.isEmpty()) {
            errors.mapNotNull { it.jsonObject["message"]?.jsonPrimitive?.contentOrNull }.joinToString(" · ")
        }
        result["data"]?.jsonObject ?: error("The extension engine returned no data.")
    }
}
