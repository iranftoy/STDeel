package com.stdeel.core

import android.app.*
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.runtime.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.view.WindowCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.File

class AndroidHost(private val app: Application) : Platform {
    override val version = BuildConfig.VERSION_NAME
    override val cache by lazy { ImageFiles(File(app.getDir("flutter",Context.MODE_PRIVATE),"question_cache")) }
    override fun open() = AndroidDatabase(app)
    override fun preview(bytes: ByteArray) = previewPhoto(bytes)
    override fun legacy() = readOldSettings(app)
    override fun background(active: Boolean) {
        val intent = Intent(app,SolveService::class.java)
        if (active) app.startForegroundService(intent) else app.stopService(intent)
    }
}

class SolveService : Service() {
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channel = NotificationChannel("stdeel_solve","后台解题",NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val intent = Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(this,0,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        startForeground(1001,Notification.Builder(this,channel.id).setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle("思谛正在解题").setContentText("点按查看解题进度").setOngoing(true).setContentIntent(pending).build())
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
}

class Session(app: Application) : AndroidViewModel(app) {
    val workspace = Workspace(viewModelScope,AndroidHost(app))
    var editing by mutableStateOf<Photo?>(null)
    override fun onCleared() = workspace.close()

    fun readPhoto(uri: Uri, camera: File? = null) {
        viewModelScope.launch {
            try {
                editing = withContext(Dispatchers.IO) { loadPhoto(getApplication(),uri) }
            } catch (_: Exception) { workspace.message = "无法解码这张图片，请换一张重试" }
            finally { camera?.delete() }
        }
    }
}

class MainActivity : ComponentActivity() {
    private val session by viewModels<Session>()
    private val cameraFile by lazy { File(cacheDir,"capture/question.jpg").also { it.parentFile?.mkdirs() } }
    private fun cameraUri() = FileProvider.getUriForFile(this,"$packageName.capture",cameraFile)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val w = session.workspace
            val scope = rememberCoroutineScope()
            val light = session.editing==null && (w.theme=="light" || (w.theme=="system" && !isSystemInDarkTheme()))
            LaunchedEffect(light) {
                WindowCompat.getInsetsController(window,window.decorView).apply {
                    isAppearanceLightStatusBars=light
                    isAppearanceLightNavigationBars=light
                }
            }
            var backProgress by remember { mutableFloatStateOf(0f) }
            PredictiveBackHandler(enabled=w.stack.isNotEmpty() && session.editing==null) { events ->
                try {
                    events.collect { backProgress=it.progress }
                    w.back()
                } finally { backProgress=0f }
            }
            val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let { session.readPhoto(it) } }
            val camera = rememberLauncherForActivityResult(TakePicture()) { ok ->
                if (ok) session.readPhoto(cameraUri(),cameraFile) else cameraFile.delete()
            }
            val save = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
                if (uri!=null) w.export { text ->
                    checkNotNull(contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(text) }
                }
            }
            val load = rememberLauncherForActivityResult(OpenDocument()) { uri ->
                if (uri!=null) w.restore { checkNotNull(contentResolver.openInputStream(uri)).bufferedReader().use { it.readText() } }
            }
            val book=rememberLauncherForActivityResult(OpenDocument()) { uri ->
                if (uri!=null) w.importBook(androidBook(applicationContext,uri))
            }
            STDeel(w,Files(
                pick={ pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                camera={ try { camera.launch(cameraUri()) } catch (_: Exception) { w.message="无法打开系统相机" } },
                save={ save.launch("stdeel-backup.json") },
                book={ book.launch(arrayOf("application/pdf","application/vnd.openxmlformats-officedocument.wordprocessingml.document","text/plain","application/octet-stream")) },
                load={ load.launch(arrayOf("*/*")) },
                crop={ session.editing=it }
            ),backProgress)
            session.editing?.let { photo ->
                BackHandler { session.editing=null }
                Crop(photo,{ session.editing=null }) { bounds ->
                    scope.launch {
                        try {
                            w.photo=withContext(Dispatchers.Default) { cropPhoto(photo,bounds) }
                            w.ai=true
                            w.result=null
                            w.answer=""
                            session.editing=null
                        } catch (_: Exception) { w.message="裁切失败，请重试"; session.editing=null }
                    }
                }
            }
        }
    }
}
