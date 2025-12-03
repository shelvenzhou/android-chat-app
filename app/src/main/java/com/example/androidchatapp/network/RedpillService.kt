package com.example.androidchatapp.network

import com.google.gson.annotations.SerializedName
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

data class RedpillModelResponse(
    val data: List<RedpillModel>
)

data class RedpillModel(
    val id: String,
    val metadata: ModelMetadata?
)

data class ModelMetadata(
    val appid: String?
)

interface RedpillService {
    @GET("v1/models")
    suspend fun getModels(): RedpillModelResponse

    @GET("v1/attestation/report")
    suspend fun getAttestationReport(
        @Query("model") modelId: String,
        @Header("Authorization") authorization: String = "Bearer test"
    ): okhttp3.ResponseBody
}
