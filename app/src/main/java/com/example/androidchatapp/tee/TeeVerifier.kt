package com.example.androidchatapp.tee

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class TeeVerificationResult(
    val isSecure: Boolean,
    val details: String,
    val nvidiaPayload: String,
    val intelQuote: String
)

object TeeVerifier {

    /**
     * Verify NVIDIA NRAS response format: [["JWT","token"], {"GPU-0":"token"}]
     */
    fun verifyNvidiaResponse(nvidiaResponse: String, attestationReport: JSONObject): TeeVerificationResult {
        val sb = StringBuilder()
        var isSecure = true
        var nvidiaDetails = ""

        try {
            val jsonArray = JSONArray(nvidiaResponse)

            sb.append("=== NVIDIA NRAS Verification ===\n\n")

            // Parse first element: ["JWT", "overall_token"]
            if (jsonArray.length() > 0) {
                val firstElement = jsonArray.getJSONArray(0)
                if (firstElement.length() >= 2) {
                    val overallJwt = firstElement.getString(1)
                    sb.append("Overall Attestation JWT:\n")
                    val overallPayload = decodeJwtPayload(overallJwt)
                    if (overallPayload != null) {
                        sb.append(formatJwtPayload(overallPayload))
                        nvidiaDetails += "Overall JWT:\n${formatJwtPayload(overallPayload)}\n"

                        // Check overall attestation result
                        val overallResult = overallPayload.optBoolean("x-nvidia-overall-att-result", false)
                        if (!overallResult) {
                            sb.append("\n⚠️ WARNING: Overall attestation result is false\n")
                            isSecure = false
                        }
                    } else {
                        sb.append("  Failed to decode overall JWT\n")
                        isSecure = false
                    }
                }
            }

            // Parse second element: {"GPU-0": "token", ...}
            if (jsonArray.length() > 1) {
                val gpuJwts = jsonArray.getJSONObject(1)
                sb.append("\n=== GPU-Specific Verification ===\n")

                val keys = gpuJwts.keys()
                while (keys.hasNext()) {
                    val gpuKey = keys.next()
                    val gpuJwt = gpuJwts.getString(gpuKey)

                    sb.append("\n$gpuKey JWT:\n")
                    val gpuPayload = decodeJwtPayload(gpuJwt)
                    if (gpuPayload != null) {
                        sb.append(formatJwtPayload(gpuPayload))
                        nvidiaDetails += "\n$gpuKey JWT:\n${formatJwtPayload(gpuPayload)}\n"

                        // Check for errors in GPU JWT
                        if (gpuPayload.has("x-nvidia-error-details")) {
                            sb.append("\n❌ ERROR: GPU verification failed\n")
                            val errorDetails = gpuPayload.getJSONObject("x-nvidia-error-details")
                            sb.append("  Code: ${errorDetails.optInt("code")}\n")
                            sb.append("  Status: ${errorDetails.optString("httpStatus")}\n")
                            sb.append("  Message: ${errorDetails.optString("message")}\n")
                            sb.append("  Description: ${errorDetails.optString("description")}\n")
                            isSecure = false
                        }
                    } else {
                        sb.append("  Failed to decode $gpuKey JWT\n")
                        isSecure = false
                    }
                }
            }

        } catch (e: Exception) {
            sb.append("Failed to parse NVIDIA NRAS response: ${e.message}\n")
            isSecure = false
        }

        // Verify Intel Quote
        val intelQuoteHex = attestationReport.optString("intel_quote")
        var quoteDetails = ""
        if (intelQuoteHex.isNotEmpty()) {
            sb.append("\n=== Intel Quote Verification ===\n")
            try {
                val quoteBytes = hexStringToByteArray(intelQuoteHex)
                val quote = QuoteParser.parse(quoteBytes)
                sb.append("  Type: ${if (quote.header.teeType == 0x81) "TDX" else "SGX"}\n")
                sb.append("  MRTD: ${quote.body.mrtd}\n")
                sb.append("  RTMR0: ${quote.body.rtmr0}\n")
                sb.append("  RTMR1: ${quote.body.rtmr1}\n")
                sb.append("  RTMR2: ${quote.body.rtmr2}\n")
                sb.append("  RTMR3: ${quote.body.rtmr3}\n")

                quoteDetails = "Type: ${if (quote.header.teeType == 0x81) "TDX" else "SGX"}\n" +
                        "MRTD: ${quote.body.mrtd}\n" +
                        "RTMR0: ${quote.body.rtmr0}\n" +
                        "RTMR1: ${quote.body.rtmr1}\n" +
                        "RTMR2: ${quote.body.rtmr2}\n" +
                        "RTMR3: ${quote.body.rtmr3}"
            } catch (e: Exception) {
                sb.append("  Failed to parse quote: ${e.message}\n")
                isSecure = false
            }
        } else {
            sb.append("\n=== Intel Quote ===\n")
            sb.append("Intel Quote Missing.\n")
            isSecure = false
        }

        return TeeVerificationResult(isSecure, sb.toString(), nvidiaDetails, quoteDetails)
    }

