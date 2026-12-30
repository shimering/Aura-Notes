package com.auranotes.android.feature.tools

import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.Stroke
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Offline vector-stroke handwriting OCR using Google ML Kit Digital Ink Recognition.
 * Feeds raw S-Pen / touch stroke vectors `(x, y, t)` directly to ML Kit for far higher
 * accuracy than bitmap Tesseract OCR, supporting English (`en-US`) and Arabic (`ar`).
 */
object DigitalInkOcrEngine {

    suspend fun recognizeStrokes(
        strokes: List<Stroke>,
        languageTag: String = "en-US"
    ): Result<String> = withContext(Dispatchers.Default) {
        runCatching {
            val inkStrokes = strokes.filter { it.tool == PenTool.FOUNTAIN || it.tool == PenTool.PEN }
            require(inkStrokes.isNotEmpty()) { "Draw handwriting strokes on the page first." }

            val modelId = DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag)
                ?: error("Unsupported handwriting OCR language: $languageTag")
            val model = DigitalInkRecognitionModel.builder(modelId).build()
            val modelManager = RemoteModelManager.getInstance()

            val downloaded = modelManager.isModelDownloaded(model).await()
            if (!downloaded) {
                modelManager.download(model, DownloadConditions.Builder().build()).await()
            }

            val inkBuilder = Ink.builder()
            var syntheticTime = 1000L
            for (stroke in inkStrokes) {
                if (stroke.points.isEmpty()) continue
                val strokeBuilder = Ink.Stroke.builder()
                for (pt in stroke.points) {
                    val t = if (pt.time > 0L) pt.time else syntheticTime
                    syntheticTime = maxOf(syntheticTime + 8L, t + 8L)
                    strokeBuilder.addPoint(Ink.Point.create(pt.x.toFloat(), pt.y.toFloat(), t))
                }
                inkBuilder.addStroke(strokeBuilder.build())
                syntheticTime += 120L
            }

            val recognizer = DigitalInkRecognition.getClient(
                DigitalInkRecognizerOptions.builder(model).build()
            )
            try {
                val result = recognizer.recognize(inkBuilder.build()).await()
                val text = result.candidates.firstOrNull()?.text?.trim().orEmpty()
                if (text.isEmpty()) error("No readable handwriting was recognized.")
                text
            } finally {
                recognizer.close()
            }
        }
    }
}
