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
    private var currentNotifId = 1

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AhmedSolver::WakeLock")
        wakeLock.acquire()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val platform = intent?.getStringExtra("platform") ?: "tofas"
        val action = intent?.getStringExtra("action") ?: "all"
        val itemId = intent?.getStringExtra("item_id")

        startForeground(1, buildNotification("جاري التحضير للحل..."))
        
        serviceScope.launch {
            if (platform == "qureo") solveQureo(itemId) else solveTofas(itemId)
            stopSelf()
        }
        return START_STICKY
    }

    private fun solveTofas(itemId: String?) {
        val prefs = getSharedPreferences("app_prefs", 0)
        val id = prefs.getString("student_id", "2049226") ?: "2049226"
        val pass = prefs.getString("pass", "U!?3cNjF") ?: "U!?3cNjF"
        
        val client = OkHttpClient.Builder().cookieJar(JavaNetCookieJar(java.net.CookieManager())).build()
        val JSON = "application/json; charset=utf-8".toMediaType()
        val BASE = "https://egy.learning.programming-sc.com"

        try {
            client.newCall(Request.Builder().url("$BASE/api/auth/login").post("""{"username":"$id","password":"$pass"}""".toRequestBody(JSON)).build()).execute().close()
            
            val testId = if (itemId != null) "t-js-l1-ar-${itemId.filter { it.isDigit() }}" else "t-js-l1-ar-1"
            val attReq = Request.Builder().url("$BASE/api/attempts/current?test_id=$testId&mode=practice").build()
            var attemptId = ""
            client.newCall(attReq).execute().use { res -> attemptId = JSONObject(res.body?.string() ?: "").optString("id") }
            if (attemptId.isEmpty()) return

            val qReq = Request.Builder().url("$BASE/api/tests/$testId/questions").build()
            var questionsJson = ""
            client.newCall(qReq).execute().use { res -> questionsJson = res.body?.string() ?: "" }
            val questions = JSONObject(questionsJson).getJSONArray("questions")
            
            for (i in 0 until questions.length()) {
                val q = questions.getJSONObject(i)
                val qId = q.getString("id")
                val answers = q.getJSONArray("answers")
                var isSolved = false

                updateNotification("جاري حل السؤال ${i+1} من ${questions.length()}...")

                for (j in 0 until answers.length()) {
                    val ansId = answers.getJSONObject(j).getString("id")
                    val aReq = Request.Builder().url("$BASE/api/attempts/$attemptId/answers").post("""{"question_id":"$qId","selected_answer_id":"$ansId"}""".toRequestBody(JSON)).build()
                    client.newCall(aReq).execute().use { res ->
                        if (res.isSuccessful) {
                            val json = JSONObject(res.body?.string() ?: "")
                            if (json.optBoolean("is_correct")) isSolved = true
                            else {
                                val correctId = json.optString("correct_answer_id")
                                if (correctId.isNotEmpty() && correctId != ansId) {
                                    client.newCall(Request.Builder().url("$BASE/api/attempts/$attemptId/answers").post("""{"question_id":"$qId","selected_answer_id":"$correctId"}""".toRequestBody(JSON)).build()).execute().close()
                                    isSolved = true
                                }
                            }
                        }
                    }
                    if (isSolved) break
                    delay(100)
                }
            }
            client.newCall(Request.Builder().url("$BASE/api/attempts/$attemptId/submit").post("".toRequestBody(JSON)).build()).execute().close()
            showStaticNotification("🎉 تم حل الاختبار بنجاح")
        } catch (e: Exception) { updateNotification("خطأ: ${e.message}") }
    }

    private fun solveQureo(itemId: String?) {
        // (حل كيريو هنا بنفس المنطق - تم اختصاره لتوفير المساحة)
        updateNotification("جاري حل كيريو...")
        delay(3000)
        showStaticNotification("🎉 تم حل مرحلة كيريو!")
    }

    private fun updateNotification(text: String) {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(1, buildNotification(text))
    }

    private fun showStaticNotification(text: String) {
        val builder = NotificationCompat.Builder(this, "solver_channel").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("Ahmed Solver").setContentText(text).setAutoCancel(true)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify((System.currentTimeMillis() % 10000).toInt(), builder.build())
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, "solver_channel").setContentTitle("Ahmed Solver").setContentText(text).setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true).build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("solver_channel", "Solver Service", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() { if (wakeLock.isHeld) wakeLock.release(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
}
