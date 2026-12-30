package com.ambatukamera

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer

/** Membuat Motion Photo (format Google): JPEG + klip MP4 pendek dalam satu file. */
object LivePhoto {
    /** Potong video mulai dari keyframe sebelum [startUs] sampai akhir. */
    fun trim(source: File, target: File, startUs: Long) {
        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(source.path)
        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
        retriever.release()

        val extractor = MediaExtractor()
        extractor.setDataSource(source.path)
        val muxer = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            muxer.setOrientationHint(rotation)
            val tracks = HashMap<Int, Int>()
            for (i in 0 until extractor.trackCount) {
                tracks[i] = muxer.addTrack(extractor.getTrackFormat(i))
                extractor.selectTrack(i)
            }
            muxer.start()
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val buffer = ByteBuffer.allocate(8 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var base = -1L
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                if (base < 0) base = extractor.sampleTime
                val key = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                    MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                info.set(0, size, (extractor.sampleTime - base).coerceAtLeast(0), key)
                muxer.writeSampleData(tracks.getValue(extractor.sampleTrackIndex), buffer, info)
                extractor.advance()
            }
            muxer.stop()
        } finally {
            muxer.release()
            extractor.release()
        }
    }

    fun write(jpeg: File, video: File, out: OutputStream) {
        val image = jpeg.readBytes()
        val xmp = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" xmlns:Container="http://ns.google.com/photos/1.0/container/" xmlns:Item="http://ns.google.com/photos/1.0/container/item/" GCamera:MotionPhoto="1" GCamera:MotionPhotoVersion="1" GCamera:MotionPhotoPresentationTimestampUs="1500000"><Container:Directory><rdf:Seq><rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/></rdf:li><rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="${video.length()}" Item:Padding="0"/></rdf:li></rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>"""
        val payload = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray() + xmp.toByteArray()
        // Sisipkan XMP setelah segmen APP0/APP1 (EXIF) yang sudah ada.
        var at = 2
        while (at + 4 < image.size && image[at] == 0xFF.toByte() &&
            (image[at + 1] == 0xE0.toByte() || image[at + 1] == 0xE1.toByte())) {
            at += 2 + ((image[at + 2].toInt() and 0xFF) shl 8 or (image[at + 3].toInt() and 0xFF))
        }
        val length = payload.size + 2
        out.write(image, 0, at)
        out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()))
        out.write(payload)
        out.write(image, at, image.size - at)
        video.inputStream().use { it.copyTo(out) }
    }
}
