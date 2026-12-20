package com.sanxia.metrodingpu

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class TrainArrival(
    val estimateMinutes: Int?,
    val serviceStatus: Int,
    val tripHeadSign: String,
    val updateTime: String
)

data class LiveBoardResult(
    val trains: List<TrainArrival>,
    val rawCount: Int,
    val errorMessage: String? = null
)

class TdxClient(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "tdx_sanxia_metro_prefs"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_CLIENT_SECRET = "client_secret"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_TOKEN_EXPIRES_AT = "token_expires_at"

        private const val TOKEN_URL =
            "https://tdx.transportdata.tw/auth/realms/TDXConnect/protocol/openid-connect/token"
        private const val LIVEBOARD_LB06_URL =
            "https://tdx.transportdata.tw/api/basic/v2/Rail/Metro/LiveBoard/NTMC?\$filter=StationID%20eq%20'LB06'&\$format=JSON"
    }

    fun getClientId(): String {
        val saved = prefs.getString(KEY_CLIENT_ID, "")?.trim().orEmpty()
        return saved.ifEmpty { BuildConfig.TDX_CLIENT_ID.trim() }
    }

    fun getClientSecret(): String {
        val saved = prefs.getString(KEY_CLIENT_SECRET, "")?.trim().orEmpty()
        return saved.ifEmpty { BuildConfig.TDX_CLIENT_SECRET.trim() }
    }

    fun saveCredentials(clientId: String, clientSecret: String) {
        prefs.edit()
            .putString(KEY_CLIENT_ID, clientId.trim())
            .putString(KEY_CLIENT_SECRET, clientSecret.trim())
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_TOKEN_EXPIRES_AT)
            .apply()
    }

    fun hasCredentials(): Boolean {
        return getClientId().isNotEmpty() && getClientSecret().isNotEmpty()
    }

    private fun clearToken() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_TOKEN_EXPIRES_AT)
            .apply()
    }

    private fun fetchAccessToken(forceRefresh: Boolean = false): String {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cachedToken = prefs.getString(KEY_ACCESS_TOKEN, null)
            val expiresAt = prefs.getLong(KEY_TOKEN_EXPIRES_AT, 0L)
            if (!cachedToken.isNullOrEmpty() && now < expiresAt) {
                return cachedToken
            }
        }

        val clientId = getClientId()
        val clientSecret = getClientSecret()
        if (clientId.isEmpty() || clientSecret.isEmpty()) {
            throw IllegalStateException("尚未設定 TDX Client ID 與 Client Secret")
        }

        val conn = (URL(TOKEN_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 10_000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }

        try {
            val body = "grant_type=client_credentials" +
                "&client_id=" + URLEncoder.encode(clientId, "UTF-8") +
                "&client_secret=" + URLEncoder.encode(clientSecret, "UTF-8")

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseText = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { br -> br.readText() }
            }.orEmpty()

            if (code !in 200..299) {
                throw IllegalStateException("取得 TDX Token 失敗 (HTTP $code)，請確認金鑰是否正確")
            }

            val json = JSONObject(responseText)
            val token = json.getString("access_token")
            val expiresInSec = json.optLong("expires_in", 86_400L)
            val safeExpiresAt = now + maxOf(60L, expiresInSec - 300L) * 1000L

            prefs.edit()
                .putString(KEY_ACCESS_TOKEN, token)
                .putLong(KEY_TOKEN_EXPIRES_AT, safeExpiresAt)
                .apply()

            return token
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchSanxiaToDingpu(): LiveBoardResult = withContext(Dispatchers.IO) {
        if (!hasCredentials()) {
            return@withContext LiveBoardResult(
                trains = emptyList(),
                rawCount = 0,
                errorMessage = "請點右上角「設定金鑰」輸入 TDX Client ID 與 Client Secret"
            )
        }

        try {
            var token = fetchAccessToken(forceRefresh = false)
            var response = requestLiveBoard(token)

            if (response.first == 401) {
                clearToken()
                token = fetchAccessToken(forceRefresh = true)
                response = requestLiveBoard(token)
            }

            val (code, body) = response
            if (code == 429) {
                return@withContext LiveBoardResult(
                    trains = emptyList(),
                    rawCount = 0,
                    errorMessage = "請求過於頻繁 (HTTP 429)，請稍候再試"
                )
            }
            if (code !in 200..299) {
                return@withContext LiveBoardResult(
                    trains = emptyList(),
                    rawCount = 0,
                    errorMessage = "TDX 查詢失敗 (HTTP $code)"
                )
            }

            parseLiveBoardJson(body)
        } catch (e: Exception) {
            LiveBoardResult(
                trains = emptyList(),
                rawCount = 0,
                errorMessage = e.message ?: "網路連線異常，請稍後重試"
            )
        }
    }

    private fun requestLiveBoard(token: String): Pair<Int, String> {
        val conn = (URL(LIVEBOARD_LB06_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }

        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { br -> br.readText() }
            }.orEmpty()
            code to text
        } finally {
            conn.disconnect()
        }
    }

    private fun parseLiveBoardJson(jsonText: String): LiveBoardResult {
        val array = JSONArray(jsonText)
        val matched = mutableListOf<TrainArrival>()

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val headSign = obj.optString("TripHeadSign", "")
            val destNameZh = obj.optJSONObject("DestinationStationName")?.optString("Zh_tw", "").orEmpty()
            // TDX Metro LiveBoard schema historically contains typo "DestinationStaionID"
            val destIdTypo = obj.optString("DestinationStaionID", "")
            val destIdStandard = obj.optString("DestinationStationID", "")

            val isTowardsDingpu = headSign.contains("頂埔") ||
                destNameZh.contains("頂埔") ||
                destIdTypo.equals("LB01", ignoreCase = true) ||
                destIdStandard.equals("LB01", ignoreCase = true)

            if (!isTowardsDingpu) continue

            val estimateMinutes = if (obj.has("EstimateTime") && !obj.isNull("EstimateTime")) {
                obj.optInt("EstimateTime", -1).takeIf { it >= 0 }
            } else {
                null
            }

            val serviceStatus = obj.optInt("ServiceStatus", 0)
            val rawTime = obj.optString("SrcUpdateTime", obj.optString("UpdateTime", ""))

            matched.add(
                TrainArrival(
                    estimateMinutes = estimateMinutes,
                    serviceStatus = serviceStatus,
                    tripHeadSign = headSign.ifEmpty { "往頂埔" },
                    updateTime = formatIsoTime(rawTime)
                )
            )
        }

        val sorted = matched.sortedWith(
            compareBy<TrainArrival> { it.serviceStatus != 0 }
                .thenBy { it.estimateMinutes ?: Int.MAX_VALUE }
        )

        return LiveBoardResult(
            trains = sorted,
            rawCount = array.length(),
            errorMessage = null
        )
    }

    private fun formatIsoTime(iso: String): String {
        val tIndex = iso.indexOf('T')
        if (tIndex >= 0 && iso.length >= tIndex + 9) {
            return iso.substring(tIndex + 1, tIndex + 9)
        }
        return iso
    }
}
