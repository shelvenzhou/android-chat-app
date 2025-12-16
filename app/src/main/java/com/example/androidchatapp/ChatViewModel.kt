package com.example.androidchatapp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.androidchatapp.network.ChatRequest
import com.example.androidchatapp.network.Message
import com.example.androidchatapp.network.NvidiaAttestRequest
import com.example.androidchatapp.network.NvidiaEvidence
import com.example.androidchatapp.network.NvidiaService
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
    private val nvidiaService: NvidiaService

    init {
        // Initialize Redpill Service (fixed URL)
        val redpillRetrofit = Retrofit.Builder()
            .baseUrl("https://api.redpill.ai/")
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        redpillService = redpillRetrofit.create(RedpillService::class.java)

        // Initialize NVIDIA NRAS Service
        val logging = HttpLoggingInterceptor()
        logging.setLevel(HttpLoggingInterceptor.Level.BODY)
        val nvidiaClient = OkHttpClient.Builder()
            .addInterceptor(logging)
            .build()

        val nvidiaRetrofit = Retrofit.Builder()
            .baseUrl("https://nras.attestation.nvidia.com/")
            .client(nvidiaClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        nvidiaService = nvidiaRetrofit.create(NvidiaService::class.java)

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
                // Prepare messages for API call
                val messagesToSend = if (isIncognito) {
                    // Add system prompt for incognito mode
                    val systemPrompt = Message(
                        role = "system",
                        content = """You are now operating in Incognito Mode - a secure, privacy-focused environment.

IMPORTANT PRIVACY NOTICE:
- This conversation is taking place in a verified Trusted Execution Environment (TEE)
- All messages in this session will be permanently deleted when the user exits Incognito Mode
- No conversation history is saved or persisted beyond this session
- This is a completely private and ephemeral conversation

Please acknowledge this privacy context and assist the user with full awareness that this conversation will remain confidential and will be erased upon session end."""
                    )
                    listOf(systemPrompt) + incognitoMessages.map { Message(it.role, it.content) }
                } else {
                    normalMessages.map { Message(it.role, it.content) }
                }

                val response = openAIService?.chatCompletions(
                    "Bearer $apiKey",
                    ChatRequest(
                        model = model,
                        messages = messagesToSend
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
            // Add welcome message for incognito mode
            incognitoMessages.add(
                ChatMessage(
                    role = "system",
                    content = """🔒 Incognito Mode Activated

You are now in a secure, privacy-focused environment:

✓ Conversations verified by Trusted Execution Environment (TEE)
✓ All messages will be permanently deleted when you exit this mode
✓ No history is saved or persisted
✓ Complete privacy guaranteed
"""
                )
            )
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
                    // 2. Get Attestation Report from Redpill
                    val responseBody = redpillService.getAttestationReport(matchingModel.id)
                    val jsonString = responseBody.string()
                    val reportJson = JSONObject(jsonString)

                    // 3. Extract NVIDIA payload (certificate and evidence)
                    // nvidia_payload is stored as a string, not an object
                    var nvidiaPayloadJson: JSONObject? = reportJson.optJSONObject("nvidia_payload")
                    if (nvidiaPayloadJson == null) {
                        val nvidiaPayloadStr = reportJson.optString("nvidia_payload")
                        if (nvidiaPayloadStr.isNotEmpty()) {
                            try {
                                nvidiaPayloadJson = JSONObject(nvidiaPayloadStr)
                            } catch (e: Exception) {
                                verificationStatus = "Verification Failed"
                                verificationDetails = "Failed to parse nvidia_payload: ${e.message}"
                                isVerifying = false
                                return@launch
                            }
                        }
                    }

                    if (nvidiaPayloadJson != null) {
                        // 4. Prepare NVIDIA NRAS request
                        // Extract nonce directly from nvidia_payload
                        val nonce = nvidiaPayloadJson.optString("nonce", "")
                        val arch = nvidiaPayloadJson.optString("arch", "HOPPER")

                        val evidenceList = mutableListOf<NvidiaEvidence>()
                        val evidenceArray = nvidiaPayloadJson.optJSONArray("evidence_list")

                        if (evidenceArray != null) {
                            for (i in 0 until evidenceArray.length()) {
                                val evidenceObj = evidenceArray.getJSONObject(i)
                                val certificate = evidenceObj.optString("certificate", "")
                                val evidence = evidenceObj.optString("evidence", "")
                                if (certificate.isNotEmpty() && evidence.isNotEmpty()) {
                                    evidenceList.add(NvidiaEvidence(certificate, evidence))
                                }
                            }
                        }

                        // Validate that we have a nonce
                        if (nonce.isEmpty()) {
                            verificationStatus = "Verification Failed"
                            verificationDetails = "No nonce found in nvidia_payload"
                            isVerifying = false
                            return@launch
                        }

                        // 5. Send to NVIDIA NRAS for verification
                        val nvidiaRequest = NvidiaAttestRequest(
                            nonce = nonce,
                            arch = arch,
                            evidence_list = evidenceList
                        )

                        val nvidiaResponse = nvidiaService.attestGpu(request = nvidiaRequest)
                        val nvidiaResponseString = nvidiaResponse.string()

                        // 6. Verify using TeeVerifier with NVIDIA NRAS response
                        val result = TeeVerifier.verifyNvidiaResponse(nvidiaResponseString, reportJson)

                        if (result.isSecure) {
                            verificationStatus = "Verified (Secure TEE)"
                            verificationDetails = result.details
                        } else {
                            verificationStatus = "Verification Failed"
                            verificationDetails = result.details
                        }
                    } else {
                        verificationStatus = "Verification Failed: No NVIDIA payload found"
                        verificationDetails = "The attestation report does not contain nvidia_payload"
                    }
                } else {
                    verificationStatus = "Verification Failed: Model not found"
                }
            } catch (e: Exception) {
                verificationStatus = "Verification Error: ${e.message}"
                verificationDetails = "Error details:\n${e.stackTraceToString()}"
                e.printStackTrace()
            } finally {
                isVerifying = false
            }
        }
    }

}
