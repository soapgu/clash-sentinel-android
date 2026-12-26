package com.soapgu.clashsentinel.data.local.secure

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.soapgu.clashsentinel.domain.model.SecretConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.SecureRandom

private val Context.secureConfigDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sentinel_secure_config",
)

/**
 * 加密存储订阅 URL、CMFA 控制接口密钥与本地回环网关随机 token。
 */
class SecureConfigStore(
    private val context: Context,
    private val crypto: KeystoreCrypto,
) {
    private val subscriptionUrlKey = stringPreferencesKey("enc_subscription_url")
    private val controllerSecretKey = stringPreferencesKey("enc_controller_secret")
    private val localGatewayTokenKey = stringPreferencesKey("enc_local_gateway_token")

    val configFlow: Flow<SecretConfig> = context.secureConfigDataStore.data.map { prefs ->
        SecretConfig(
            subscriptionUrl = decryptSafely(prefs[subscriptionUrlKey]),
            controllerSecret = decryptSafely(prefs[controllerSecretKey]),
            localGatewayToken = decryptSafely(prefs[localGatewayTokenKey]),
        )
    }

    suspend fun getOrInitialize(): SecretConfig {
        val current = configFlow.first()
        if (current.localGatewayToken.isNotBlank()) return current

        val generatedToken = generateRandomToken()
        context.secureConfigDataStore.edit { prefs ->
            if (prefs[localGatewayTokenKey].isNullOrEmpty()) {
                prefs[localGatewayTokenKey] = crypto.encrypt(generatedToken)
            }
        }
        return configFlow.first()
    }

    suspend fun updateSubscriptionUrl(url: String) {
        context.secureConfigDataStore.edit { prefs ->
            prefs[subscriptionUrlKey] = crypto.encrypt(url.trim())
        }
    }

    suspend fun updateControllerSecret(secret: String) {
        context.secureConfigDataStore.edit { prefs ->
            prefs[controllerSecretKey] = crypto.encrypt(secret.trim())
        }
    }

    private fun decryptSafely(encoded: String?): String {
        if (encoded.isNullOrEmpty()) return ""
        return runCatching { crypto.decrypt(encoded) }.getOrDefault("")
    }

    private fun generateRandomToken(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}
