package com.ahmed.nativeapp

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import com.google.android.gms.ads.*
import com.google.android.gms.ads.appopen.AppOpenAd
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.firebase.database.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.JavaNetCookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpCookie
import java.net.URI

val BgDark = Color(0xFF02050A)
val NeonBlue = Color(0xFF00E5FF)
val NeonGreen = Color(0xFF00FF88)
val NeonPurple = Color(0xFFB026FF)
val NeonPink = Color(0xFFFF0088)

class MainActivity : ComponentActivity() {
    var interstitialAd: InterstitialAd? = null
    var rewardedAd: RewardedAd? = null
    var appOpenAd: AppOpenAd? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false) // إزالة الخط الأسود
        
        MobileAds.initialize(this) { loadAds() }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }
        setContent { MaterialTheme { AppNavigation(this) } }
    }

    fun loadAds() {
        AppOpenAd.load(this, "ca-app-pub-4776915813805093/3524189218", AdRequest.Builder().build(), object : AppOpenAd.AppOpenAdLoadCallback() {
            override fun onAdLoaded(ad: AppOpenAd) { appOpenAd = ad; appOpenAd?.show(this@MainActivity) }
            override fun onAdFailedToLoad(error: LoadAdError) { appOpenAd = null }
        })
        InterstitialAd.load(this, "ca-app-pub-4776915813805093/2257987818", AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
            override fun onAdLoaded(ad: InterstitialAd) { interstitialAd = ad }
            override fun onAdFailedToLoad(error: LoadAdError) { interstitialAd = null }
        })
        RewardedAd.load(this, "ca-app-pub-4776915813805093/9806847330", AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
            override fun onAdLoaded(ad: RewardedAd) { rewardedAd = ad }
            override fun onAdFailedToLoad(error: LoadAdError) { rewardedAd = null }
        })
    }
}

@Composable
fun AppNavigation(activity: MainActivity) {
    var currentScreen by remember { mutableStateOf("login") }
    var platform by remember { mutableStateOf("") }
    var isStopped by remember { mutableStateOf(false) }
    val prefs = activity.getSharedPreferences("app_prefs", 0)
    val context = LocalContext.current

    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateUrl by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val db = FirebaseDatabase.getInstance().reference
        db.child("app_status").addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) { isStopped = snapshot.value == "stopped" }
            override fun onCancelled(error: DatabaseError) {}
        })
        db.child("app_config/update").get().addOnSuccessListener { snapshot ->
            val remoteVersionStr = snapshot.child("version").getValue(String::class.java) ?: "1.0"
            val remoteUrl = snapshot.child("url").getValue(String::class.java) ?: ""
            val localVersionStr = try { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0" } catch (e: Exception) { "1.0" }
            fun vToD(v: String): Double = try { val p = v.split("."); (p.getOrNull(0)?.toDoubleOrNull() ?: 0.0) + ((p.getOrNull(1)?.toDoubleOrNull() ?: 0.0) / 100.0) } catch (e: Exception) { 0.0 }
            if (remoteUrl.isNotEmpty() && vToD(remoteVersionStr) > vToD(localVersionStr)) { updateUrl = remoteUrl; showUpdateDialog = true }
        }
    }

    if (isStopped) {
        Box(Modifier.fillMaxSize().background(BgDark), contentAlignment = Alignment.Center) {
            Text("التطبيق متوقف مؤقتاً", color = Color.Red, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        return
    }

    Box(Modifier.fillMaxSize().background(BgDark).windowInsetsPadding(WindowInsets.safeDrawing)) {
        when (currentScreen) {
            "login" -> LoginScreen(prefs) { currentScreen = "platform" }
            "platform" -> PlatformScreen { selectedPlatform -> platform = selectedPlatform; currentScreen = "dashboard" }
            "dashboard" -> DashboardScreen(activity, platform, onLogout = { prefs.edit().clear().apply(); currentScreen = "login" })
        }
    }

    if (showUpdateDialog) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("تحديث مطلوب!", fontWeight = FontWeight.Bold, color = NeonBlue) },
            text = { Text("هناك نسخة جديدة. يرجى التحديث.", color = Color.White) },
            confirmButton = {
                Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(updateUrl))) }, colors = ButtonDefaults.buttonColors(containerColor = NeonBlue)) { Text("تحميل", color = Color.Black) }
            },
            containerColor = Color(0xFF121A2B)
        )
    }
}

