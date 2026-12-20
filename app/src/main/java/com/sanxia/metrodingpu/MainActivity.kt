package com.sanxia.metrodingpu

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var tdxClient: TdxClient

    private lateinit var tvCountdown: TextView
    private lateinit var tvUnit: TextView
    private lateinit var tvNextTrain: TextView
    private lateinit var tvUpdateInfo: TextView
    private lateinit var tvStatusMsg: TextView
    private lateinit var progressLoading: ProgressBar
    private lateinit var btnRefresh: MaterialButton
    private lateinit var btnSettings: MaterialButton

    private var pollingJob: Job? = null
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.TAIWAN)

    companion object {
        private const val POLLING_INTERVAL_MS = 20_000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tdxClient = TdxClient(this)

        tvCountdown = findViewById(R.id.tvCountdown)
        tvUnit = findViewById(R.id.tvUnit)
        tvNextTrain = findViewById(R.id.tvNextTrain)
        tvUpdateInfo = findViewById(R.id.tvUpdateInfo)
        tvStatusMsg = findViewById(R.id.tvStatusMsg)
        progressLoading = findViewById(R.id.progressLoading)
        btnRefresh = findViewById(R.id.btnRefresh)
        btnSettings = findViewById(R.id.btnSettings)

        btnRefresh.setOnClickListener {
            lifecycleScope.launch {
                refreshNow()
            }
        }

        btnSettings.setOnClickListener {
            showSettingsDialog()
        }

        if (!tdxClient.hasCredentials()) {
            showSettingsDialog()
        }
    }

    override fun onResume() {
        super.onResume()
        startPolling()
    }

    override fun onPause() {
        super.onPause()
        pollingJob?.cancel()
        pollingJob = null
    }

    private fun startPolling() {
        pollingJob?.cancel()
        pollingJob = lifecycleScope.launch {
            while (isActive) {
                refreshNow()
                delay(POLLING_INTERVAL_MS)
            }
        }
    }

    private suspend fun refreshNow() {
        progressLoading.visibility = View.VISIBLE
        btnRefresh.isEnabled = false

        val result = tdxClient.fetchSanxiaToDingpu()

        progressLoading.visibility = View.INVISIBLE
        btnRefresh.isEnabled = true

        val nowStr = timeFormat.format(Date())

        if (result.errorMessage != null) {
            tvCountdown.text = "--"
            tvCountdown.textSize = 72f
            tvCountdown.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            tvUnit.visibility = View.GONE
            tvNextTrain.visibility = View.GONE
            tvStatusMsg.text = result.errorMessage
            tvStatusMsg.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
            tvUpdateInfo.text = "最後查詢：$nowStr"
            return
        }

        val primary = result.trains.firstOrNull()
        if (primary == null) {
            tvCountdown.text = "無列車"
            tvCountdown.textSize = 52f
            tvCountdown.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            tvUnit.visibility = View.GONE
            tvNextTrain.visibility = View.GONE
            tvStatusMsg.text = if (result.rawCount == 0) {
                "目前非營運時段或尚無三峽站即時動態"
            } else {
                "目前尚無往頂埔方向列車資料"
            }
            tvStatusMsg.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            tvUpdateInfo.text = "最後查詢：$nowStr（每 20 秒自動更新）"
            return
        }

        renderPrimaryTrain(primary)

        val second = result.trains.getOrNull(1)
        if (second != null && second.serviceStatus == 0 && second.estimateMinutes != null) {
            tvNextTrain.visibility = View.VISIBLE
            val nextText = if (second.estimateMinutes <= 0) "進站中" else "${second.estimateMinutes} 分鐘"
            tvNextTrain.text = "下班車：$nextText"
        } else {
            tvNextTrain.visibility = View.GONE
        }

        val srcTimePart = if (primary.updateTime.isNotEmpty()) "｜資料時間 ${primary.updateTime}" else ""
        tvUpdateInfo.text = "查詢 $nowStr$srcTimePart"
        tvStatusMsg.text = "每 20 秒自動更新（前景模式）"
        tvStatusMsg.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
    }

    private fun renderPrimaryTrain(train: TrainArrival) {
        when (train.serviceStatus) {
            0 -> {
                val mins = train.estimateMinutes
                when {
                    mins == null -> {
                        tvCountdown.text = "--"
                        tvCountdown.textSize = 72f
                        tvCountdown.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
                        tvUnit.visibility = View.GONE
                    }
                    mins <= 0 -> {
                        tvCountdown.text = "進站中"
                        tvCountdown.textSize = 58f
                        tvCountdown.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
                        tvUnit.visibility = View.GONE
                    }
                    else -> {
                        tvCountdown.text = mins.toString()
                        tvCountdown.textSize = 96f
                        val colorRes = if (mins <= 2) R.color.accent_amber else R.color.sanying_blue_light
                        tvCountdown.setTextColor(ContextCompat.getColor(this, colorRes))
                        tvUnit.visibility = View.VISIBLE
                        tvUnit.text = "分鐘"
                    }
                }
            }
            1 -> showStatusText("尚未發車")
            2 -> showStatusText("交管不停靠")
            3 -> showStatusText("末班車已過")
            4 -> showStatusText("今日未營運")
            else -> showStatusText("暫無動態")
        }
    }

    private fun showStatusText(label: String) {
        tvCountdown.text = label
        tvCountdown.textSize = 44f
        tvCountdown.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
        tvUnit.visibility = View.GONE
    }

    private fun showSettingsDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_settings, null)
        val etClientId = view.findViewById<EditText>(R.id.etClientId)
        val etClientSecret = view.findViewById<EditText>(R.id.etClientSecret)

        etClientId.setText(tdxClient.getClientId())
        etClientSecret.setText(tdxClient.getClientSecret())

        AlertDialog.Builder(this)
            .setTitle("TDX API 金鑰設定")
            .setView(view)
            .setPositiveButton("儲存並查詢") { _, _ ->
                tdxClient.saveCredentials(
                    etClientId.text.toString(),
                    etClientSecret.text.toString()
                )
                lifecycleScope.launch {
                    refreshNow()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }
}
