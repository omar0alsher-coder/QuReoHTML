package com.ahmed.nativeapp

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.database.FirebaseDatabase

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // طلب إذن الإشعارات
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
        }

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
    val status: String = "RETRY"
)

@Composable
fun AppScreen() {
    val darkBg = Color(0xFF0F172A)
    val cardBg = Color(0xFF1E293B)
    val cyan = Color(0xFF00F2FE)
    
    var isLoggedIn by remember { mutableStateOf(false) }
    var isStopped by remember { mutableStateOf(false) }
    val tests = remember { mutableStateListOf(
        TestCard("t-js-l1-ar-1", "اختبار 1"),
        TestCard("t-js-l1-ar-2", "اختبار 2"),
        TestCard("t-js-l1-ar-3", "اختبار 3"),
        TestCard("t-js-l1-ar-4", "اختبار 4"),
        TestCard("t-js-l1-ar-5", "اختبار 5")
    ) }
    
    val context = androidx.compose.ui.platform.LocalContext.current

    // التحقق من الإيقاف من لوحة التحكم
    LaunchedEffect(Unit) {
        FirebaseDatabase.getInstance().getReference("app_status").get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.value == "stopped") isStopped = true
            }
    }

    if (isStopped) {
        Column(modifier = Modifier.fillMaxSize().background(darkBg), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("التطبيق متوقف مؤقتاً", color = Color.Red, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        return
    }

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
                            .clickable {
                                val intent = Intent(context, SolverService::class.java)
                                intent.putExtra("test_id", test.id)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    context.startForegroundService(intent)
                                } else {
                                    context.startService(intent)
                                }
                                Toast.makeText(context, "بدأ الحل في الخلفية...", Toast.LENGTH_SHORT).show()
                            },
                        colors = CardDefaults.cardColors(containerColor = cardBg),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text(test.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("اضغط للحل", color = cyan, fontSize = 16.sp)
                        }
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
