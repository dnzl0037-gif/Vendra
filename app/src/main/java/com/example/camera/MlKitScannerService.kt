package com.example.camera

import android.graphics.Bitmap
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * 100% on-device ML Kit OCR and Barcode scanning service.
 * Never transmits receipts, product photos, or barcodes off the device.
 */
object MlKitScannerService {
    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val barcodeScanner by lazy {
        BarcodeScanning.getClient()
    }

    suspend fun recognizeText(bitmap: Bitmap): Result<String> = suspendCancellableCoroutine { cont ->
        val input = InputImage.fromBitmap(bitmap, 0)
        textRecognizer.process(input)
            .addOnSuccessListener { visionText ->
                if (cont.isActive) cont.resume(Result.success(visionText.text))
            }
            .addOnFailureListener { e ->
                if (cont.isActive) cont.resume(Result.failure(e))
            }
    }

    suspend fun scanBarcodes(bitmap: Bitmap): Result<List<String>> = suspendCancellableCoroutine { cont ->
        val input = InputImage.fromBitmap(bitmap, 0)
        barcodeScanner.process(input)
            .addOnSuccessListener { list ->
                val values = list.mapNotNull { it.rawValue?.trim() }.filter { it.isNotEmpty() }.distinct()
                if (cont.isActive) cont.resume(Result.success(values))
            }
            .addOnFailureListener { e ->
                if (cont.isActive) cont.resume(Result.failure(e))
            }
    }

    fun scanInputImageBarcode(
        image: InputImage,
        onFound: (String) -> Unit,
        onComplete: () -> Unit,
    ) {
        barcodeScanner.process(image)
            .addOnSuccessListener { barcodes ->
                val value = barcodes.firstNotNullOfOrNull { it.rawValue?.trim()?.takeIf { v -> v.isNotEmpty() } }
                if (value != null) onFound(value)
            }
            .addOnCompleteListener { onComplete() }
    }
}
