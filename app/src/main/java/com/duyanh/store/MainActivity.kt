package com.duyanh.store

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import kotlin.concurrent.thread

data class ChannelInfo(
    val version: String,
    val source: String,
    val apkUrl: String,
    val fallbackUrl: String
)

data class StoreApp(
    val id: String,
    val name: String,
    val packageName: String,
    val category: String,
    val stable: ChannelInfo?,
    val beta: ChannelInfo?
)

class MainActivity : AppCompatActivity() {

    private val appsJsonUrl =
        "https://raw.githubusercontent.com/tranduyanh17/duyanhstore.github.io/main/apps.json"

    private var currentChannel = "stable" // "stable" hoặc "beta"
    private val appList = mutableListOf<StoreApp>()
    private lateinit var adapter: StoreAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val btnStable = findViewById<Button>(R.id.btnStable)
        val btnBeta = findViewById<Button>(R.id.btnBeta)
        val recycler = findViewById<RecyclerView>(R.id.rvApps)

        adapter = StoreAdapter(
            items = appList,
            getChannel = { currentChannel },
            onInstallClick = { app -> handleInstall(app) }
        )
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        fun updateChannelButtons() {
            btnStable.isEnabled = currentChannel != "stable"
            btnBeta.isEnabled = currentChannel != "beta"
            adapter.notifyDataSetChanged()
        }

        btnStable.setOnClickListener {
            currentChannel = "stable"
            updateChannelButtons()
            Toast.makeText(this, "Đang dùng kênh Stable", Toast.LENGTH_SHORT).show()
        }

        btnBeta.setOnClickListener {
            currentChannel = "beta"
            updateChannelButtons()
            Toast.makeText(this, "Đang dùng kênh Beta", Toast.LENGTH_SHORT).show()
        }

        updateChannelButtons()
        fetchAppsFromGitHub()
    }

    private fun fetchAppsFromGitHub() {
        thread {
            try {
                val rawJson = URL(appsJsonUrl).readText()
                val parsed = parseAppsJson(rawJson)
                runOnUiThread {
                    appList.clear()
                    appList.addAll(parsed)
                    adapter.notifyDataSetChanged()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(
                        this,
                        "Không tải được apps.json: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun parseAppsJson(raw: String): List<StoreApp> {
        val arr = JSONArray(raw)
        val result = mutableListOf<StoreApp>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val channels = obj.optJSONObject("channels")
            result.add(
                StoreApp(
                    id = obj.optString("id"),
                    name = obj.optString("name"),
                    packageName = obj.optString("packageName"),
                    category = obj.optString("category", "Khác"),
                    stable = parseChannel(channels?.optJSONObject("stable")),
                    beta = parseChannel(channels?.optJSONObject("beta"))
                )
            )
        }
        return result
    }

    private fun parseChannel(obj: JSONObject?): ChannelInfo? {
        if (obj == null) return null
        return ChannelInfo(
            version = obj.optString("version", "Mới nhất"),
            source = obj.optString("source", "fdroid"),
            apkUrl = obj.optString("apkUrl", ""),
            fallbackUrl = obj.optString("fallbackUrl", "")
        )
    }

    private fun handleInstall(app: StoreApp) {
        val chosen = if (currentChannel == "beta") {
            app.beta ?: run {
                Toast.makeText(this, "${app.name} chưa có Beta, chuyển về Stable", Toast.LENGTH_SHORT).show()
                app.stable
            }
        } else {
            app.stable ?: app.beta
        }

        if (chosen == null) {
            Toast.makeText(this, "Thiếu cấu hình kênh cho ${app.name}", Toast.LENGTH_SHORT).show()
            return
        }

        if (chosen.source == "aurora") {
            val auroraIntent = packageManager.getLaunchIntentForPackage("com.aurora.store")
            if (auroraIntent != null) {
                startActivity(auroraIntent)
                return
            }
        }

        if (chosen.apkUrl.isNotBlank() && chosen.apkUrl.endsWith(".apk", ignoreCase = true)) {
            val safeName = "${app.id}_${currentChannel}.apk"
            downloadAndInstallApk(chosen.apkUrl, safeName)
        } else if (chosen.fallbackUrl.isNotBlank()) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(chosen.fallbackUrl)))
        } else {
            Toast.makeText(this, "Chưa có link tải cho ${app.name}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun downloadAndInstallApk(url: String, fileName: String) {
        Toast.makeText(this, "Đang tải $fileName...", Toast.LENGTH_SHORT).show()
        thread {
            try {
                val outDir = File(cacheDir, "apks").apply { mkdirs() }
                val outFile = File(outDir, fileName)

                URL(url).openStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
                runOnUiThread { installApk(outFile) }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Lỗi tải APK: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun installApk(apkFile: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
            Toast.makeText(this, "Bật quyền cài đặt cho DuyAnhStore rồi bấm lại", Toast.LENGTH_LONG).show()
            return
        }

        val apkUri: Uri = FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            apkFile
        )

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private class StoreAdapter(
        private val items: List<StoreApp>,
        private val getChannel: () -> String,
        private val onInstallClick: (StoreApp) -> Unit
    ) : RecyclerView.Adapter<StoreAdapter.VH>() {

        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val tvName: TextView = view.findViewById(R.id.tvAppName)
            val tvMeta: TextView = view.findViewById(R.id.tvAppMeta)
            val btnInstall: Button = view.findViewById(R.id.btnInstall)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val app = items[position]
            val ch = getChannel()
            val info = if (ch == "beta") (app.beta ?: app.stable) else (app.stable ?: app.beta)
            val tag = if (ch == "beta" && app.beta == null) "Stable (fallback)" else ch.uppercase()

            holder.tvName.text = app.name
            holder.tvMeta.text = "${app.category} • $tag • ${info?.version ?: "N/A"}"
            holder.btnInstall.setOnClickListener { onInstallClick(app) }
        }

        override fun getItemCount(): Int = items.size
    }
}
