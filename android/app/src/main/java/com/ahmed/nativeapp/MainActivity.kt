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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.JavaNetCookieJar
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpCookie
import java.net.URI

// ألوان النيون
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

// شكل المربع المشطوف (للأزرار والكروت)
val CutCornerShape = GenericShape { size, _ ->
    moveTo(0f, 20f)
    lineTo(20f, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width, size.height - 20f)
    lineTo(size.width - 20f, size.height)
    lineTo(0f, size.height)
    close()
}

@Composable
fun AppNavigation(activity: MainActivity) {
    var currentScreen by remember { mutableStateOf("login") }
    var isStopped by remember { mutableStateOf(false) }
    val prefs = activity.getSharedPreferences("app_prefs", 0)
    val context = LocalContext.current

    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateUrl by remember { mutableStateOf("") }
    var downloadProgress by remember { mutableStateOf(0f) }
    var isDownloading by remember { mutableStateOf(false) }
    var isDownloaded by remember { mutableStateOf(false) }
    var downloadedFile by remember { mutableStateOf<File?>(null) }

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

            fun versionToDouble(v: String): Double = try {
                val parts = v.split(".")
                (parts.getOrNull(0)?.toDoubleOrNull() ?: 0.0) + ((parts.getOrNull(1)?.toDoubleOrNull() ?: 0.0) / 100.0)
            } catch (e: Exception) { 0.0 }

            if (remoteUrl.isNotEmpty() && versionToDouble(remoteVersionStr) > versionToDouble(localVersionStr)) {
                updateUrl = remoteUrl
                showUpdateDialog = true
            }
        }
    }

    if (isStopped) {
        Box(Modifier.fillMaxSize().background(BgDark), contentAlignment = Alignment.Center) {
            Text("التطبيق متوقف مؤقتاً", color = Color.Red, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        return
    }

    Box(Modifier.fillMaxSize().background(BgDark)) {
        when (currentScreen) {
            "login" -> LoginScreen(prefs) { currentScreen = "dashboard" }
            "dashboard" -> DashboardScreen(activity, onLogout = { prefs.edit().clear().apply(); currentScreen = "login" })
        }
    }

    if (showUpdateDialog) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("تحديث مطلوب!", fontWeight = FontWeight.Bold, color = NeonBlue) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    if (!isDownloading && !isDownloaded) {
                        Text("هناك نسخة جديدة من التطبيق. يرجى تحديثه للمتابعة.", color = Color.White)
                    } else if (isDownloading) {
                        LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth().height(10.dp), color = NeonBlue)
                        Text("${(downloadProgress * 100).toInt()}%", color = NeonBlue, modifier = Modifier.padding(top = 8.dp))
                    } else if (isDownloaded) {
                        Text("تم التحميل! اضغط تثبيت.", color = NeonGreen)
                    }
                }
            },
            confirmButton = {
                if (!isDownloading && !isDownloaded) {
                    Button(onClick = {
                        isDownloading = true
                        CoroutineScope(Dispatchers.IO).launch {
                            val file = downloadApk(context, updateUrl) { p -> downloadProgress = p }
                            withContext(Dispatchers.Main) {
                                isDownloading = false
                                if (file != null) { downloadedFile = file; isDownloaded = true }
                            }
                        }
                    }, colors = ButtonDefaults.buttonColors(containerColor = NeonBlue)) { Text("تحميل", color = Color.Black) }
                } else if (isDownloaded) {
                    Button(onClick = { downloadedFile?.let { installApk(context, it) } }, colors = ButtonDefaults.buttonColors(containerColor = NeonGreen)) { Text("تثبيت", color = Color.Black) }
                }
            },
            containerColor = Color(0xFF121A2B)
        )
    }
}

