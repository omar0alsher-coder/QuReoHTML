package com.ahmed.nativeapp

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class SolverService : Service() {
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var wakeLock: PowerManager.WakeLock
    private val database = FirebaseDatabase.getInstance()
    private var currentNotifId = 1

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AhmedSolver::WakeLock")
        wakeLock.acquire()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val testId = intent?.getStringExtra("test_id") ?: return START_NOT_STICKY
        
        startForeground(1, buildNotification("جاري التحضير للحل..."))
        
        serviceScope.launch {
            solveTofas(testId)
            stopSelf()
        }

        return START_STICKY
    }

    private fun solveTofas(testId: String) {
        val client = OkHttpClient.Builder().cookieJar(JavaNetCookieJar(java.net.CookieManager())).build()
        val JSON = "application/json; charset=utf-8".toMediaType()
        val BASE = "https://egy.learning.programming-sc.com"

        try {
            // Login
            val loginReq = Request.Builder().url("$BASE/api/auth/login").post("""{"username":"2049226","password":"U!?3cNjF"}""".toRequestBody(JSON)).build()
            client.newCall(loginReq).execute().close()

            // Attempt
            val attReq = Request.Builder().url("$BASE/api/attempts/current?test_id=$testId&mode=practice").build()
            var attemptId = ""
            client.newCall(attReq).execute().use { res ->
                attemptId = JSONObject(res.body?.string() ?: "").optString("id")
            }
            if (attemptId.isEmpty()) { updateNotification("فشل جلب المحاولة"); return }

            // Questions
            val qReq = Request.Builder().url("$BASE/api/tests/$testId/questions").build()
            var questionsJson = ""
            client.newCall(qReq).execute().use { res -> questionsJson = res.body?.string() ?: "" }
            val questions = JSONObject(questionsJson).getJSONArray("questions")
            
            var solved = 0

            for (i in 0 until questions.length()) {
                val q = questions.getJSONObject(i)
                val qId = q.getString("id")
                val answers = q.getJSONArray("answers")
                var isSolved = false

                // تحديث الإشعار والإحصائيات
                updateNotification("جاري حل السؤال ${i+1} من ${questions.length()}...")
                updateFirebaseStatus(testId, i+1, questions.length())

                for (j in 0 until answers.length()) {
                    val ansId = answers.getJSONObject(j).getString("id")
                    val body = """{"question_id":"$qId","selected_answer_id":"$ansId"}""".toRequestBody(JSON)
                    val aReq = Request.Builder().url("$BASE/api/attempts/$attemptId/answers").post(body).build()
                    
                    client.newCall(aReq).execute().use { res ->
                        if (res.isSuccessful) {
                            val json = JSONObject(res.body?.string() ?: "")
                            if (json.optBoolean("is_correct")) isSolved = true
                            else {
                                val correctId = json.optString("correct_answer_id")
                                if (correctId.isNotEmpty() && correctId != ansId) {
                                    val cBody = """{"question_id":"$qId","selected_answer_id":"$correctId"}""".toRequestBody(JSON)
                                    val cReq = Request.Builder().url("$BASE/api/attempts/$attemptId/answers").post(cBody).build()
                                    client.newCall(cReq).execute().close()
                                    isSolved = true
                                }
                            }
                        }
                    }
                    if (isSolved) break
                    delay(100)
                }
                if (isSolved) solved++
            }
            
            // Submit
            val sReq = Request.Builder().url("$BASE/api/attempts/$attemptId/submit").post("".toRequestBody(JSON)).build()
            client.newCall(sReq).execute().close()
            
            // إشعار ثابت بالنتيجة
            showStaticNotification("🎉 تم حل الاختبار بنجاح", "النتيجة: $solved/${questions.length()}")
            updateFirebaseStatus(testId, -1, questions.length()) // -1 يعني خلص

        } catch (e: Exception) {
            updateNotification("خطأ: ${e.message}")
        }
    }

    private fun updateNotification(text: String) {
        val notification = buildNotification(text)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(1, notification)
    }

    private fun showStaticNotification(title: String, text: String) {
        val builder = NotificationCompat.Builder(this, "solver_channel")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
        
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify((System.currentTimeMillis() % 10000).toInt(), builder.build())
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, "solver_channel")
            .setContentTitle("Ahmed Solver")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .build()
    }

    private fun updateFirebaseStatus(testId: String, questionNum: Int, total: Int) {
        val deviceId = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ANDROID_ID)
        val statusRef = database.getReference("live_users").child(deviceId)
        
        val data = mapOf(
            "platform" to "tofas",
            "test_id" to testId,
            "current_question" to questionNum,
            "total_questions" to total,
            "last_active" to System.currentTimeMillis()
        )
        statusRef.setValue(data)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("solver_channel", "Solver Service", NotificationManager.IMPORTANCE_LOW)
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
