@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem.feature.timetable

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.uikit.LocalUIViewController
import kotlin.coroutines.resume
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIModalPresentationFullScreen
import platform.darwin.NSObject
import platform.posix.memcpy

@Composable
internal actual fun rememberHomeworkPhotoPicker(
    limit: Int,
    onResult: (photos: List<String>, failed: Boolean) -> Unit
): () -> Unit {
    val host = LocalUIViewController.current
    val scope = rememberCoroutineScope()
    val report by rememberUpdatedState(onResult)
    // PHPicker держит delegate слабой ссылкой.
    val delegate = remember(host) {
        HomeworkPhotoDelegate { results ->
            scope.launch {
                val photos = withContext(Dispatchers.Default) {
                    results.mapNotNull { result -> result.loadImage()?.compressedPhoto() }
                }
                report(photos, photos.size != results.size)
            }
        }
    }
    DisposableEffect(delegate) { onDispose { delegate.dismiss() } }
    return {
        val configuration = PHPickerConfiguration().apply {
            filter = PHPickerFilter.imagesFilter
            selectionLimit = limit.toLong()
        }
        val picker = PHPickerViewController(configuration = configuration)
        picker.modalPresentationStyle = UIModalPresentationFullScreen
        picker.delegate = delegate
        delegate.active = picker
        (host.presentedViewController ?: host).presentViewController(picker, animated = true, completion = null)
    }
}

private class HomeworkPhotoDelegate(
    private val done: (List<PHPickerResult>) -> Unit
) : NSObject(), PHPickerViewControllerDelegateProtocol {
    var active: PHPickerViewController? = null

    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        if (picker != active) return
        dismiss()
        done(didFinishPicking.filterIsInstance<PHPickerResult>())
    }

    fun dismiss() {
        active?.dismissViewControllerAnimated(true, null)
        active = null
    }
}

private suspend fun PHPickerResult.loadImage(): NSData? = suspendCancellableCoroutine { continuation ->
    val progress = itemProvider.loadDataRepresentationForTypeIdentifier("public.image") { data, _ ->
        if (continuation.isActive) continuation.resume(data)
    }
    continuation.invokeOnCancellation { progress.cancel() }
}

private fun NSData.compressedPhoto(): String? {
    val original = UIImage.imageWithData(this) ?: return null
    var scaled: UIImage? = null
    var lastEdge = 0
    return encodeHomeworkPhoto { edge, quality ->
        if (edge != lastEdge) {
            scaled = original.imageByPreparingThumbnailOfSize(CGSizeMake(edge.toDouble(), edge.toDouble()))
            lastEdge = edge
        }
        val image = scaled ?: return@encodeHomeworkPhoto null
        val data = UIImageJPEGRepresentation(image, quality / 100.0) ?: return@encodeHomeworkPhoto null
        if (data.length == 0uL) return@encodeHomeworkPhoto null
        ByteArray(data.length.toInt()).also { bytes ->
            bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        }
    }
}
