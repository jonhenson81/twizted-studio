package com.twizted.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val Ink = Color(0xFF101019)
private val Panel = Color(0xFF1B1B29)
private val Purple = Color(0xFFB69CFF)
private val Muted = Color(0xFFAAA8BC)
private val Paper = Color(0xFFF0EDF8)

class MainActivity : ComponentActivity() {
    companion object {
        init { System.loadLibrary("twizted_llama") }
    }
    external fun nativeEngineVersion(): String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("twizted_writer_local", MODE_PRIVATE)
        val engineVer = runCatching { nativeEngineVersion() }.getOrDefault("Native engine unavailable")
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Ink,
                    surface = Panel,
                    primary = Purple,
                    onBackground = Paper,
                    onSurface = Paper
                )
            ) {
                var project by remember { mutableStateOf(prefs.getString("project", "My first book") ?: "My first book") }
                var chapter by remember { mutableStateOf(prefs.getString("chapter", "Chapter One") ?: "Chapter One") }
                var manuscript by remember { mutableStateOf(prefs.getString("manuscript", "") ?: "") }
                var characters by remember { mutableStateOf(prefs.getString("characters", "") ?: "") }
                var locations by remember { mutableStateOf(prefs.getString("locations", "") ?: "") }
                var lore by remember { mutableStateOf(prefs.getString("lore", "") ?: "") }
                var activeTab by remember { mutableStateOf("Manuscript") }
                var saved by remember { mutableStateOf(true) }

                LaunchedEffect(project, chapter, manuscript, characters, locations, lore) {
                    saved = false
                    delay(450)
                    prefs.edit()
                        .putString("project", project)
                        .putString("chapter", chapter)
                        .putString("manuscript", manuscript)
                        .putString("characters", characters)
                        .putString("locations", locations)
                        .putString("lore", lore)
                        .apply()
                    saved = true
                }

                Column(
                    modifier = Modifier.fillMaxSize().background(Ink).statusBarsPadding()
                        .navigationBarsPadding().padding(horizontal = 18.dp)
                ) {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("TWIZTED STUDIO", color = Paper, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
                            Text("YOUR OFFLINE WRITING SPACE", color = Muted, fontSize = 9.sp, letterSpacing = 1.7.sp)
                        }
                        Surface(color = Color(0xFF29233B), shape = RoundedCornerShape(20.dp)) {
                            Text(if (saved) " SAVED " else " SAVING ", color = Purple, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    OutlinedTextField(
                        value = project, onValueChange = { project = it },
                        label = { Text("BOOK / PROJECT") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = writerFieldColors()
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("Manuscript", "Story Bible").forEach { tab ->
                            val selected = activeTab == tab
                            Surface(
                                onClick = { activeTab = tab },
                                color = if (selected) Color(0xFF342B4D) else Panel,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(tab, color = if (selected) Purple else Muted, fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp, modifier = Modifier.padding(vertical = 13.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    if (activeTab == "Manuscript") {
                        OutlinedTextField(
                            value = chapter, onValueChange = { chapter = it },
                            label = { Text("CHAPTER TITLE") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), colors = writerFieldColors()
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("MANUSCRIPT", color = Purple, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                            Spacer(Modifier.weight(1f))
                            Text("${manuscript.trim().split(Regex("\\s+")).count { it.isNotBlank() }} words", color = Muted, fontSize = 11.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = manuscript, onValueChange = { manuscript = it },
                            placeholder = { Text("Your story begins here…", color = Muted) },
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            colors = writerFieldColors(),
                            textStyle = LocalTextStyle.current.copy(color = Paper, fontSize = 16.sp, lineHeight = 26.sp)
                        )
                    } else {
                        Column(
                            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("WORLD & STORY REFERENCE", color = Purple, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                            Text("Keep your story's important details close while you write. Everything is stored on this device.", color = Muted, fontSize = 12.sp)
                            BibleField("CHARACTERS", "Names, appearance, motives, relationships…", characters, { characters = it })
                            BibleField("LOCATIONS", "Places, atmosphere, geography…", locations, { locations = it })
                            BibleField("LORE & STORY RULES", "History, worldbuilding, timelines, rules…", lore, { lore = it })
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("LOCAL STORAGE  •  ${engineVer}", color = Muted, fontSize = 9.sp, maxLines = 1)
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

@Composable
private fun writerFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Purple,
    unfocusedBorderColor = Color(0xFF454154),
    focusedLabelColor = Purple,
    unfocusedLabelColor = Muted,
    focusedTextColor = Paper,
    unfocusedTextColor = Paper,
    cursorColor = Purple
)

@Composable
private fun BibleField(label: String, hint: String, value: String, onValueChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Purple, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        OutlinedTextField(
            value = value, onValueChange = onValueChange,
            placeholder = { Text(hint, color = Muted) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 116.dp),
            colors = writerFieldColors(),
            textStyle = LocalTextStyle.current.copy(color = Paper, fontSize = 14.sp, lineHeight = 21.sp)
        )
    }
}
