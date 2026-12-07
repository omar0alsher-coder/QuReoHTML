package com.ahmed.nativeapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.ads.*
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.firebase.database.*
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    var interstitialAd: InterstitialAd? = null
    var rewardedAd: RewardedAd? = null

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
    val prefs = activity.getSharedPreferences("app_prefs", 0)
    val context = LocalContext.current

    // 1. الشاشة الأولى: تسجيل الدخول
    if (currentScreen == "login") {
        LoginScreen { id, pass ->
            prefs.edit().putString("student_id", id).putString("student_pass", pass).apply()
            currentScreen = "menu"
        }
    } 
    // 2. اختيار المنصة
    else if (currentScreen == "menu") {
        PlatformMenuScreen { platform ->
            prefs.edit().putString("platform", platform).apply()
            currentScreen = "dashboard"
        }
    } 
    // 3. لوحة التحكم الأساسية
    else if (currentScreen == "dashboard") {
        DashboardScreen(activity, onLogout = { 
            currentScreen = "login" 
        })
    }
}

@Composable
fun LoginScreen(onLogin: (String, String) -> Unit) {
    var id by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(Color(0xFF0F172A)).padding(16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("تسجيل الدخول", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(value = id, onValueChange = { id = it }, label = { Text("ID") }, colors = TextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White))
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Password") }, colors = TextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White))
        Spacer(Modifier.height(24.dp))
        Button(onClick = { onLogin(id, pass) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00F2FE))) {
            Text("دخول", color = Color.Black, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun PlatformMenuScreen(onSelect: (String) -> Unit) {
    Column(Modifier.fillMaxSize().background(Color(0xFF0F172A)).padding(16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("اختر المنصة", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(32.dp))
        Button(onClick = { onSelect("qureo") }, modifier = Modifier.fillMaxWidth().height(80.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB))) {
            Text("حل منصة كيريو", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = { onSelect("tofas") }, modifier = Modifier.fillMaxWidth().height(80.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDB2777))) {
            Text("حل اختبارات توفاس", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(activity: MainActivity, onLogout: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("app_prefs", 0)
    val platform = prefs.getString("platform", "tofas") ?: "tofas"
    var selectedTab by remember { mutableStateOf(0) }
    var points by remember { mutableStateOf(prefs.getInt("points", 5)) }

    // شاشة إعلان بيني أوتوماتيك كل دقيقة
    LaunchedEffect(Unit) {
        while (true) {
            delay(60000)
            activity.interstitialAd?.show(activity)
            activity.loadAds()
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF1E293B)) {
                NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0 }, icon = { Icon(Icons.Default.Home, null) }, label = { Text("الرئيسية", color = Color.White) })
                NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1 }, icon = { Icon(Icons.Default.List, null) }, label = { Text("السجل", color = Color.White) })
                NavigationBarItem(selected = selectedTab == 2, onClick = { selectedTab = 2 }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("الإعدادات", color = Color.White) })
            }
        },
        topBar = {
            TopAppBar(
                title = { Text(if (platform == "qureo") "كيريو" else "توفاس", color = Color.White) },
                actions = {
                    Text("نقاطك: $points", color = Color(0xFF00F2FE), modifier = Modifier.padding(end = 16.dp), fontWeight = FontWeight.Bold)
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF1E293B))
            )
        },
        containerColor = Color(0xFF0F172A)
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (selectedTab) {
                0 -> HomeTab(activity, platform, points) { earned -> 
                    points += earned
                    prefs.edit().putInt("points", points).apply()
                }
                1 -> LogTab(activity)
                2 -> SettingsTab(activity, onLogout)
            }
        }
    }
    
    // Banner Ad at the bottom
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.weight(1f))
        AndroidView(
            factory = { ctx ->
                AdView(ctx).apply {
                    setAdSize(AdSize.BANNER)
                    adUnitId = "ca-app-pub-4776915813805093/2834244871"
                    loadAd(AdRequest.Builder().build())
                }
            },
            modifier = Modifier.fillMaxWidth().wrapContentHeight()
        )
    }
}

@Composable
fun HomeTab(activity: MainActivity, platform: String, points: Int, onEarnPoints: (Int) -> Unit) {
    val context = LocalContext.current
    val chapters = if (platform == "qureo") (1..42).map { "مرحلة $it" } else (1..5).map { "اختبار $it" }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
            Button(onClick = { 
                if (points <= 0) {
                    activity.rewardedAd?.show(activity) { onEarnPoints(3) }
                } else {
                    val intent = Intent(context, SolverService::class.java)
                    intent.putExtra("platform", platform)
                    intent.putExtra("action", "all")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
                }
            }, modifier = Modifier.weight(1f).height(60.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))) {
                Text("حل الكل", fontWeight = FontWeight.Bold)
            }
            Button(onClick = { /* Review logic */ }, modifier = Modifier.weight(1f).height(60.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8B5CF6))) {
                Text("مراجعة", fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(16.dp))
        LazyVerticalGrid(columns = GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chapters) { name ->
                Card(
                    modifier = Modifier.fillMaxWidth().height(100.dp).clickable {
                        if (points <= 0) {
                            activity.rewardedAd?.show(activity) { onEarnPoints(3) }
                        } else {
                            val intent = Intent(context, SolverService::class.java)
                            intent.putExtra("platform", platform)
                            intent.putExtra("action", "single")
                            intent.putExtra("item_id", name)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
                        }
                    },
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(name, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun LogTab(activity: MainActivity) {
    val logs = remember { mutableStateListOf<String>() }
    LaunchedEffect(Unit) {
        val db = FirebaseDatabase.getInstance().getReference("logs")
        db.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                logs.clear()
                for (child in snapshot.children) { child.getValue(String::class.java)?.let { logs.add(it) } }
            }
            override fun onCancelled(error: DatabaseError) {}
        })
    }
    LazyColumn(Modifier.fillMaxSize().background(Color.Black).padding(8.dp)) {
        items(logs) { log -> Text(log, color = Color.Green, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 12.sp) }
    }
}

@Composable
fun SettingsTab(activity: MainActivity, onLogout: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Button(onClick = onLogout, colors = ButtonDefaults.buttonColors(containerColor = Color.Red)) {
            Text("تسجيل خروج")
        }
    }
}
