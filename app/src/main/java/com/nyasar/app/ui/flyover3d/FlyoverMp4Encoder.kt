package com.nyasar.app.ui.flyover3d

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Base64
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue

/**
 * Encode frame JPEG (dari kanvas WebView) menjadi MP4 H.264 tanpa rekam layar.
 *
 * Frame dikirim JS lewat `Android.onExportFrame(dataUrl)`; tiap frame didekode
 * ke Bitmap, diunggah sebagai tekstur OpenGL, digambar ke Surface milik
 * MediaCodec (EGL `EGL_RECORDABLE_ANDROID`), lalu di-encode dan ditulis oleh
 * MediaMuxer. Waktu tiap frame (PTS) diatur dengan
 * `eglPresentationTimeANDROID`, jadi video 30 fps tetap stabil walau HP
 * menggambar lebih lambat atau lebih cepat dari waktu nyata.
 *
 * Semua pekerjaan GPU/encoder berjalan di satu thread pekerja; [queueDataUrl]
 * memakai antrean kecil (4 frame) supaya JS ikut menunggu bila encoder
 * tertinggal.
 */
class FlyoverMp4Encoder(
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val outFile: File,
    private val onDone: (File) -> Unit,
    private val onError: (String) -> Unit
) {

    private sealed class Msg {
        class Frame(val jpeg: ByteArray) : Msg()
        object End : Msg()
    }

    private val queue = LinkedBlockingQueue<Msg>(4)
    @Volatile private var aborted = false
    @Volatile private var silent = false

    private val worker = Thread({ runWorker() }, "flyover-encoder")

    fun start() {
        worker.start()
    }

    /** Terima data URL `data:image/jpeg;base64,...` dari JS lalu antrekan. */
    fun queueDataUrl(dataUrl: String) {
        if (aborted || dataUrl.isEmpty()) return
        val bytes = try {
            val comma = dataUrl.indexOf(',')
            val b64 = if (comma >= 0) dataUrl.substring(comma + 1) else dataUrl
            Base64.decode(b64, Base64.DEFAULT)
        } catch (t: Throwable) {
            Log.w(TAG, "frame base64 tidak valid: ${t.message}")
            return
        }
        try {
            queue.put(Msg.Frame(bytes))
        } catch (e: InterruptedException) {
            aborted = true
        }
    }

    /** Semua frame sudah dikirim; encoder menutup file dan memanggil [onDone]. */
    fun finish() {
        if (aborted) return
        try {
            queue.put(Msg.End)
        } catch (e: InterruptedException) {
            aborted = true
        }
    }

    /** Batalkan tanpa memanggil callback; file setengah jadi dihapus. */
    fun abort() {
        if (aborted) return
        aborted = true
        silent = true
        queue.clear()
        queue.offer(Msg.End)
    }

    private fun bitrate(): Int {
        // Sekitar 6 Mbps untuk 720x1280, naik-turun sesuai jumlah piksel.
        return (width.toLong() * height.toLong() * 6.5 / 1000.0).toInt()
            .coerceIn(2_000_000, 12_000_000)
    }

    private fun runWorker() {
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        var muxStarted = false
        var ok = false
        var errMsg = ""

        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
            format.setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate())
            format.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec = enc
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = enc.createInputSurface()
            enc.start()

            val mux = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux

            // --- EGL: window surface dari Surface milik MediaCodec ---
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) throw IllegalStateException("egl_display")
            val ver = IntArray(2)
            if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) {
                throw IllegalStateException("egl_initialize")
            }
            val cfgAttrs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfig = IntArray(1)
            if (!EGL14.eglChooseConfig(display, cfgAttrs, 0, configs, 0, 1, numConfig, 0) ||
                numConfig[0] <= 0 || configs[0] == null
            ) {
                throw IllegalStateException("egl_config")
            }
            val ctxAttrs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(
                display, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttrs, 0
            )
            if (context == EGL14.EGL_NO_CONTEXT) throw IllegalStateException("egl_context")
            val surfAttrs = intArrayOf(EGL14.EGL_NONE)
            surface = EGL14.eglCreateWindowSurface(display, configs[0], inputSurface, surfAttrs, 0)
            if (surface == EGL14.EGL_NO_SURFACE) throw IllegalStateException("egl_surface")
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                throw IllegalStateException("egl_make_current")
            }

            // --- Program GL: satu quad bertekstur ---
            val vs = loadShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
            val fs = loadShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
            val program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, vs)
            GLES20.glAttachShader(program, fs)
            GLES20.glLinkProgram(program)
            val linkOk = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkOk, 0)
            if (linkOk[0] == 0) {
                val log = GLES20.glGetProgramInfoLog(program) ?: ""
                GLES20.glDeleteProgram(program)
                throw IllegalStateException("link: $log")
            }
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            GLES20.glUseProgram(program)
            val aPos = GLES20.glGetAttribLocation(program, "aPos")
            val aTex = GLES20.glGetAttribLocation(program, "aTex")
            val uTex = GLES20.glGetUniformLocation(program, "uTex")
            val vb = ByteBuffer.allocateDirect(VERTS.size * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer()
            vb.put(VERTS)
            vb.position(0)
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, vb)
            vb.position(2)
            GLES20.glEnableVertexAttribArray(aTex)
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, vb)
            GLES20.glUniform1i(uTex, 0)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_BLEND)

            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
            GLES20.glTexParameteri(
                GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR
            )
            GLES20.glTexParameteri(
                GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR
            )
            GLES20.glTexParameteri(
                GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE
            )
            GLES20.glTexParameteri(
                GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE
            )

            // --- Drain output encoder ---
            val info = MediaCodec.BufferInfo()
            var track = -1
            fun drain(end: Boolean): Boolean {
                var sawEos = false
                while (true) {
                    val outIdx = enc.dequeueOutputBuffer(info, if (end) 10_000L else 0L)
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxStarted) {
                            track = mux.addTrack(enc.outputFormat)
                            mux.start()
                            muxStarted = true
                        }
                        continue
                    }
                    if (outIdx < 0) continue
                    val buf = enc.getOutputBuffer(outIdx)
                    if (buf != null) {
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            info.size = 0
                        }
                        if (info.size > 0 && muxStarted) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            mux.writeSampleData(track, buf, info)
                        }
                    }
                    enc.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        sawEos = true
                        break
                    }
                    if (end) continue
                    break
                }
                return sawEos
            }

            var frameIdx = 0
            var prev: Bitmap? = null
            var eos = false
            GLES20.glViewport(0, 0, width, height)
            while (!eos) {
                val msg = queue.take()
                if (aborted) break
                when (msg) {
                    is Msg.Frame -> {
                        val bmp = try {
                            BitmapFactory.decodeByteArray(msg.jpeg, 0, msg.jpeg.size)
                        } catch (t: Throwable) {
                            null
                        }
                        if (bmp != null) {
                            prev?.recycle()
                            prev = bmp
                        }
                        val b = prev ?: throw IllegalStateException("decode_failed")
                        GLES20.glClearColor(0f, 0f, 0f, 1f)
                        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                        GLES20.glUseProgram(program)
                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
                        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
                        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                        EGLExt.eglPresentationTimeANDROID(
                            display, surface, frameIdx * 1_000_000_000L / fps
                        )
                        if (!EGL14.eglSwapBuffers(display, surface)) {
                            throw IllegalStateException("egl_swap")
                        }
                        frameIdx++
                        drain(false)
                    }
                    Msg.End -> {
                        enc.signalEndOfInputStream()
                        var guard = 0
                        while (!drain(true) && guard < 400) guard++
                        eos = true
                    }
                }
            }
            prev?.recycle()
            if (aborted) {
                errMsg = "aborted"
            } else if (frameIdx <= 0 || !muxStarted) {
                errMsg = "no_frames"
            } else {
                mux.stop()
                muxStarted = false
                ok = true
            }
        } catch (t: Throwable) {
            errMsg = t.message ?: t.javaClass.simpleName
            Log.w(TAG, "encoder error: $errMsg", t)
        } finally {
            if (muxStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching {
                if (display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(
                        display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
                    )
                    if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                    if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                    EGL14.eglTerminate(display)
                }
            }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            if (ok && outFile.length() > 0) {
                Log.i(TAG, "selesai: ${outFile.name} ${outFile.length()} byte")
                onDone(outFile)
            } else {
                runCatching { outFile.delete() }
                Log.w(TAG, "gagal: $errMsg")
                if (!silent) onError(errMsg.ifEmpty { "encode_failed" })
            }
        }
    }

    private fun loadShader(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(s) ?: ""
            GLES20.glDeleteShader(s)
            throw IllegalStateException("shader: $log")
        }
        return s
    }

    companion object {
        private const val TAG = "Flyover3D"
        private const val EGL_RECORDABLE_ANDROID = 0x3142

        private const val VERTEX_SHADER =
            "attribute vec4 aPos; attribute vec2 aTex; varying vec2 vTex;" +
                "void main(){ vTex = aTex; gl_Position = aPos; }"
        private const val FRAGMENT_SHADER =
            "precision mediump float; varying vec2 vTex; uniform sampler2D uTex;" +
                "void main(){ gl_FragColor = texture2D(uTex, vTex); }"

        // TL, BL, TR, BR (TRIANGLE_STRIP); koordinat tekstur v=0 di baris atas
        // Bitmap (GLUtils mengunggah baris pertama Bitmap ke v=0).
        private val VERTS = floatArrayOf(
            -1f, 1f, 0f, 0f,
            -1f, -1f, 0f, 1f,
            1f, 1f, 1f, 0f,
            1f, -1f, 1f, 1f
        )
    }
}