    /**
     * Decode JWT payload (middle section between dots)
     */
    private fun decodeJwtPayload(jwt: String): JSONObject? {
        return try {
            val parts = jwt.split(".")
            if (parts.size >= 2) {
                val payload = String(Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP))
                JSONObject(payload)
            } else {
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Format JWT payload for display
     */
    private fun formatJwtPayload(payload: JSONObject): String {
        val sb = StringBuilder()
        val keys = payload.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = payload.get(key)

            // Format nested objects nicely
            if (value is JSONObject) {
                sb.append("  $key:\n")
                val nestedKeys = value.keys()
                while (nestedKeys.hasNext()) {
                    val nestedKey = nestedKeys.next()
                    val nestedValue = value.get(nestedKey)
                    if (nestedValue is JSONArray) {
                        sb.append("    $nestedKey: ${nestedValue.toString()}\n")
                    } else {
                        sb.append("    $nestedKey: $nestedValue\n")
                    }
                }
            } else if (value is JSONArray) {
                sb.append("  $key: ${value.toString()}\n")
            } else {
                sb.append("  $key: $value\n")
            }
        }
        return sb.toString()
    }

    fun verify(attestationReport: JSONObject): TeeVerificationResult {
        val sb = StringBuilder()
        var isSecure = true

        // 1. Verify Nvidia Payload
        var nvidiaPayloadJson = attestationReport.optJSONObject("nvidia_payload")
        if (nvidiaPayloadJson == null) {
            val nvidiaPayloadStr = attestationReport.optString("nvidia_payload")
            if (nvidiaPayloadStr.isNotEmpty()) {
                try {
                    nvidiaPayloadJson = JSONObject(nvidiaPayloadStr)
                } catch (e: Exception) {
                    sb.append("  Failed to parse nvidia_payload string: ${e.message}\n")
                    isSecure = false
                }
            }
        }
        var nvidiaDetails = ""
        if (nvidiaPayloadJson != null) {
            sb.append("Nvidia Payload Found:\n")
            val evidenceList = nvidiaPayloadJson.optJSONArray("evidence_list")
            if (evidenceList != null && evidenceList.length() > 0) {
                for (i in 0 until evidenceList.length()) {
                    val evidence = evidenceList.getJSONObject(i)
                    val jwt = evidence.optString("evidence")
                    if (jwt.isNotEmpty()) {
                        try {
                            val parts = jwt.split(".")
                            if (parts.size >= 2) {
                                val payload = String(Base64.decode(parts[1], Base64.URL_SAFE))
                                val json = JSONObject(payload)
                                sb.append("  GPU-$i: ${json.toString(2)}\n")
                                nvidiaDetails += "GPU-$i: ${json.toString(2)}\n"
                            }
                        } catch (e: Exception) {
                            sb.append("  GPU-$i: Failed to parse JWT\n")
                            isSecure = false
                        }
                    }
                }
            } else {
                sb.append("  No evidence found.\n")
                isSecure = false
            }
        } else {
            sb.append("Nvidia Payload Missing.\n")
            isSecure = false
        }

        // 2. Verify Intel Quote
        val intelQuoteHex = attestationReport.optString("intel_quote")
        var quoteDetails = ""
        if (intelQuoteHex.isNotEmpty()) {
            sb.append("\nIntel Quote Found:\n")
            try {
                val quoteBytes = hexStringToByteArray(intelQuoteHex)
                val quote = QuoteParser.parse(quoteBytes)
                sb.append("  Type: ${if (quote.header.teeType == 0x81) "TDX" else "SGX"}\n")
                sb.append("  RTMR0: ${quote.body.rtmr0}\n")
                sb.append("  RTMR1: ${quote.body.rtmr1}\n")
                sb.append("  RTMR2: ${quote.body.rtmr2}\n")
                sb.append("  RTMR3: ${quote.body.rtmr3}\n")
                sb.append("  MRTD: ${quote.body.mrtd}\n")
                
                quoteDetails = "Type: ${if (quote.header.teeType == 0x81) "TDX" else "SGX"}\n" +
                        "RTMR0: ${quote.body.rtmr0}\n" +
                        "RTMR1: ${quote.body.rtmr1}\n" +
                        "RTMR2: ${quote.body.rtmr2}\n" +
                        "RTMR3: ${quote.body.rtmr3}\n" +
                        "MRTD: ${quote.body.mrtd}"

            } catch (e: Exception) {
                sb.append("  Failed to parse quote: ${e.message}\n")
                isSecure = false
            }
        } else {
            sb.append("\nIntel Quote Missing.\n")
            isSecure = false
        }

        return TeeVerificationResult(isSecure, sb.toString(), nvidiaDetails, quoteDetails)
    }

    internal fun hexStringToByteArray(s: String): ByteArray {
        val len = s.length
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            if (i + 1 < len) {
                data[i / 2] = ((Character.digit(s[i], 16) shl 4) + Character.digit(s[i + 1], 16)).toByte()
            }
            i += 2
        }
        return data
    }
}

