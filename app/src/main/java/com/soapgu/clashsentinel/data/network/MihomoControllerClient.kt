package com.soapgu.clashsentinel.data.network

import com.soapgu.clashsentinel.domain.model.HealthStatusDetail
import com.soapgu.clashsentinel.domain.model.Ipv4Validator
import com.soapgu.clashsentinel.domain.model.SensitiveRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

sealed interface ControllerConfigResult {
    data class Success(
        val proxyPort: Int,
        val rawMixedPort: Int?,
        val rawHttpPort: Int?,
    ) : ControllerConfigResult

    data class Failure(
        val detail: HealthStatusDetail,
        val message: String,
    ) : ControllerConfigResult
}

interface MihomoControllerGateway {
    suspend fun fetchRuntimeConfig(
        baseUrl: String,
        secret: String,
        timeoutMs: Long,
    ): ControllerConfigResult

    suspend fun queryLocalDnsA(
        baseUrl: String,
        secret: String,
        domain: String,
        timeoutMs: Long,
    ): List<String>
}

/**
 * CMFA / Mihomo 本地控制接口只读客户端（仅限 127.0.0.1 / localhost）。
 */
class MihomoControllerClient(
    private val networkClients: NetworkClients,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : MihomoControllerGateway {

    override suspend fun fetchRuntimeConfig(
        baseUrl: String,
        secret: String,
        timeoutMs: Long,
    ): ControllerConfigResult = withContext(Dispatchers.IO) {
        val endpoint = buildUrl(baseUrl, "configs")
            ?: return@withContext ControllerConfigResult.Failure(
                detail = HealthStatusDetail.CONTROLLER_UNAVAILABLE,
                message = "CMFA 控制地址格式无效",
            )

        val request = buildAuthorizedRequest(endpoint, secret)
        val client = networkClients.createControllerClient(timeoutMs)

        try {
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 401 || response.code == 403 -> ControllerConfigResult.Failure(
                        detail = HealthStatusDetail.CONTROLLER_AUTH_FAILED,
                        message = "CMFA 控制接口认证失败 (HTTP ${response.code})",
                    )
                    !response.isSuccessful -> ControllerConfigResult.Failure(
                        detail = HealthStatusDetail.CONTROLLER_UNAVAILABLE,
                        message = "CMFA 控制接口返回异常 (HTTP ${response.code})",
                    )
                    else -> {
                        val body = response.body?.string().orEmpty()
                        parseConfigs(body)
                    }
                }
            }
        } catch (e: Exception) {
            ControllerConfigResult.Failure(
                detail = HealthStatusDetail.CONTROLLER_UNAVAILABLE,
                message = SensitiveRedactor.redactText(e.message ?: e::class.java.simpleName),
            )
        }
    }

    override suspend fun queryLocalDnsA(
        baseUrl: String,
        secret: String,
        domain: String,
        timeoutMs: Long,
    ): List<String> = withContext(Dispatchers.IO) {
        val base = baseUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: return@withContext emptyList()
        val url = base.newBuilder()
            .addPathSegments("dns/query")
            .addQueryParameter("name", domain)
            .addQueryParameter("type", "A")
            .build()
            .toString()

        val request = buildAuthorizedRequest(url, secret)
        val client = networkClients.createControllerClient(timeoutMs)

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body?.string().orEmpty()
                parseDnsQueryA(body)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseConfigs(body: String): ControllerConfigResult {
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val mixedPort = root.intField("mixed-port")?.takeIf { it in 1..65535 }
            val httpPort = root.intField("port")?.takeIf { it in 1..65535 }
            val effectivePort = mixedPort ?: httpPort ?: NetworkClients.DEFAULT_CMFA_PROXY_PORT
            ControllerConfigResult.Success(
                proxyPort = effectivePort,
                rawMixedPort = mixedPort,
                rawHttpPort = httpPort,
            )
        } catch (e: Exception) {
            ControllerConfigResult.Failure(
                detail = HealthStatusDetail.CONTROLLER_UNAVAILABLE,
                message = "无法解析 CMFA /configs 响应: ${SensitiveRedactor.redactText(e.message.orEmpty())}",
            )
        }
    }

    internal fun parseDnsQueryA(body: String): List<String> {
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val answers = root["Answer"]?.jsonArray ?: return emptyList()
            answers.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val type = obj["type"]?.jsonPrimitive?.intOrNull
                val data = obj["data"]?.jsonPrimitive?.contentOrNull?.trim()
                if (type == DNS_TYPE_A && data != null && Ipv4Validator.isValid(data)) {
                    data
                } else {
                    null
                }
            }.distinct()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun buildUrl(baseUrl: String, path: String): String? {
        val parsed = baseUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: return null
        return parsed.newBuilder().addPathSegments(path).build().toString()
    }

    private fun buildAuthorizedRequest(url: String, secret: String): Request {
        val builder = Request.Builder().url(url).get()
        val trimmedSecret = secret.trim()
        if (trimmedSecret.isNotEmpty()) {
            builder.header("Authorization", "Bearer $trimmedSecret")
        }
        return builder.build()
    }

    private fun JsonObject.intField(name: String): Int? =
        this[name]?.jsonPrimitive?.intOrNull

    companion object {
        private const val DNS_TYPE_A = 1
    }
}
