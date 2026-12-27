package com.tyranor.runtime.wolf

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.TextView
import org.json.JSONObject
import java.io.File

class LaunchActivity : Activity() {
    private var game: GameView? = null
    private var requested = false
    private var failed = false

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.windowInsetsController?.apply {
            hide(WindowInsets.Type.systemBars())
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onResume() {
        super.onResume()
        if (failed) return
        game?.let { it.resumeGame(); return }
        try {
            val extra = "com.tyranor.runtime.extra."
            val folder = intent.getStringExtra(extra + "FOLDER_PATH")
            val protocol = intent.getIntExtra(extra + "PROTOCOL_VERSION", 1)
            require(protocol == 1 && !folder.isNullOrBlank() && File(folder).isAbsolute) {
                "请从 Tyranor Next 的游戏库启动 WOLF 游戏"
            }
            if (!Environment.isExternalStorageManager()) {
                check(!requested) { "需要所有文件访问权限才能读取游戏目录" }
                requested = true
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + packageName)))
                return
            }
            val root = File(folder).canonicalFile
            val data = File(root, "Data")
            val archive = File(root, "Data.wolf")
            val looseData = data.isDirectory && data.canonicalFile == data &&
                File(data, "BasicData/Game.dat").isFile && File(data, "MapData").isDirectory
            require(looseData || archive.isFile) {
                "未找到可读的 WOLF 游戏数据或 Data.wolf 封包"
            }
            val settings = intent.getStringExtra(extra + "SETTINGS")?.takeIf { it.length <= 49152 }
                ?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?.takeIf { it.opt("version") == 1 }?.optJSONObject("values")
            val quest = BuildConfig.DEBUG && settings?.opt("quest") == true
            val audio = settings?.opt("sound") as? Boolean ?: true
            if (BuildConfig.DEBUG) Log.i("WolfRuntime", "Launch protocol=$protocol folder=${root.name} quest=$quest sound=$audio")
            val replay = if (BuildConfig.DEBUG && !quest) {
                intent.getStringExtra("wolf.debug.TAS")?.let { encoded ->
                    require(encoded.length <= 48000)
                    DebugReplay(String(android.util.Base64.decode(encoded, android.util.Base64.URL_SAFE),
                        Charsets.UTF_8))
                }
            } else null
            val view = GameView(this, root, quest, audio, replay)
            game = view
            setContentView(view)
            view.resumeGame()
        } catch (e: Exception) {
            showError(e)
        }
    }

    fun showError(error: Exception) {
        failed = true
        Log.e("WolfRuntime", "Game load failed", error)
        game?.pauseGame()
        setContentView(TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 19f
            text = "WOLF RPG\n\n${error.message}\n\n点按返回游戏库"
            setOnClickListener { finish() }
        })
    }

    override fun onPause() {
        game?.pauseGame()
        super.onPause()
    }

    override fun onDestroy() {
        game?.release()
        game = null
        super.onDestroy()
    }
}