@Composable
fun NeonText(text: String, color: Color, size: Int = 16, weight: FontWeight = FontWeight.Normal) {
    Text(text, color = color, fontSize = size.sp, fontWeight = weight, modifier = Modifier.drawBehind {
        drawContext.canvas.nativeCanvas.drawText(text, 0f, 0f, android.graphics.Paint().apply {
            this.color = color.toArgb()
            this.textSize = size.sp.toPx()
            this.setShadowLayer(10f, 0f, 0f, color.toArgb())
        })
    })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(prefs: android.content.SharedPreferences, onLoginSuccess: () -> Unit) {
    var id by remember { mutableStateOf(prefs.getString("student_id", "") ?: "") }
    var pass by remember { mutableStateOf(prefs.getString("student_pass", "") ?: "") }
    var rememberMe by remember { mutableStateOf(true) }
    var showPassword by remember { mutableStateOf(false) }
    var showForgotDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    if (showForgotDialog) {
        AlertDialog(
            onDismissRequest = { showForgotDialog = false },
            title = { Text("استعادة كلمة المرور") },
            text = { Text("يرجى التواصل مع المدرسة لاستعادة كلمة المرور الخاصة بك.") },
            confirmButton = { TextButton(onClick = { showForgotDialog = false }) { Text("موافق") } },
            containerColor = Color(0xFF121A2B)
        )
    }

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Rounded.School, contentDescription = null, tint = NeonBlue, modifier = Modifier.size(80.dp))
        Spacer(Modifier.height(16.dp))
        NeonText("حل منصة كيريو", NeonBlue, 32, FontWeight.Black)
        Spacer(Modifier.height(32.dp))
        
        // حقول الإدخال
        OutlinedTextField(
            value = id,
            onValueChange = { id = it },
            label = { Text("اسم المستخدم أو البريد الإلكتروني") },
            modifier = Modifier.fillMaxWidth().border(1.dp, NeonBlue, CutCornerShape),
            colors = TextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedContainerColor = Color(0xFF0A0F1D), unfocusedContainerColor = Color(0xFF0A0F1D)),
            shape = CutCornerShape,
            leadingIcon = { Icon(Icons.Default.Person, null, tint = NeonBlue) }
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = pass,
            onValueChange = { pass = it },
            label = { Text("كلمة المرور") },
            modifier = Modifier.fillMaxWidth().border(1.dp, NeonBlue, CutCornerShape),
            colors = TextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedContainerColor = Color(0xFF0A0F1D), unfocusedContainerColor = Color(0xFF0A0F1D)),
            shape = CutCornerShape,
            leadingIcon = { Icon(Icons.Default.Lock, null, tint = NeonBlue) },
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, null, tint = NeonBlue)
                }
            }
        )
        Spacer(Modifier.height(16.dp))
        
        // تذكرني
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = rememberMe, onCheckedChange = { rememberMe = it }, colors = CheckboxDefaults.colors(checkedColor = NeonGreen))
            Text("تذكرني في هذا الجهاز", color = Color.LightGray)
        }
        Spacer(Modifier.height(16.dp))
        
        // زر الدخول
        Button(
            onClick = {
                if (id.length > 2 && pass.length > 2) {
                    if (rememberMe) {
                        prefs.edit().putString("student_id", id).putString("student_pass", pass).apply()
                    }
                    onLoginSuccess()
                } else {
                    Toast.makeText(context, "أدخل بيانات صحيحة", Toast.LENGTH_SHORT).show()
                }
            },
            modifier = Modifier.fillMaxWidth().height(60.dp).border(2.dp, NeonGreen, CutCornerShape),
            shape = CutCornerShape,
            colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent)
        ) {
            Text("دخول الآن", color = NeonGreen, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Default.Login, null, tint = NeonGreen)
        }
        
        Spacer(Modifier.height(24.dp))
        
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { /* Create account logic */ }) {
                Text("إنشاء حساب جديد", color = NeonPurple)
            }
            TextButton(onClick = { showForgotDialog = true }) {
                Text("استعادة كلمة المرور", color = NeonPurple)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(activity: MainActivity, onLogout: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("app_prefs", 0)
    var selectedTab by remember { mutableStateOf(0) }
    
    // حالة حقيقية من السيرفر
    var totalStages by remember { mutableStateOf(42) }
    var completedStages by remember { mutableStateOf(0) }
    var chapterList by remember { mutableStateOf<List<Pair<Int, Int>>>(emptyList()) } // (ID, Score)

    LaunchedEffect(Unit) {
        // جلب البيانات الحقيقية من كيريو
        withContext(Dispatchers.IO) {
            try {
                val cookieManager = java.net.CookieManager()
                val client = OkHttpClient.Builder().cookieJar(JavaNetCookieJar(cookieManager)).build()
                val JSON = "application/json; charset=utf-8".toMediaType()
                val id = prefs.getString("student_id", "") ?: ""
                val pass = prefs.getString("student_pass", "") ?: ""
                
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
                        totalStages = chapsArr.length()
                        for(i in 0 until chapsArr.length()) {
                            val chapId = chapsArr.getJSONObject(i).getInt("id")
                            val score = progressMap[chapId] ?: 0
                            list.add(Pair(chapId, score))
                            if (score > 0) completedStages++
                        }
                    }
                }
                withContext(Dispatchers.Main) { chapterList = list }
            } catch(e: Exception) { e.printStackTrace() }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // الهيدر العلوي
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.WorkspacePremium, null, tint = Color(0xFFFFD700), modifier = Modifier.size(36.dp)) // التاج
                Spacer(Modifier.width(8.dp))
                NeonText("حل منصة كيريو", NeonBlue, 24, FontWeight.Black)
            }
            IconButton(onClick = { /* Settings */ }) {
                Icon(Icons.Default.Settings, null, tint = NeonBlue)
            }
        }

        // البانر
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(100.dp).border(2.dp, NeonBlue, CutCornerShape).clip(CutCornerShape).background(Color(0xFF0A0F1D)), contentAlignment = Alignment.Center) {
            Text("مرحباً بك في مركز التعلم\nمعاً نحو مستقبل أفضل...", textAlign = TextAlign.Center, color = Color.White, fontWeight = FontWeight.Bold)
        }
        
        Spacer(Modifier.height(16.dp))
        
        // الإحصائيات
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.weight(1f).height(80.dp).border(2.dp, NeonBlue, CutCornerShape).clip(CutCornerShape).background(Color(0xFF0A0F1D)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$totalStages", color = NeonBlue, fontSize = 24.sp, fontWeight = FontWeight.Black)
                    Text("إجمالي المراحل", color = Color.LightGray, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.width(16.dp))
            Box(Modifier.weight(1f).height(80.dp).border(2.dp, NeonPurple, CutCornerShape).clip(CutCornerShape).background(Color(0xFF0A0F1D)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$completedStages", color = NeonPurple, fontSize = 24.sp, fontWeight = FontWeight.Black)
                    Text("مراحل مكتملة", color = Color.LightGray, fontSize = 12.sp)
                }
            }
        }
        
        Spacer(Modifier.height(16.dp))
        
        // أزرار التحكم
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Button(
                onClick = { 
                    val intent = Intent(context, SolverService::class.java).putExtra("platform", "qureo").putExtra("action", "all")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
                },
                modifier = Modifier.weight(1f).height(60.dp).border(2.dp, NeonGreen, CutCornerShape),
                shape = CutCornerShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent)
            ) {
                Icon(Icons.Default.CheckCircle, null, tint = NeonGreen)
                Spacer(Modifier.width(4.dp))
                Text("حل الكل", color = NeonGreen, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(16.dp))
            Button(
                onClick = { /* Review logic */ },
                modifier = Modifier.weight(1f).height(60.dp).border(2.dp, NeonPurple, CutCornerShape),
                shape = CutCornerShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent)
            ) {
                Icon(Icons.Default.Refresh, null, tint = NeonPurple)
                Spacer(Modifier.width(4.dp))
                Text("مراجعة الكل", color = NeonPurple, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(16.dp))

        // شبكة المراحل
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(chapterList) { (chapId, score) ->
                val isPerfect = score > 0
                val borderColor = if (isPerfect) NeonGreen else NeonBlue
                Box(
                    Modifier.fillMaxWidth().height(90.dp).border(2.dp, borderColor, CutCornerShape).clip(CutCornerShape).background(Color(0xFF0A0F1D)).clickable {
                        val intent = Intent(context, SolverService::class.java).putExtra("platform", "qureo").putExtra("action", "single").putExtra("item_id", "مرحلة ${chapId - 90000}")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
                    },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.MenuBook, null, tint = borderColor, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("مرحلة ${chapId - 90000}", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        Text("$score / 5", color = borderColor, fontSize = 14.sp)
                    }
                }
            }
        }
        
        // الشريط السفلي
        NavigationBar(containerColor = Color(0xFF0A0F1D), modifier = Modifier.border(1.dp, NeonBlue, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))) {
            NavigationBarItem(selected = false, onClick = { }, icon = { Icon(Icons.Default.Settings, null, tint = NeonBlue) }, label = { Text("الإعدادات", color = NeonBlue) })
            NavigationBarItem(selected = true, onClick = { }, icon = { Icon(Icons.Default.Home, null, tint = NeonBlue) }, label = { Text("الرئيسية", color = NeonBlue) })
            NavigationBarItem(selected = false, onClick = { }, icon = { Icon(Icons.Default.List, null, tint = NeonBlue) }, label = { Text("السجل", color = NeonBlue) })
        }
    }
}

suspend fun downloadApk(context: Context, url: String, onProgress: (Float) -> Unit): File? = withContext(Dispatchers.IO) {
    try {
        val client = OkHttpClient()
        val response = client.newCall(Request.Builder().url(url).build()).execute()
        if (!response.isSuccessful) return@withContext null
        val body = response.body ?: return@withContext null
        val totalBytes = body.contentLength()
        val file = File(context.cacheDir, "update.apk")
        if (file.exists()) file.delete()
        body.byteStream().use { input ->
            FileOutputStream(file).use { output ->
                val buffer = ByteArray(8192)
                var bytesRead: Int
                var totalRead = 0L
                while (input.read(buffer).also { bytesRead = it } != -1) {
                    output.write(buffer, 0, bytesRead)
                    totalRead += bytesRead
                    if (totalBytes > 0) onProgress(totalRead.toFloat() / totalBytes)
                }
            }
        }
        file
    } catch (e: Exception) { null }
}

fun installApk(context: Context, file: File) {
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).setData(Uri.parse("package:" + context.packageName)))
            return
        }
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: Exception) { e.printStackTrace() }
}
