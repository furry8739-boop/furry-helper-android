package com.verba.helper.service

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import com.verba.helper.model.RecordedClip
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FrapsRecorder(private val context: Context) {

    private var projection: MediaProjection? = null
    private var recorder: MediaRecorder? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var outputPfd: ParcelFileDescriptor? = null
    private var pendingUri: Uri? = null

    var isRecording: Boolean = false
        private set
    var startedAtMs: Long = 0L
        private set

    fun start(
        resultCode: Int,
        data: Intent,
        fps: Int,
        bitrateMbps: Int,
        recordMic: Boolean
    ): Result<Unit> {
        if (isRecording) return Result.success(Unit)
        return try {
            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val proj = mgr.getMediaProjection(resultCode, data)
                ?: return Result.failure(IllegalStateException("Не вдалося отримати доступ до запису екрана"))
            projection = proj

            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            // Make sure width & height are even and capped reasonably for mobile performance
            var width = metrics.widthPixels
            var height = metrics.heightPixels
            val maxDim = 1280
            if (maxOf(width, height) > maxDim) {
                val ratio = maxDim.toFloat() / maxOf(width, height).toFloat()
                width = (width * ratio).toInt()
                height = (height * ratio).toInt()
            }
            width = (width / 2) * 2
            height = (height / 2) * 2
            val density = metrics.densityDpi

            val fileName = "VerbaFraps_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.mp4"
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            if (recordMic) {
                mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            mr.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/VerbaHelper")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Не вдалося створити файл відео")
                pendingUri = uri
                outputPfd = context.contentResolver.openFileDescriptor(uri, "rw")
                mr.setOutputFile(outputPfd!!.fileDescriptor)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "VerbaHelper"
                ).apply { mkdirs() }
                mr.setOutputFile(File(dir, fileName).absolutePath)
            }

            mr.setVideoSize(width, height)
            mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (recordMic) {
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                mr.setAudioEncodingBitRate(128_000)
                mr.setAudioSamplingRate(44_100)
            }
            mr.setVideoEncodingBitRate(bitrateMbps * 1_000_000)
            mr.setVideoFrameRate(fps)
            mr.prepare()

            virtualDisplay = proj.createVirtualDisplay(
                "VerbaFrapsDisplay",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                mr.surface,
                null,
                null
            )

            mr.start()
            recorder = mr
            startedAtMs = System.currentTimeMillis()
            isRecording = true
            Result.success(Unit)
        } catch (ex: Exception) {
            cleanup()
            Result.failure(ex)
        }
    }

    fun stop(): String? {
        if (!isRecording) return null
        isRecording = false
        try {
            recorder?.stop()
        } catch (_: Exception) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            pendingUri?.let { uri ->
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    context.contentResolver.update(uri, values, null, null)
                } catch (_: Exception) {
                }
            }
        }
        val saved = pendingUri?.toString()
        cleanup()
        return saved
    }

    private fun cleanup() {
        try { recorder?.reset() } catch (_: Exception) {}
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { outputPfd?.close() } catch (_: Exception) {}
        outputPfd = null
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        pendingUri = null
    }

    companion object {
        fun listClips(context: Context): List<RecordedClip> {
            val result = mutableListOf<RecordedClip>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val proj = arrayOf(
                    MediaStore.Video.Media._ID,
                    MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.SIZE,
                    MediaStore.Video.Media.DATE_ADDED
                )
                val sel = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
                val args = arrayOf("%VerbaHelper%")
                context.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    proj,
                    sel,
                    args,
                    "${MediaStore.Video.Media.DATE_ADDED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString())
                        result.add(
                            RecordedClip(
                                name = cursor.getString(nameCol) ?: "video.mp4",
                                uriString = uri.toString(),
                                sizeBytes = cursor.getLong(sizeCol),
                                dateAddedSec = cursor.getLong(dateCol)
                            )
                        )
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "VerbaHelper"
                )
                dir.listFiles()?.filter { it.extension.equals("mp4", ignoreCase = true) }
                    ?.sortedByDescending { it.lastModified() }
                    ?.forEach { f ->
                        result.add(
                            RecordedClip(
                                name = f.name,
                                uriString = Uri.fromFile(f).toString(),
                                sizeBytes = f.length(),
                                dateAddedSec = f.lastModified() / 1000L
                            )
                        )
                    }
            }
            return result
        }
    }
}
