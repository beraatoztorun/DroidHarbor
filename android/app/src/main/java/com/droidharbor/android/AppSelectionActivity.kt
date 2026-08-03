package com.droidharbor.android

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

class AppSelectionActivity : ComponentActivity() {
    data class AppEntry(val label: String, val packageName: String, val icon: ImageBitmap?)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureSystemBars()
        val apps = loadVisibleApps()
        val initiallySelected = NotificationPreferences.allowedPackages(this)
        setContent {
            DroidHarborTheme {
                AppPicker(
                    apps = apps,
                    initiallySelected = initiallySelected,
                    onSave = {
                        NotificationPreferences.saveAllowedPackages(this, it)
                        setResult(RESULT_OK)
                        finish()
                    },
                    onBack = { finish() }
                )
            }
        }
    }

    private fun loadVisibleApps(): List<AppEntry> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launcherPackages = packageManager.queryIntentActivities(launcherIntent, 0)
            .map { it.activityInfo.packageName }.toSet()
        return packageManager.getInstalledApplications(0).asSequence()
            .filter { it.enabled && it.packageName != packageName }
            .filter {
                val userInstalled = it.flags and ApplicationInfo.FLAG_SYSTEM == 0
                val updatedSystem = it.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
                userInstalled || updatedSystem || it.packageName in launcherPackages
            }
            .map {
                AppEntry(
                    packageManager.getApplicationLabel(it).toString(),
                    it.packageName,
                    runCatching { drawableToBitmap(packageManager.getApplicationIcon(it)) }.getOrNull()
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }
            .toList()
    }

    private fun drawableToBitmap(drawable: Drawable): ImageBitmap {
        val size = (52 * resources.displayMetrics.density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bitmap.asImageBitmap()
    }
}

@Composable
private fun AppPicker(
    apps: List<AppSelectionActivity.AppEntry>,
    initiallySelected: Set<String>,
    onSave: (Set<String>) -> Unit,
    onBack: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(initiallySelected) }
    val shown = remember(query, apps) {
        val q = query.trim().lowercase(Locale.getDefault())
        if (q.isEmpty()) apps else apps.filter {
            it.label.lowercase(Locale.getDefault()).contains(q) || it.packageName.lowercase(Locale.getDefault()).contains(q)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.background).padding(horizontal = 20.dp, vertical = 12.dp)) {
                Button(
                    onClick = { onSave(selected) },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(18.dp)
                ) { Text("${selected.size} uygulamayı kaydet", fontWeight = FontWeight.SemiBold) }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("‹ Geri") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { selected = emptySet() }) { Text("Temizle") }
            }
            Text("Uygulamalar", fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Text(
                "Mac'e bildirim göndermesine izin verdiklerini seç.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("WhatsApp, Instagram, Mesajlar…") },
                leadingIcon = { Text("⌕", fontSize = 22.sp) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp)
            )
            Row(
                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${shown.size} uygulama", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { selected = apps.map { it.packageName }.toSet() }) { Text("Tümünü seç") }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(shown, key = { it.packageName }) { app ->
                    AppRow(
                        app = app,
                        checked = app.packageName in selected,
                        onToggle = { checked ->
                            selected = if (checked) selected + app.packageName else selected - app.packageName
                        }
                    )
                }
                item { Spacer(Modifier.height(10.dp)) }
            }
        }
    }
}

@Composable
private fun AppRow(app: AppSelectionActivity.AppEntry, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onToggle(!checked) },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(50.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (app.icon != null) Image(app.icon, contentDescription = app.label, modifier = Modifier.size(42.dp))
                else Text(app.label.take(1), fontWeight = FontWeight.Bold)
            }
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(app.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(app.packageName, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Switch(checked = checked, onCheckedChange = onToggle)
        }
    }
}
