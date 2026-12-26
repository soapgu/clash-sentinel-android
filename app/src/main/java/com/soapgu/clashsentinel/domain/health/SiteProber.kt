package com.soapgu.clashsentinel.domain.health

import com.soapgu.clashsentinel.domain.model.ServiceStatus
import com.soapgu.clashsentinel.domain.model.SiteErrorType
import com.soapgu.clashsentinel.domain.model.SiteResult
import com.soapgu.clashsentinel.domain.model.SiteTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

data class SiteProbeEndpoints(
    val baidu: String = "https://www.baidu.com/",
    val taobao: String = "https://www.taobao.com/",
    val tencent: String = "https://www.qq.com/favicon.ico",
    val google: String = "https://www.google.com/generate_204",
    val github: String = "https://github.com/",
    val openAiStatus: String = "https://status.openai.com/api/v2/summary.json",
) {
    fun urlFor(target: SiteTarget): String = when (target) {
        SiteTarget.BAIDU -> baidu
        SiteTarget.TAOBAO -> taobao
        SiteTarget.TENCENT -> tencent
        SiteTarget.GOOGLE -> google
        SiteTarget.GITHUB -> github
        SiteTarget.OPENAI_STATUS -> openAiStatus
    }
}

/**
 * 负责单站点 HTTP 探测与错误归因；失败时严格不写入 HTTP 状态码或虚假耗时。
 */
class SiteProber(
    private val openAiStatusParser: OpenAiStatusParser = OpenAiStatusParser(),
    private val endpoints: SiteProbeEndpoints = SiteProbeEndpoints(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val nanoClock: () -> Long = { System.nanoTime() },
) {
    suspend fun probeSite(
        target: SiteTarget,
        client: OkHttpClient,
        isProxyChannel: Boolean,
        overrideUrl: String? = null,
    ): SiteResult = withContext(Dispatchers.IO) {
        val url = overrideUrl ?: endpoints.urlFor(target)
        val useHead = target == SiteTarget.BAIDU ||
            target == SiteTarget.TAOBAO ||
            target == SiteTarget.TENCENT
        val startNs = nanoClock()

        try {
            val requestBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", PROBE_USER_AGENT)
                .header("Cache-Control", "no-cache")
            if (useHead) {
                requestBuilder.head()
            } else {
                requestBuilder.get()
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val code = response.code
                val bodyText = if (target == SiteTarget.OPENAI_STATUS && code in 200..299) {
                    response.body?.string().orEmpty()
                } else {
                    response.body?.close()
                    ""
                }
                val durationMs = ((nanoClock() - startNs) / 1_000_000L).coerceAtLeast(0L)
                val checkedAt = clock()

                if (code in 200..499) {
                    val openAiSummary = if (target == SiteTarget.OPENAI_STATUS) {
                        if (code in 200..299) {
                            openAiStatusParser.parse(bodyText)
                        } else {
                            OpenAiStatusSummary(ServiceStatus.UNKNOWN, null)
                        }
                    } else {
                        null
                    }
                    SiteResult(
                        target = target,
                        reachable = true,
                        httpStatus = code,
                        durationMs = durationMs,
                        errorType = null,
                        checkedAtEpochMs = checkedAt,
                        serviceStatus = openAiSummary?.serviceStatus,
                        incidentSummary = openAiSummary?.incidentSummary,
                    )
                } else {
                    SiteResult(
                        target = target,
                        reachable = false,
                        httpStatus = null,
                        durationMs = null,
                        errorType = SiteErrorType.HTTP,
                        checkedAtEpochMs = checkedAt,
                        serviceStatus = if (target == SiteTarget.OPENAI_STATUS) ServiceStatus.UNKNOWN else null,
                        incidentSummary = null,
                    )
                }
            }
        } catch (e: Exception) {
            SiteResult(
                target = target,
                reachable = false,
                httpStatus = null,
                durationMs = null,
                errorType = classifyError(e, isProxyChannel),
                checkedAtEpochMs = clock(),
                serviceStatus = if (target == SiteTarget.OPENAI_STATUS) ServiceStatus.UNKNOWN else null,
                incidentSummary = null,
            )
        }
    }

    private fun classifyError(error: Exception, isProxyChannel: Boolean): SiteErrorType {
        val msg = error.message.orEmpty().lowercase()
        return when {
            error is SocketTimeoutException || error is InterruptedIOException -> SiteErrorType.TIMEOUT
            error is UnknownHostException -> SiteErrorType.DNS
            error is SSLException -> SiteErrorType.TLS
            isProxyChannel && (msg.contains("proxy") || msg.contains("tunnel") || error is ConnectException) ->
                SiteErrorType.PROXY
            error is ConnectException -> SiteErrorType.CONNECTION
            else -> SiteErrorType.UNKNOWN
        }
    }

    companion object {
        private const val PROBE_USER_AGENT = "ClashSentinelAndroid/0.1"
    }
}
