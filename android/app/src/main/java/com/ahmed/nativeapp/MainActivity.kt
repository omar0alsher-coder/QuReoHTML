package com.ahmed.nativeapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                AppScreen()
            }
        }
    }
}

data class TestCard(
    val id: String,
    val name: String,
    val score: Int = 0,
    val total: Int = 20,
    val status: String = "RETRY",
    val isSolving: Boolean = false
)

@Composable
fun AppScreen() {
    val darkBg = Color(0xFF0F172A)
    val cardBg = Color(0xFF1E293B)
    val cyan = Color(0xFF00F2FE)
    
    var isLoggedIn by remember { mutableStateOf(false) }
    var logs by remember { mutableStateOf(listOf<String>()) }
    val tests = remember { mutableStateListOf(
        TestCard("t-js-l1-ar-1", "اختبار 1"),
        TestCard("t-js-l1-ar-2", "اختبار 2"),
        TestCard("t-js-l1-ar-3", "اختبار 3"),
        TestCard("t-js-l1-ar-4", "اختبار 4"),
        TestCard("t-js-l1-ar-5", "اختبار 5")
    ) }

    val solver = remember { Solver { msg ->
        logs = logs + msg
    } }

    Column(modifier = Modifier.fillMaxSize().background(darkBg).padding(16.dp)) {
        if (!isLoggedIn) {
            LoginScreen(cyan) { isLoggedIn = true }
        } else {
            Text("لوحة التحكم", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(16.dp))
            
            LazyVerticalGrid(columns = GridCells.Fixed(2), modifier = Modifier.weight(1f), contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tests) { test ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .clickable(enabled = !test.isSolving) {
                                CoroutineScope(Dispatchers.IO).launch {
                                    val index = tests.indexOfFirst { it.id == test.id }
                                    tests[index] = test.copy(isSolving = true)
                                    
                                    val result = solver.solveTofas(test.id) { score ->
                                        // تحديث لحظي للسؤال
                                        tests[index] = tests[index].copy(score = score)
                                    }
                                    
                                    tests[index] = tests[index].copy(
                                        score = result,
                                        status = if (result >= 12) "PASSED" else "CLEAR",
                                        isSolving = false
                                    )
                                }
                            },
                        colors = CardDefaults.cardColors(containerColor = cardBg),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text(test.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("${test.score} / ${test.total}", color = cyan, fontSize = 16.sp)
                            if (test.isSolving) {
                                CircularProgressIndicator(color = cyan, modifier = Modifier.size(24.dp))
                            } else {
                                Text(test.status, color = Color.Gray, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
            
            // Logs
            Box(modifier = Modifier.fillMaxWidth().height(200.dp).background(Color.Black, RoundedCornerShape(8.dp)).padding(8.dp)) {
                LazyColumn {
                    items(logs) { log ->
                        Text(log, color = Color.Green, fontSize = 10.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

@Composable
fun LoginScreen(cyan: Color, onLogin: () -> Unit) {
    var id by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    
    Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("تسجيل الدخول", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedTextField(value = id, onValueChange = { id = it }, label = { Text("ID") })
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Password") })
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onLogin) {
            Text("دخول")
        }
    }
}

class Solver(private val onLog: (String) -> Unit) {
    private val client = OkHttpClient.Builder()
        .cookieJar(JavaNetCookieJar(java.net.CookieManager()))
        .build()
    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val BASE = "https://egy.learning.programming-sc.com"

    suspend fun solveTofas(testId: String, onProgress: (Int) -> Unit): Int {
        // Login
        val loginReq = Request.Builder().url("$BASE/api/auth/login").post("""{"username":"2049226","password":"U!?3cNjF"}""".toRequestBody(JSON)).build()
        client.newCall(loginReq).execute().close()
        onLog("✅ تم تسجيل الدخول")

        // Get attempt
        val attReq = Request.Builder().url("$BASE/api/attempts/current?test_id=$testId&mode=practice").build()
        var attemptId = ""
        client.newCall(attReq).execute().use { res ->
            attemptId = JSONObject(res.body?.string() ?: "").optString("id")
        }
        if (attemptId.isEmpty()) return 0

        // Questions
        val qReq = Request.Builder().url("$BASE/api/tests/$testId/questions").build()
        var questionsJson = ""
        client.newCall(qReq).execute().use { res ->
            questionsJson = res.body?.string() ?: ""
        }
        
        val questions = JSONObject(questionsJson).getJSONArray("questions")
        var solved = 0

        for (i in 0 until questions.length()) {
            val q = questions.getJSONObject(i)
            val qId = q.getString("id")
            val answers = q.getJSONArray("answers")
            var isSolved = false

            for (j in 0 until answers.length()) {
                val ansId = answers.getJSONObject(j).getString("id")
                val body = """{"question_id":"$qId","selected_answer_id":"$ansId"}""".toRequestBody(JSON)
                val aReq = Request.Builder().url("$BASE/api/attempts/$attemptId/answers").post(body).build()
                
                client.newCall(aReq).execute().use { res ->
                    if (res.isSuccessful) {
                        val json = JSONObject(res.body?.string() ?: "")
                        if (json.optBoolean("is_correct")) {
                            isSolved = true
                        } else {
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
            onProgress(solved) // تحديث لحظي
            delay(50)
        }
        
        // Submit
        val sReq = Request.Builder().url("$BASE/api/attempts/$attemptId/submit").post("".toRequestBody(JSON)).build()
        client.newCall(sReq).execute().close()
        onLog("🎉 النتيجة: $solved/20")
        
        return solved
    }
}
