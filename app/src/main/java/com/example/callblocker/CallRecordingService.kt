package com.example.callblocker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CallRecordingService : Service() {

    private var mediaRecorder: MediaRecorder? = null
    private var isRecording = false
    private var currentOutputFile: File? = null
    private lateinit var telephonyManager: TelephonyManager
    private var lastIncomingNumber: String? = null

    @Suppress("DEPRECATION")
    private val legacyListener = object : PhoneStateListener() {
        @Deprecated("Deprecated in Java")
        override fun onCallStateChanged(state: Int, phoneNumber: String?) {
            if (!phoneNumber.isNullOrBlank()) {
                lastIncomingNumber = phoneNumber
            }
            handleCallState(state)
        }
    }

    private var modernCallback: Any? = null

    override fun onCreate() {
        super.onCreate()
        AppLogger.init(this)
        telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!RulesManager.isRecordingEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, createNotification())
        registerCallListener()
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterCallListener()
        stopRecording()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerCallListener() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                registerModernCallback()
            } else {
                @Suppress("DEPRECATION")
                telephonyManager.listen(legacyListener, PhoneStateListener.LISTEN_CALL_STATE)
            }
        } catch (e: Exception) {
            AppLogger.e("Recorder", "Listener register error", e)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun registerModernCallback() {
        val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                handleCallState(state)
            }
        }
        modernCallback = cb
        telephonyManager.registerTelephonyCallback(mainExecutor, cb)
    }

    private fun unregisterCallListener() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (modernCallback as? TelephonyCallback)?.let {
                    telephonyManager.unregisterTelephonyCallback(it)
                }
            } else {
                @Suppress("DEPRECATION")
                telephonyManager.listen(legacyListener, PhoneStateListener.LISTEN_NONE)
            }
        } catch (_: Exception) {
        }
    }

    private fun handleCallState(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                if (RulesManager.isRecordingEnabled(this)) {
                    startRecording(lastIncomingNumber)
                } else {
                    stopRecording()
                }
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                stopRecording()
                lastIncomingNumber = null
            }
        }
    }

    private fun startRecording(phoneNumber: String?) {
        if (isRecording) return

        val dir = getRecordingsDir(this)
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val number = phoneNumber?.replace(Regex("[^0-9+]"), "")?.ifEmpty { "unknown" } ?: "unknown"
        val file = File(dir, "call_${number}_$timestamp.m4a")
        currentOutputFile = file

        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(this)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        try {
            recorder.apply {
                try {
                    setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                } catch (_: Exception) {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                }
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1)
                setAudioSamplingRate(16000)
                setAudioEncodingBitRate(24000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            mediaRecorder = recorder
            isRecording = true
            AppLogger.d("Recorder", "Recording started: ${file.name}")
        } catch (e: Exception) {
            AppLogger.e("Recorder", "Failed to start recording", e)
            try { recorder.release() } catch (_: Exception) {}
            if (file.exists()) file.delete()
            currentOutputFile = null
            isRecording = false
        }
    }

    private fun stopRecording() {
        if (!isRecording) return
        var stopFailed = false
        try {
            mediaRecorder?.apply {
                stop()
                release()
            }
        } catch (e: Exception) {
            AppLogger.e("Recorder", "Failed to stop recording", e)
            stopFailed = true
            try { mediaRecorder?.release() } catch (_: Exception) {}
        } finally {
            mediaRecorder = null
            isRecording = false
            val outFile = currentOutputFile
            currentOutputFile = null
            if (stopFailed && outFile != null && outFile.exists() && outFile.length() == 0L) {
                outFile.delete()
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Запись звонков", NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("CallBlocker")
            .setContentText("Служба записи разговоров активна")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "call_recording"
        private const val NOTIFICATION_ID = 1001

        fun getRecordingsDir(context: Context): File =
            File(context.getExternalFilesDir(null), "Recordings").apply { mkdirs() }

        fun start(context: Context) {
            val intent = Intent(context, CallRecordingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CallRecordingService::class.java))
        }
    }
}