object QuoteParser {
    data class Header(
        val version: Short,
        val attestationKeyType: Short,
        val teeType: Int,
        val qeSvn: Short,
        val pceSvn: Short,
        val qeVendorId: ByteArray,
        val userData: ByteArray
    )

    data class Body(
        val rtmr0: String,
        val rtmr1: String,
        val rtmr2: String,
        val rtmr3: String,
        val mrtd: String
    )
    
    data class Quote(val header: Header, val body: Body)

    fun parse(data: ByteArray): Quote {
        val buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)

        // Header (48 bytes)
        val version = buffer.short
        val attestationKeyType = buffer.short
        val teeType = buffer.int
        val qeSvn = buffer.short
        val pceSvn = buffer.short
        val qeVendorId = ByteArray(16)
        buffer.get(qeVendorId)
        val userData = ByteArray(20)
        buffer.get(userData)

        val header = Header(version, attestationKeyType, teeType, qeSvn, pceSvn, qeVendorId, userData)

        // Body
        // For TDX (teeType == 0x81), we expect TD Report
        // Based on quote.rs:
        // Header is 48 bytes.
        // Then comes the Report.
        // For TDX 1.0 (TDReport10), it starts with:
        // tee_tcb_svn (16)
        // mr_seam (48)
        // mr_signer_seam (48)
        // seam_attributes (8)
        // td_attributes (8)
        // xfam (8)
        // mr_td (48)
        // mr_config_id (48)
        // mr_owner (48)
        // mr_owner_config (48)
        // rt_mr0 (48)
        // rt_mr1 (48)
        // rt_mr2 (48)
        // rt_mr3 (48)
        // report_data (64)
        
        // We need to skip to rt_mr0.
        // 16 + 48 + 48 + 8 + 8 + 8 = 136 bytes to reach mr_td
        // mr_td is 48 bytes.
        // 136 + 48 + 48 + 48 + 48 = 328 bytes to reach rt_mr0
        
        // Let's verify offsets.
        // Header: 48 bytes.
        // TDReport10 start at 48.
        
        // tee_tcb_svn: 16
        // mr_seam: 48
        // mr_signer_seam: 48
        // seam_attributes: 8
        // td_attributes: 8
        // xfam: 8
        // mr_td: 48 (This is MRTD)
        // mr_config_id: 48
        // mr_owner: 48
        // mr_owner_config: 48
        // rt_mr0: 48
        // rt_mr1: 48
        // rt_mr2: 48
        // rt_mr3: 48
        
        val mrtdOffset = 48 + 16 + 48 + 48 + 8 + 8 + 8
        val rtmr0Offset = mrtdOffset + 48 + 48 + 48 + 48
        
        // Read MRTD
        val mrtd = ByteArray(48)
        buffer.position(mrtdOffset)
        buffer.get(mrtd)
        
        // Read RTMRs
        val rtmr0 = ByteArray(48)
        buffer.position(rtmr0Offset)
        buffer.get(rtmr0)
        
        val rtmr1 = ByteArray(48)
        buffer.get(rtmr1)
        
        val rtmr2 = ByteArray(48)
        buffer.get(rtmr2)
        
        val rtmr3 = ByteArray(48)
        buffer.get(rtmr3)

        return Quote(
            header,
            Body(
                toHex(rtmr0),
                toHex(rtmr1),
                toHex(rtmr2),
                toHex(rtmr3),
                toHex(mrtd)
            )
        )
    }

    private fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder()
        for (b in bytes) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }
}
