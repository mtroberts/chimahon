package eu.kanade.tachiyomi.data.ocr

import android.graphics.Bitmap
import chimahon.ocr.EngineLine
import chimahon.ocr.Mokuro
import chimahon.ocr.MokuroPage
import chimahon.ocr.NormalizedBBox
import chimahon.ocr.OcrLanguage
import chimahon.ocr.WritingDirection
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.TimeUnit

internal fun mekuruOcrUrl(value: String) = value.trim().trimEnd('/').toHttpUrlOrNull()?.takeIf {
    it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
}?.let { if (it.pathSegments.lastOrNull() == "ocr") it else it.newBuilder().addPathSegment("ocr").build() }

private val mekuruJson = Json { ignoreUnknownKeys = true }
private val mekuruClient by lazy {
    Injekt.get<NetworkHelper>().client.newBuilder().readTimeout(2, TimeUnit.MINUTES).followRedirects(false).build()
}

internal suspend fun recognizeMekuruChunk(
    bitmap: Bitmap,
    language: OcrLanguage,
    prefs: DictionaryPreferences,
): List<EngineLine> = withContext(Dispatchers.IO) {
    val url = requireNotNull(mekuruOcrUrl(prefs.mekuruEndpoint().get())) { "Set the Mekuru server URL in OCR settings" }
    val image = bitmap.toJpegBytes(90).toRequestBody("image/jpeg".toMediaType())
    val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("image", "page.jpg", image).build()
    val request = Request.Builder().url(url).post(form).apply {
        val token = prefs.mekuruToken().get().trim()
        if (token.isNotEmpty()) header("Authorization", "Bearer $token")
    }.build()
    val page = mekuruClient.newCall(request).awaitSuccess().use {
        mekuruJson.decodeFromString<MokuroPage>(it.body.string())
    }
    require(page.imgWidth == bitmap.width && page.imgHeight == bitmap.height) { "Invalid Mekuru page dimensions" }
    Mokuro.convertMokuroBlocks(page).flatMap { block ->
        val direction = if (block.vertical) WritingDirection.TTB else WritingDirection.LTR
        block.lines.mapIndexed { index, text ->
            val line = block.lineGeometries?.getOrNull(index)
            val box = NormalizedBBox(
                (line?.xmin ?: block.xmin).toDouble(), (line?.ymin ?: block.ymin).toDouble(),
                (line?.xmax ?: block.xmax).toDouble(), (line?.ymax ?: block.ymax).toDouble(),
            )
            EngineLine(text, box, direction, language)
        }
    }
}
