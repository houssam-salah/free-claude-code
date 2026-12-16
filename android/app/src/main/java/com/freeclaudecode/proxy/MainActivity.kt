package com.freeclaudecode.proxy

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

/** Single screen: start/stop the proxy, edit its .env, see the client command and the log. */
class MainActivity : Activity() {
    private lateinit var envConfig: EnvConfig
    private lateinit var status: TextView
    private lateinit var toggle: Button
    private lateinit var clientCommand: TextView
    private lateinit var envEditor: EditText
    private lateinit var log: TextView

    private val statusListener: (ProxyStatus) -> Unit = ::render

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applySystemBarInsets(findViewById(R.id.root))

        envConfig = EnvConfig(this)
        status = findViewById(R.id.status)
        toggle = findViewById(R.id.toggle)
        clientCommand = findViewById(R.id.client_command)
        envEditor = findViewById(R.id.env_editor)
        log = findViewById(R.id.log)

        envEditor.setText(envConfig.read())
        refreshClientCommand()

        toggle.setOnClickListener { onToggle() }
        findViewById<Button>(R.id.copy_command).setOnClickListener { copyClientCommand() }
        findViewById<Button>(R.id.save_config).setOnClickListener { saveConfig() }
        findViewById<Button>(R.id.reset_config).setOnClickListener { confirmReset() }
        findViewById<Button>(R.id.refresh_log).setOnClickListener { refreshLog() }

        requestNotificationPermission()
    }

    override fun onStart() {
        super.onStart()
        ProxyState.observe(statusListener)
        refreshLog()
    }

    override fun onStop() {
        ProxyState.remove(statusListener)
        super.onStop()
    }

    private fun render(state: ProxyStatus) {
        status.text = when (state) {
            ProxyStatus.Stopped -> getString(R.string.status_stopped)
            ProxyStatus.Starting -> getString(R.string.status_starting)
            is ProxyStatus.Running -> getString(R.string.status_running, state.address)
            ProxyStatus.Stopping -> getString(R.string.status_stopping)
            is ProxyStatus.Failed -> getString(R.string.status_failed, state.message)
        }
        val active = state is ProxyStatus.Starting || state is ProxyStatus.Running
        toggle.text = getString(if (active) R.string.action_stop else R.string.action_start)
        toggle.isEnabled = state !is ProxyStatus.Stopping
        if (state is ProxyStatus.Running || state is ProxyStatus.Failed) refreshLog()
    }

    private fun onToggle() {
        when (ProxyState.status) {
            ProxyStatus.Starting, is ProxyStatus.Running -> ProxyService.stop(this)
            ProxyStatus.Stopping -> Unit
            ProxyStatus.Stopped, is ProxyStatus.Failed -> {
                persistEditor()
                ProxyService.start(this)
            }
        }
    }

    private fun saveConfig() {
        persistEditor()
        val running = ProxyState.status.let { it is ProxyStatus.Running || it is ProxyStatus.Starting }
        val message = if (running) R.string.config_saved_restart else R.string.config_saved
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun persistEditor() {
        envConfig.write(envEditor.text.toString())
        refreshClientCommand()
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setMessage(R.string.config_reset_confirm)
            .setPositiveButton(R.string.action_reset) { _, _ ->
                envEditor.setText(envConfig.reset())
                refreshClientCommand()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun refreshClientCommand() {
        val url = envConfig.listenAddress().localUrl
        val token = EnvConfig.parse(envConfig.read())["ANTHROPIC_AUTH_TOKEN"].orEmpty()
        val tokenValue = token.ifEmpty { "freecc" }
        clientCommand.text = "ANTHROPIC_BASE_URL=\"$url\" ANTHROPIC_AUTH_TOKEN=\"$tokenValue\" claude"
    }

    private fun copyClientCommand() {
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("command", clientCommand.text))
        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
    }

    private fun refreshLog() {
        val file = File(filesDir, LOG_FILE)
        val lines = if (file.isFile) tail(file, LOG_TAIL_BYTES) else emptyList()
        log.text = if (lines.isEmpty()) {
            getString(R.string.log_empty)
        } else {
            lines.takeLast(LOG_TAIL_LINES).joinToString("\n", transform = ::formatLogLine)
        }
    }

    /** Render one JSON log line as `HH:MM:SS LEVEL message`; pass other text through. */
    private fun formatLogLine(line: String): String = try {
        val json = JSONObject(line)
        val time = json.optString("time").substringAfter(' ').take(8)
        "$time ${json.optString("level")} ${json.optString("message")}"
    } catch (_: JSONException) {
        line
    }

    private fun tail(file: File, maxBytes: Long): List<String> =
        RandomAccessFile(file, "r").use { raf ->
            val start = (raf.length() - maxBytes).coerceAtLeast(0)
            raf.seek(start)
            val bytes = ByteArray((raf.length() - start).toInt())
            raf.readFully(bytes)
            val text = String(bytes, Charsets.UTF_8)
            val lines = text.lines().filter { it.isNotBlank() }
            // Drop a partial first line when reading from the middle of the file.
            if (start > 0) lines.drop(1) else lines
        }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
    }

    /** targetSdk 35+ draws edge-to-edge: keep content clear of the status and nav bars. */
    private fun applySystemBarInsets(view: View) {
        val base = view.paddingTop
        view.setOnApplyWindowInsetsListener { v, insets ->
            val (top, bottom) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                bars.top to bars.bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetTop to insets.systemWindowInsetBottom
            }
            v.setPadding(v.paddingLeft, base + top, v.paddingRight, base + bottom)
            insets
        }
    }

    companion object {
        private const val LOG_FILE = "server.log"
        private const val LOG_TAIL_BYTES = 64L * 1024
        private const val LOG_TAIL_LINES = 200
    }
}
