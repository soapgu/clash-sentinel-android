package com.soapgu.clashsentinel.domain.health

import com.soapgu.clashsentinel.domain.model.ServiceStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class OpenAiStatusSummary(
    val serviceStatus: ServiceStatus,
    val incidentSummary: String?,
)

/**
 * 解析 OpenAI Statuspage summary JSON（https://status.openai.com/api/v2/summary.json）。
 * 无法解析或字段异常时一律安全降级为 UNKNOWN，不臆断为故障。
 */
class OpenAiStatusParser(
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    fun parse(body: String): OpenAiStatusSummary {
        if (body.isBlank()) {
            return OpenAiStatusSummary(ServiceStatus.UNKNOWN, null)
        }
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val indicator = root["status"]
                ?.let { it as? JsonObject }
                ?.get("indicator")
                ?.jsonPrimitive
                ?.contentOrNull
            val serviceStatus = mapIndicator(indicator)

            val incidents = root["incidents"]?.jsonArray.orEmpty()
            val activeName = incidents
                .mapNotNull { it as? JsonObject }
                .firstOrNull { incident ->
                    val name = incident["name"]?.jsonPrimitive?.contentOrNull
                    val status = incident["status"]?.jsonPrimitive?.contentOrNull?.lowercase()
                    !name.isNullOrBlank() && status != "resolved" && status != "completed"
                }
                ?.get("name")
                ?.jsonPrimitive
                ?.contentOrNull
                ?.replace(Regex("""[\r\n\t]+"""), " ")
                ?.trim()
                ?.take(2_000)

            OpenAiStatusSummary(
                serviceStatus = serviceStatus,
                incidentSummary = activeName,
            )
        } catch (_: Exception) {
            OpenAiStatusSummary(ServiceStatus.UNKNOWN, null)
        }
    }

    private fun mapIndicator(indicator: String?): ServiceStatus = when (indicator?.lowercase()) {
        "none" -> ServiceStatus.OPERATIONAL
        "minor" -> ServiceStatus.DEGRADED
        "major" -> ServiceStatus.PARTIAL_OUTAGE
        "critical" -> ServiceStatus.MAJOR_OUTAGE
        "maintenance" -> ServiceStatus.MAINTENANCE
        else -> ServiceStatus.UNKNOWN
    }
}
