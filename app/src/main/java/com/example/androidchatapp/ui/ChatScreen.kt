package com.example.androidchatapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.androidchatapp.ChatViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(viewModel: ChatViewModel = viewModel()) {
    // Determine theme based on incognito mode
    val isDarkTheme = viewModel.isIncognito
    var showIncognitoExitDialog by remember { mutableStateOf(false) }
    
    if (showIncognitoExitDialog) {
        AlertDialog(
            onDismissRequest = { showIncognitoExitDialog = false },
            title = { Text("Exit Incognito Mode?") },
            text = { Text("This will clear your incognito chat history.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.toggleIncognito(false)
                        showIncognitoExitDialog = false
                    }
                ) {
                    Text("Exit & Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showIncognitoExitDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
    
    AndroidChatAppTheme(darkTheme = isDarkTheme) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Android Chat App") },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        titleContentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    actions = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (viewModel.isIncognito) "Incognito" else "Normal",
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                            Switch(
                                checked = viewModel.isIncognito,
                                onCheckedChange = { 
                                    if (viewModel.isIncognito && !it) {
                                        showIncognitoExitDialog = true
                                    } else {
                                        viewModel.toggleIncognito(it)
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.Red,
                                    checkedTrackColor = Color.DarkGray
                                )
                            )
                        }
                    }
                )
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(16.dp)
            ) {
                // Configuration Section
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text("Settings", fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = viewModel.baseUrl,
                            onValueChange = { 
                                viewModel.baseUrl = it
                                viewModel.updateOpenAIService()
                            },
                            label = { Text("Base URL") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = viewModel.apiKey,
                            onValueChange = { viewModel.apiKey = it },
                            label = { Text("API Key") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation()
                        )
                        OutlinedTextField(
                            value = viewModel.model,
                            onValueChange = { viewModel.model = it },
                            label = { Text("Model") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        
                        if (viewModel.isIncognito) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Status: ${viewModel.verificationStatus}",
                                color = if (viewModel.verificationStatus.contains("Verified")) Color.Green else Color.Red,
                                fontWeight = FontWeight.Bold
                            )
                            if (viewModel.verificationDetails.isNotEmpty()) {
                                var isDetailsExpanded by remember { mutableStateOf(false) }

                                Column {
                                    // Clickable header to toggle expand/collapse
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp)
                                            .clickable { isDetailsExpanded = !isDetailsExpanded }
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                                            .padding(8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Verification Details",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Icon(
                                            imageVector = if (isDetailsExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                            contentDescription = if (isDetailsExpanded) "Collapse" else "Expand"
                                        )
                                    }

                                    // Collapsible content
                                    if (isDetailsExpanded) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 4.dp)
                                                .heightIn(max = 250.dp)
                                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                                .padding(8.dp)
                                                .verticalScroll(rememberScrollState())
                                        ) {
                                            Text(
                                                text = viewModel.verificationDetails,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                                fontSize = 10.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Chat List
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    reverseLayout = false
                ) {
                    items(viewModel.messages) { message ->
                        MessageItem(message, isIncognito = viewModel.isIncognito)
                    }
                }

                // Input Area
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = viewModel.inputText,
                        onValueChange = { viewModel.inputText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Type a message...") }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = { viewModel.sendMessage() }) {
                        Text("Send")
                    }
                }
            }
        }
    }
}

@Composable
fun MessageItem(message: com.example.androidchatapp.ChatMessage, isIncognito: Boolean) {
    val isUser = message.role == "user"
    val isSystem = message.role == "system"

    // System messages are centered and styled differently
    if (isSystem) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
                ),
                modifier = Modifier
                    .fillMaxWidth(0.9f)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }
    } else {
        // Regular user/assistant messages
        val alignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
        val backgroundColor = if (isUser) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        }

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = alignment
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = backgroundColor),
                modifier = Modifier
                    .padding(4.dp)
                    .widthIn(max = 280.dp)
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text(
                        text = message.role,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
