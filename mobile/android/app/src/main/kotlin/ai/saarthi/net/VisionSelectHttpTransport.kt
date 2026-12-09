package ai.saarthi.net

import ai.saarthi.perception.ScreenshotRedactor
import ai.saarthi.perception.VisionSelectPayload
import ai.saarthi.perception.VisionSelectProtocol
import ai.saarthi.perception.VisionSelectReply
import ai.saarthi.perception.VisionSelectTransport
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Base64
import java.io.ByteArrayOutputStream

/**
 * Visual intelligence Phase 3 — sends an already-redacted crop to POST /v1/sessions/{id}/vision/select.
 *
 * Draws numbered mark boxes, encodes JPEG (quality steps down until ≤ [maxBytes]; if it never fits,
 * nothing is sent). Bytes live only in memory for this call. Blocking: worker thread only.
 */
class VisionSelectHttpTransport(
    private val backend: BackendClient,
    private val sessionId: String,
    private val maxBytes: Int = 300_000,
) : VisionSelectTransport {

    override fun select(payload: VisionSelectPayload): VisionSelectReply? {
        val jpeg = encode(payload.crop) ?: return null
        val body = VisionSelectProtocol.requestJson(payload, Base64.encodeToString(jpeg, Base64.NO_WRAP))
        val resp = backend.visionSelectBlocking(sessionId, body) ?: return null
        return VisionSelectProtocol.parseReply(resp)
    }

    private fun encode(crop: ScreenshotRedactor.Result.Redacted): ByteArray? {
        val bmp = Bitmap.createBitmap(crop.argb, crop.width, crop.height, Bitmap.Config.ARGB_8888)
            .copy(Bitmap.Config.ARGB_8888, true)
        try {
            val canvas = Canvas(bmp)
            val box = Paint().apply { color = Color.parseColor("#D49B28"); style = Paint.Style.STROKE; strokeWidth = 3f }
            val tag = Paint().apply { color = Color.parseColor("#D49B28"); style = Paint.Style.FILL }
            val text = Paint().apply { color = Color.BLACK; textSize = 20f; isFakeBoldText = true; isAntiAlias = true }
            for (m in crop.marks) {
                val b = m.boxInCrop
                canvas.drawRect(b.left, b.top, b.right, b.bottom, box)
                canvas.drawRect(b.left, b.top, b.left + 30f, b.top + 26f, tag)
                canvas.drawText(m.number.toString(), b.left + 5f, b.top + 20f, text)
            }
            for (q in intArrayOf(80, 65, 50, 40)) {
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, q, out)
                if (out.size() <= maxBytes) return out.toByteArray()
            }
            return null
        } finally {
            bmp.recycle()
        }
    }
}