@Composable
fun LoginScreen(prefs: android.content.SharedPreferences, onLoginSuccess: () -> Unit) {
    var id by remember { mutableStateOf(prefs.getString("student_id", "") ?: "") }
    var pass by remember { mutableStateOf(prefs.getString("student_pass", "") ?: "") }
    var isLoading by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.School, null, tint = NeonBlue, modifier = Modifier.size(80.dp))
        Spacer(Modifier.height(16.dp))
        Text("حل منصة كيريو", color = NeonBlue, fontSize = 32.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(32.dp))
        
        OutlinedTextField(value = id, onValueChange = { id = it }, label = { Text("ID") }, modifier = Modifier.fillMaxWidth(), colors = TextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White))
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Password") }, modifier = Modifier.fillMaxWidth(), colors = TextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White), visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(), trailingIcon = {
            IconButton(onClick = { showPassword = !showPassword }) { Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, null, tint = NeonBlue) }
        })
        
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = {
                if (id.isBlank() || pass.isBlank()) { Toast.makeText(context, "أدخل البيانات", Toast.LENGTH_SHORT).show(); return@Button }
                isLoading = true
                scope.launch(Dispatchers.IO) {
                    val success = verifyQureoLogin(id, pass)
                    withContext(Dispatchers.Main) {
                        isLoading = false
                        if (success) {
                            prefs.edit().putString("student_id", id).putString("student_pass", pass).apply()
                            onLoginSuccess()
                        } else {
                            Toast.makeText(context, "بيانات غير صحيحة", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().height(60.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NeonGreen),
            enabled = !isLoading
        ) {
            if (isLoading) CircularProgressIndicator(color = Color.Black)
            else Text("دخول الآن", color = Color.Black, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

suspend fun verifyQureoLogin(id: String, pass: String): Boolean = withContext(Dispatchers.IO) {
    try {
        val client = OkHttpClient()
        val JSON = "application/json; charset=utf-8".toMediaType()
        val body = """{"student_id":"$id","password":"$pass"}""".toRequestBody(JSON)
        val req = Request.Builder().url("https://me-portal.qureo.education/oauth2/password-login").post(body).build()
        val res = client.newCall(req).execute()
        res.code == 200 || res.code == 302
    } catch (e: Exception) { false }
}

@Composable
fun PlatformScreen(onSelect: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("اختر المنصة", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(32.dp))
        Button(onClick = { onSelect("qureo") }, modifier = Modifier.fillMaxWidth().height(100.dp), colors = ButtonDefaults.buttonColors(containerColor = NeonBlue)) {
            Text("حل منصة كيريو", color = Color.Black, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(24.dp))
        Button(onClick = { onSelect("tofas") }, modifier = Modifier.fillMaxWidth().height(100.dp), colors = ButtonDefaults.buttonColors(containerColor = NeonPurple)) {
            Text("حل اختبارات توفاس", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun DashboardScreen(activity: MainActivity, platform: String, onLogout: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("app_prefs", 0)
    var isLoading by remember { mutableStateOf(true) }
    var chapterList by remember { mutableStateOf<List<Pair<Int, Int>>>(emptyList()) }
    var completedStages by remember { mutableStateOf(0) }

    LaunchedEffect(platform) {
        isLoading = true
        withContext(Dispatchers.IO) {
            try {
                val id = prefs.getString("student_id", "") ?: ""
                val pass = prefs.getString("student_pass", "") ?: ""
                val cookieManager = java.net.CookieManager()
                val client = OkHttpClient.Builder().cookieJar(JavaNetCookieJar(cookieManager)).build()
                val JSON = "application/json; charset=utf-8".toMediaType()

                if (platform == "qureo") {
                    client.newCall(Request.Builder().url("https://me-portal.qureo.education/oauth2/password-login").post("""{"student_id":"$id","password":"$pass"}""".toRequestBody(JSON)).build()).execute().close()
                    cookieManager.cookieStore.add(URI("https://me-tp.qureo.education"), HttpCookie("student_selected_content_id", "javascript_ar"))
                    
                    val cReq = Request.Builder().url("https://me-tp.qureo.education/api/study/students/sections/5/chapters").build()
                    var progressMap = mutableMapOf<Int, Int>()
                    client.newCall(cReq).execute().use { res ->
                        if(res.isSuccessful) {
                            val arr = JSONArray(res.body?.string() ?: "[]")
                            for(i in 0 until arr.length()) {
                                val obj = arr.getJSONObject(i)
                                progressMap[obj.getInt("chapter_id")] = obj.optInt("best_correct_count", 0)
                            }
                        }
                    }
                    val chapsReq = Request.Builder().url("https://me-tp.qureo.education/api/study/sections/5").build()
                    val list = mutableListOf<Pair<Int, Int>>()
                    client.newCall(chapsReq).execute().use { res ->
                        if(res.isSuccessful) {
                            val obj = JSONObject(res.body?.string() ?: "{}")
                            val chapsArr = obj.optJSONArray("chapters") ?: JSONArray()
                            var comp = 0
                            for(i in 0 until chapsArr.length()) {
                                val chapId = chapsArr.getJSONObject(i).getInt("id")
                                val score = progressMap[chapId] ?: 0
                                list.add(Pair(chapId, score))
                                if (score > 0) comp++
                            }
                            withContext(Dispatchers.Main) { completedStages = comp }
                        }
                    }
                    withContext(Dispatchers.Main) { chapterList = list }
                } else {
                    // TOFAS
                    client.newCall(Request.Builder().url("https://egy.learning.programming-sc.com/api/auth/login").post("""{"username":"$id","password":"$pass"}""".toRequestBody(JSON)).build()).execute().close()
                    val tests = listOf("t-js-l1-ar-1", "t-js-l1-ar-2", "t-js-l1-ar-3", "t-js-l1-ar-4", "t-js-l1-ar-5")
                    val list = mutableListOf<Pair<Int, Int>>()
                    var comp = 0
                    for ((idx, t) in tests.withIndex()) {
                        val attReq = Request.Builder().url("https://egy.learning.programming-sc.com/api/attempts/current?test_id=$t&mode=practice").build()
                        var score = 0
                        client.newCall(attReq).execute().use { res ->
                            if(res.isSuccessful) {
                                val data = JSONObject(res.body?.string() ?: "{}")
                                val answers = data.optJSONArray("answers")
                                if(answers != null) {
                                    for(i in 0 until answers.length()) {
                                        if(answers.getJSONObject(i).optBoolean("is_correct")) score++
                                    }
                                }
                            }
                        }
                        list.add(Pair(idx + 1, score))
                        if (score >= 12) comp++
                    }
                    withContext(Dispatchers.Main) { chapterList = list; completedStages = comp }
                }
            } catch(e: Exception) { e.printStackTrace() }
            withContext(Dispatchers.Main) { isLoading = false }
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.WorkspacePremium, null, tint = Color(0xFFFFD700), modifier = Modifier.size(36.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (platform == "qureo") "حل منصة كيريو" else "حل اختبارات توفاس", color = NeonBlue, fontSize = 24.sp, fontWeight = FontWeight.Black)
            }
            IconButton(onClick = onLogout) { Icon(Icons.Default.Logout, null, tint = NeonBlue) }
        }
        
        Spacer(Modifier.height(16.dp))
        
        if (isLoading) {
            Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = NeonBlue)
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.weight(1f).height(80.dp).border(2.dp, NeonBlue, RoundedCornerShape(12.dp)).background(Color(0xFF0A0F1D)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${chapterList.size}", color = NeonBlue, fontSize = 24.sp, fontWeight = FontWeight.Black)
                        Text("إجمالي المراحل", color = Color.LightGray, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.width(16.dp))
                Box(Modifier.weight(1f).height(80.dp).border(2.dp, NeonPurple, RoundedCornerShape(12.dp)).background(Color(0xFF0A0F1D)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$completedStages", color = NeonPurple, fontSize = 24.sp, fontWeight = FontWeight.Black)
                        Text("مراحل مكتملة", color = Color.LightGray, fontSize = 12.sp)
                    }
                }
            }
            
            Spacer(Modifier.height(16.dp))
            
            LazyVerticalGrid(columns = GridCells.Fixed(3), modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(chapterList) { (chapId, score) ->
                    val isPerfect = score >= 12
                    val borderColor = if (isPerfect) NeonGreen else NeonBlue
                    Box(
                        Modifier.fillMaxWidth().height(80.dp).border(1.dp, borderColor, RoundedCornerShape(8.dp)).background(Color(0xFF0A0F1D)).clickable {
                            val intent = Intent(context, SolverService::class.java).putExtra("platform", platform).putExtra("item_id", chapId.toString())
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
                        },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (platform == "qureo") "مرحلة $chapId" else "اختبار $chapId", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("$score / 20", color = borderColor, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
