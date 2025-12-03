package com.example.androidchatapp.network

import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

data class NvidiaEvidence(
    val certificate: String,
    val evidence: String
)

data class NvidiaAttestRequest(
    val nonce: String,
    val arch: String,
    val evidence_list: List<NvidiaEvidence>
)

interface NvidiaService {
    @POST("v3/attest/gpu")
    suspend fun attestGpu(
        @Header("accept") accept: String = "application/json",
        @Header("content-type") contentType: String = "application/json",
        @Body request: NvidiaAttestRequest
    ): okhttp3.ResponseBody
}
