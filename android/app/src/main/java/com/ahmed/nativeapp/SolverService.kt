package com.ahmed.nativeapp

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.Transaction
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.JavaNetCookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.HttpCookie
import java.net.URI

class SolverService : Service() {
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var wakeLock: PowerManager.WakeLock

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

    // ⭐ تم إضافة suspend
    private suspend fun solveTofas(itemId: String?) {
        val prefs = getSharedPreferences("app_prefs", 0)
        val id = prefs.getString("student_id", "2049226") ?: "2049226"
        val pass = prefs.getString("student_pass", "U!?3cNjF") ?: "U!?3cNjF"
        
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
            
            var solved = 0
            for (i in 0 until questions.length()) {
                val q = questions.getJSONObject(i)
                val qId = q.getString("id")
                val answers = q.getJSONArray("answers")
                var isSolved = false

                updateNotification("توفاس: جاري حل السؤال ${i+1} من ${questions.length()}...")
                updateFirebaseStatus("tofas", testId, i+1, questions.length())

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
                if (isSolved) solved++
            }
            client.newCall(Request.Builder().url("$BASE/api/attempts/$attemptId/submit").post("".toRequestBody(JSON)).build()).execute().close()
            showStaticNotification("🎉 تم حل اختبار توفاس", "النتيجة: $solved/${questions.length()}")
            updateStats(solved)
            
        } catch (e: Exception) { updateNotification("خطأ: ${e.message}") }
    }

    // ⭐ تم إضافة suspend
    private suspend fun solveQureo(itemId: String?) {
        val prefs = getSharedPreferences("app_prefs", 0)
        val id = prefs.getString("student_id", "") ?: ""
        val pass = prefs.getString("student_pass", "") ?: ""
        
        val cookieManager = java.net.CookieManager()
        val client = OkHttpClient.Builder().cookieJar(JavaNetCookieJar(cookieManager)).build()
        val JSON = "application/json; charset=utf-8".toMediaType()
        val BASE = "https://me-tp.qureo.education"
        val PORTAL = "https://me-portal.qureo.education"

        try {
            client.newCall(Request.Builder().url("$PORTAL/oauth2/password-login").post("""{"student_id":"$id","password":"$pass"}""".toRequestBody(JSON)).build()).execute().close()
            
            cookieManager.cookieStore.add(URI("https://me-tp.qureo.education"), HttpCookie("student_selected_content_id", "javascript_ar"))
            
            val chapNum = if (itemId != null) itemId.filter { it.isDigit() }.toIntOrNull() ?: 1 else 1
            val chapId = 90000 + chapNum

            var chapData = ""
            client.newCall(Request.Builder().url("$BASE/api/study/chapters/$chapId").build()).execute().use { res -> chapData = res.body?.string() ?: "" }
            val lectures = JSONObject(chapData).optJSONArray("lectures") ?: return

            for (i in 0 until lectures.length()) {
                val lecId = lectures.getJSONObject(i).getString("id")
                client.newCall(Request.Builder().url("$BASE/api/study/students/lectures/$lecId").put("".toRequestBody(JSON)).build()).execute().close()
                delay(50)
                client.newCall(Request.Builder().url("$BASE/api/study/students/lectures/$lecId/complete").put("".toRequestBody(JSON)).build()).execute().close()
                delay(50)
            }

            var questionsJson = ""
            client.newCall(Request.Builder().url("$BASE/api/study/chapters/$chapId/test").build()).execute().use { res -> questionsJson = res.body?.string() ?: "" }
            val questionsArr = org.json.JSONArray(questionsJson)
            val questions = mutableListOf<JSONObject>()
            for (i in 0 until questionsArr.length()) {
                val item = questionsArr.getJSONObject(i)
                if (item.has("question")) questions.add(item)
            }

            client.newCall(Request.Builder().url("$BASE/api/study/students/chapters/$chapId/test").delete().build()).execute().close()
            client.newCall(Request.Builder().url("$BASE/api/study/students/chapters/$chapId/test").put("".toRequestBody(JSON)).build()).execute().close()
            delay(100)

            for (i in 0 until questions.size) {
                val item = questions[i]
                val qId = item.getJSONObject("question").getString("id")
                val qType = item.getJSONObject("question").getString("type")
                val choices = item.optJSONArray("choices")
                
                if (qType == "choice" && choices != null && choices.length() > 0) {
                    val dummyId = choices.getJSONObject(0).getString("id")
                    client.newCall(Request.Builder().url("$BASE/api/study/students/test-questions/$qId/answer/choice").put("""{"choice_id":$dummyId}""".toRequestBody(JSON)).build()).execute().close()
                } else {
                    client.newCall(Request.Builder().url("$BASE/api/study/students/test-questions/$qId/answer/description").put("""{"answer_code":"let _x=0;"}""".toRequestBody(JSON)).build()).execute().close()
                }
                delay(50)
            }
            delay(150)

            var resultJson = ""
            client.newCall(Request.Builder().url("$BASE/api/study/students/chapters/$chapId/test/result").build()).execute().use { res -> resultJson = res.body?.string() ?: "" }
            
            val answersMap = mutableMapOf<String, String>()
            val resultObj = JSONObject(resultJson).optJSONObject("result") ?: JSONObject(resultJson)
            
            val choiceResults = resultObj.optJSONArray("choice_results")
            if (choiceResults != null) {
                for (i in 0 until choiceResults.length()) {
                    val cr = choiceResults.getJSONObject(i)
                    val qId = cr.optString("question_id")
                    val choices = cr.optJSONArray("choices")
                    if (choices != null) {
                        for (j in 0 until choices.length()) {
                            if (choices.getJSONObject(j).optBoolean("correct")) {
                                answersMap[qId] = choices.getJSONObject(j).getJSONObject("choice").getString("id")
                            }
                        }
                    }
                }
            }
            
            val descResults = resultObj.optJSONArray("description_results")
            if (descResults != null) {
                for (i in 0 until descResults.length()) {
                    val dr = descResults.getJSONObject(i)
                    answersMap[dr.optString("question_id")] = dr.optString("model_answer")
                }
            }

            client.newCall(Request.Builder().url("$BASE/api/study/students/chapters/$chapId/test").delete().build()).execute().close()
            client.newCall(Request.Builder().url("$BASE/api/study/students/chapters/$chapId/test").put("".toRequestBody(JSON)).build()).execute().close()
            delay(100)

            var solved = 0
            for (i in 0 until questions.size) {
                val item = questions[i]
                val qId = item.getJSONObject("question").getString("id")
                val qType = item.getJSONObject("question").getString("type")
                
                updateNotification("كيريو: جاري حل السؤال ${i+1} من ${questions.size}...")
                updateFirebaseStatus("qureo", chapId.toString(), i+1, questions.size)

                if (answersMap.containsKey(qId)) {
                    if (qType == "choice") {
                        client.newCall(Request.Builder().url("$BASE/api/study/students/test-questions/$qId/answer/choice").put("""{"choice_id":${answersMap[qId]}}""".toRequestBody(JSON)).build()).execute().close()
                    } else {
                        client.newCall(Request.Builder().url("$BASE/api/study/students/test-questions/$qId/answer/description").put("""{"answer_code":"${answersMap[qId]}"}""".toRequestBody(JSON)).build()).execute().close()
                    }
                    solved++
                }
                delay(50)
            }
            
            showStaticNotification("🎉 تم حل مرحلة كيريو", "النتيجة: $solved/${questions.size}")
            updateStats(solved)

        } catch (e: Exception) { updateNotification("خطأ: ${e.message}") }
    }

    private fun updateNotification(text: String) {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(1, buildNotification(text))
    }

    private fun showStaticNotification(title: String, text: String) {
        val builder = NotificationCompat.Builder(this, "solver_channel").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle(title).setContentText(text).setAutoCancel(true)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify((System.currentTimeMillis() % 10000).toInt(), builder.build())
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, "solver_channel").setContentTitle("Ahmed Solver").setContentText(text).setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true).build()
    }

    private fun updateFirebaseStatus(platform: String, itemId: String, currentQ: Int, totalQ: Int) {
        val deviceId = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ANDROID_ID)
        val db = FirebaseDatabase.getInstance().getReference("live_users").child(deviceId)
        db.setValue(mapOf(
            "platform" to platform,
            "item_id" to itemId,
            "current_question" to currentQ,
            "total_questions" to totalQ,
            "last_active" to System.currentTimeMillis()
        ))
    }

    private fun updateStats(solvedCount: Int) {
        val statsRef = FirebaseDatabase.getInstance().getReference("stats/solved_stages")
        statsRef.runTransaction(object : Transaction.Handler {
            override fun doTransaction(mutableData: MutableData): Transaction.Result {
                val current = mutableData.getValue(Int::class.java) ?: 0
                mutableData.value = current + solvedCount
                return Transaction.success(mutableData)
            }
            override fun onComplete(error: com.google.firebase.database.DatabaseError?, committed: Boolean, snapshot: com.google.firebase.database.DataSnapshot?) {}
        })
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
