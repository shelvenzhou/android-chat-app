package com.example.androidchatapp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.androidchatapp.network.ChatRequest
import com.example.androidchatapp.network.Message
import com.example.androidchatapp.network.OpenAIService
import com.example.androidchatapp.network.RedpillService
import com.example.androidchatapp.tee.TeeVerifier
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

data class ChatMessage(val role: String, val content: String)

class ChatViewModel : ViewModel() {
    // UI State
    private val normalMessages = mutableStateListOf<ChatMessage>()
    private val incognitoMessages = mutableStateListOf<ChatMessage>()
    
    val messages: List<ChatMessage>
        get() = if (isIncognito) incognitoMessages else normalMessages
    
    var inputText by mutableStateOf("")
    var isIncognito by mutableStateOf(false)
    var verificationStatus by mutableStateOf("Not Verified")
    var isVerifying by mutableStateOf(false)
    var verificationDetails by mutableStateOf("")
    
    // Configuration
    var baseUrl by mutableStateOf("https://api.redpill.ai/")
    var apiKey by mutableStateOf("sk-rp-a93b88abb6a860b5a645a7a3259e5d1d809f59d9ecc50cb3f2a68a433a35fda4")
    var model by mutableStateOf("openai/gpt-oss-120b")
    
    private var openAIService: OpenAIService? = null
    private val redpillService: RedpillService

    init {
        // Initialize Redpill Service (fixed URL)
        val redpillRetrofit = Retrofit.Builder()
            .baseUrl("https://api.redpill.ai/")
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        redpillService = redpillRetrofit.create(RedpillService::class.java)
        
        // Initialize OpenAI Service with default
        updateOpenAIService()
    }

    fun updateOpenAIService() {
        try {
            val logging = HttpLoggingInterceptor()
            logging.setLevel(HttpLoggingInterceptor.Level.BODY)
            val client = OkHttpClient.Builder()
                .addInterceptor(logging)
                .build()

            val retrofit = Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
            
            openAIService = retrofit.create(OpenAIService::class.java)
        } catch (e: Exception) {
            // Handle invalid URL or other initialization errors
            e.printStackTrace()
        }
    }

    fun sendMessage() {
        if (inputText.isBlank()) return
        
        val userMsg = ChatMessage("user", inputText)
        if (isIncognito) {
            incognitoMessages.add(userMsg)
        } else {
            normalMessages.add(userMsg)
        }
        
        val currentInput = inputText
        inputText = ""

        viewModelScope.launch {
            try {
                val response = openAIService?.chatCompletions(
                    "Bearer $apiKey",
                    ChatRequest(
                        model = model,
                        messages = (if (isIncognito) incognitoMessages else normalMessages).map { Message(it.role, it.content) }
                    )
                )
                
                response?.choices?.firstOrNull()?.message?.let {
                    val responseMsg = ChatMessage(it.role, it.content)
                    if (isIncognito) {
                        incognitoMessages.add(responseMsg)
                    } else {
                        normalMessages.add(responseMsg)
                    }
                }
            } catch (e: Exception) {
                val errorMsg = ChatMessage("system", "Error: ${e.message}")
                if (isIncognito) {
                    incognitoMessages.add(errorMsg)
                } else {
                    normalMessages.add(errorMsg)
                }
            }
        }
    }

    fun toggleIncognito(enabled: Boolean) {
        if (!enabled && isIncognito) {
            // Switching OFF incognito
            incognitoMessages.clear()
            verificationStatus = "Not Verified"
            verificationDetails = ""
        }
        isIncognito = enabled
        if (enabled) {
            verifyRemoteService()
        }
    }

    private fun verifyRemoteService() {
        isVerifying = true
        verificationStatus = "Verifying..."
        verificationDetails = ""
        
        viewModelScope.launch {
            try {
                // 1. Get Models
                val modelsResponse = redpillService.getModels()
                // Find model that matches the configured model ID
                val matchingModel = modelsResponse.data.find { it.id == model }
                
                if (matchingModel != null) {
                    // 2. Get Attestation Report
                    val responseBody = redpillService.getAttestationReport(matchingModel.id)
                    val jsonString = responseBody.string()
                    val reportJson = JSONObject(jsonString)
                    
                    // 3. Verify using TeeVerifier
                    val result = TeeVerifier.verify(reportJson)
                    
                    if (result.isSecure) {
                        verificationStatus = "Verified (Secure TEE)"
                        verificationDetails = "Verification Result:\n${result.details}\n\nNvidia Payload:\n${result.nvidiaPayload}\n\nIntel Quote:\n${result.intelQuote}"
                    } else {
                        verificationStatus = "Verification Failed"
                        verificationDetails = result.details
                    }
                } else {
                    verificationStatus = "Verification Failed: Model not found"
                }
            } catch (e: Exception) {
                verificationStatus = "Verification Error: ${e.message}"
                e.printStackTrace()
            } finally {
                isVerifying = false
            }
        }
    }
}
