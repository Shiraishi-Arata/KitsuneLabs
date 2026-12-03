package com.arata.kitsunelabs.launcher.recorder

import android.media.MediaCodec
import android.media.MediaCodecInfo
import java.nio.ByteBuffer

/* native が作る NV12 を、encoder が公開する plane layout へ写す。 */
internal object YuvFrameWriter {
    fun selectColorFormat(colorFormats: IntArray): Int? {
        var flexible = false
        for (format in colorFormats) {
            if (format == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) {
                return format
            }
            if (format == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible) {
                flexible = true
            }
        }
        return if (flexible) {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        } else {
            null
        }
    }

    fun write(
        codec: MediaCodec,
        index: Int,
        frame: ByteArray,
        width: Int,
        height: Int,
    ) {
        checkFrame(frame, width, height)
        val image = checkNotNull(codec.getInputImage(index)) {
            "Encoder returned a null input image"
        }
        val planes = image.planes
        check(planes.size >= 3) { "YUV420 input image has ${planes.size} planes" }

        val chromaWidth = width / 2
        val chromaHeight = height / 2
        val uvOffset = width * height
        copyPlane(planes[0].buffer, planes[0].rowStride, planes[0].pixelStride,
            frame, 0, width, 1, width, height)
        copyPlane(planes[1].buffer, planes[1].rowStride, planes[1].pixelStride,
            frame, uvOffset, width, 2, chromaWidth, chromaHeight)
        copyPlane(planes[2].buffer, planes[2].rowStride, planes[2].pixelStride,
            frame, uvOffset + 1, width, 2, chromaWidth, chromaHeight)
    }

    fun writePacked(
        codec: MediaCodec,
        index: Int,
        frame: ByteArray,
        width: Int,
        height: Int,
        stride: Int,
        sliceHeight: Int,
    ): Int {
        checkFrame(frame, width, height)
        require(stride >= width && stride % 2 == 0)
        require(sliceHeight >= height && sliceHeight % 2 == 0)
        val output = checkNotNull(codec.getInputBuffer(index)) {
            "Encoder returned a null input buffer"
        }
        val uvOutputOffset = stride * sliceHeight
        val required = uvOutputOffset + stride * (sliceHeight / 2)
        output.clear()
        require(required <= output.capacity()) {
            "Encoder input buffer is too small: $required > ${output.capacity()}"
        }

        copyPackedRows(output, frame, 0, 0, width, height, stride)
        copyPackedRows(output, frame, width * height, uvOutputOffset,
            width, height / 2, stride)
        output.position(0)
        return required
    }

    private fun checkFrame(frame: ByteArray, width: Int, height: Int) {
        require(width >= 2 && height >= 2 && width % 2 == 0 && height % 2 == 0)
        require(frame.size.toLong() == width.toLong() * height * 3 / 2) {
            "Invalid NV12 frame size: ${frame.size} for ${width}x$height"
        }
    }

    private fun copyPackedRows(
        output: ByteBuffer,
        frame: ByteArray,
        inputOffset: Int,
        outputOffset: Int,
        rowBytes: Int,
        rows: Int,
        outputStride: Int,
    ) {
        for (row in 0 until rows) {
            output.position(outputOffset + row * outputStride)
            output.put(frame, inputOffset + row * rowBytes, rowBytes)
        }
    }

    private fun copyPlane(
        output: ByteBuffer,
        outputRowStride: Int,
        outputPixelStride: Int,
        frame: ByteArray,
        inputOffset: Int,
        inputRowStride: Int,
        inputPixelStride: Int,
        planeWidth: Int,
        planeHeight: Int,
    ) {
        val base = output.position()
        val required = base.toLong() + (planeHeight - 1).toLong() * outputRowStride +
            (planeWidth - 1).toLong() * outputPixelStride + 1
        require(required <= output.limit()) {
            "Encoder plane is too small: $required > ${output.limit()}"
        }

        for (row in 0 until planeHeight) {
            val inputRow = inputOffset + row * inputRowStride
            val outputRow = base + row * outputRowStride
            if (outputPixelStride == 1 && inputPixelStride == 1) {
                output.position(outputRow)
                output.put(frame, inputRow, planeWidth)
            } else {
                for (column in 0 until planeWidth) {
                    output.put(
                        outputRow + column * outputPixelStride,
                        frame[inputRow + column * inputPixelStride]
                    )
                }
            }
        }
        output.position(base)
    }
}
