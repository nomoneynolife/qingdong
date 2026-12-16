package com.qingdong.fit;

import android.graphics.Bitmap;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.view.Surface;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * 把 {@link RouteVideoRenderer} 的逐帧画面编码成 H.264 MP4（无音轨）。
 * 使用 MediaCodec 的 Surface 输入 + OpenGL ES 纹理上传，避免逐像素转换 YUV，导出速度较快。
 */
public final class RouteVideoExporter {
    public static final int FPS = 25;
    private static final int BIT_RATE = 3_000_000;
    // EGL_RECORDABLE_ANDROID（EGL14 未提供常量），编码器 Surface 必须用可录制配置。
    private static final int EGL_RECORDABLE_ANDROID = 0x3142;

    public interface Callback {
        void onProgress(int percent);
        boolean isCancelled();
    }

    public static final class CancelledException extends Exception {
        public CancelledException() {
            super("cancelled");
        }
    }

    private RouteVideoExporter() {}

    public static void export(File output, RouteVideoRenderer renderer, long videoDurationMs,
                              long renderSpanMs, Callback callback) throws Exception {
        if (output == null) throw new IllegalArgumentException("output is null");
        if (videoDurationMs <= 0) videoDurationMs = 1000L;
        if (renderSpanMs <= 0) renderSpanMs = videoDurationMs;
        if (output.exists()) output.delete();
        File parent = output.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();

        MediaFormat format = MediaFormat.createVideoFormat("video/avc",
                RouteVideoRenderer.WIDTH, RouteVideoRenderer.HEIGHT);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

        String codecName = new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format);

        MediaCodec codec = null;
        Surface inputSurface = null;
        MediaMuxer muxer = null;
        EglEnv egl = null;
        MuxState state = null;
        boolean success = false;
        try {
            codec = codecName != null
                    ? MediaCodec.createByCodecName(codecName)
                    : MediaCodec.createEncoderByType("video/avc");
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            inputSurface = codec.createInputSurface();
            codec.start();

            muxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            state = new MuxState(muxer);
            egl = new EglEnv(inputSurface);

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int totalFrames = (int) Math.max(2L, Math.ceil(videoDurationMs / 1000.0 * FPS));
            long frameDurUs = 1_000_000L / FPS;
            int lastPct = -1;

            for (int i = 0; i < totalFrames; i++) {
                if (callback != null && callback.isCancelled()) throw new CancelledException();

                // Surface 输入模式下帧由 EGL 直接送入编码器，只需不断取走输出缓冲，不能 dequeue/queueInputBuffer。
                drain(codec, state, info, false);

                long progress = totalFrames <= 1 ? renderSpanMs
                        : Math.round(renderSpanMs * (i / (double) (totalFrames - 1)));
                Bitmap frame = renderer.render(progress);
                long ptsUs = i * frameDurUs;
                egl.draw(frame, ptsUs * 1000L);

                drain(codec, state, info, false);
                int pct = (int) ((i + 1) * 100L / totalFrames);
                if (callback != null && pct != lastPct) {
                    lastPct = pct;
                    callback.onProgress(pct);
                }
            }

            codec.signalEndOfInputStream();
            drain(codec, state, info, true);
            success = true;
        } finally {
            if (egl != null) egl.release();
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) {}
                try { codec.release(); } catch (Exception ignored) {}
            }
            if (inputSurface != null) {
                try { inputSurface.release(); } catch (Exception ignored) {}
            }
            if (state != null && state.started) {
                try { muxer.stop(); } catch (Exception ignored) {}
            }
            if (muxer != null) {
                try { muxer.release(); } catch (Exception ignored) {}
            }
            if (!success && output.exists()) {
                try { output.delete(); } catch (Exception ignored) {}
            }
        }
    }

    private static final class MuxState {
        final MediaMuxer muxer;
        boolean started;
        int trackIndex = -1;

        MuxState(MediaMuxer muxer) {
            this.muxer = muxer;
        }
    }

    private static void drain(MediaCodec codec, MuxState state, MediaCodec.BufferInfo info,
                              boolean endOfStream) throws IOException {
        long timeoutUs = endOfStream ? 10_000L : 0L;
        int guard = 0;
        while (true) {
            if (endOfStream && ++guard > 3000) {
                throw new IllegalStateException("等待编码结束超时");
            }
            int outIndex = codec.dequeueOutputBuffer(info, timeoutUs);
            if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) return;
                continue;
            }
            if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (state.started) throw new IllegalStateException("编码器输出格式重复变化");
                state.trackIndex = state.muxer.addTrack(codec.getOutputFormat());
                state.muxer.start();
                state.started = true;
                continue;
            }
            if (outIndex == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) continue;
            if (outIndex < 0) {
                if (!endOfStream) return;
                continue;
            }
            ByteBuffer buf = codec.getOutputBuffer(outIndex);
            boolean config = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
            if (buf != null && state.started && !config && info.size > 0) {
                buf.position(info.offset);
                buf.limit(info.offset + info.size);
                state.muxer.writeSampleData(state.trackIndex, buf, info);
            }
            boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            codec.releaseOutputBuffer(outIndex, false);
            if (eos) return;
        }
    }

    /** 最小 OpenGL ES 2.0 环境：全屏四边形 + 位图纹理。 */
    private static final class EglEnv {
        private static final String VERTEX_SHADER =
                "attribute vec4 aPos;\n" +
                "attribute vec2 aTex;\n" +
                "varying vec2 vTex;\n" +
                "void main() {\n" +
                "  gl_Position = aPos;\n" +
                "  vTex = aTex;\n" +
                "}\n";
        private static final String FRAGMENT_SHADER =
                "precision mediump float;\n" +
                "uniform sampler2D sTex;\n" +
                "varying vec2 vTex;\n" +
                "void main() {\n" +
                "  gl_FragColor = texture2D(sTex, vTex);\n" +
                "}\n";

        EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        EGLContext context = EGL14.EGL_NO_CONTEXT;
        EGLSurface surface = EGL14.EGL_NO_SURFACE;
        int program;
        int texId;
        int aPos;
        int aTex;
        int uTex;
        FloatBuffer quad;

        EglEnv(Surface codecSurface) {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (display == EGL14.EGL_NO_DISPLAY) throw new IllegalStateException("eglGetDisplay 失败");
            int[] version = new int[2];
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
                throw new IllegalStateException("eglInitialize 失败");
            }
            EGLConfig config = chooseConfig(display);
            int[] contextAttribs = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0);
            checkEgl("eglCreateContext");
            int[] surfaceAttribs = {EGL14.EGL_NONE};
            surface = EGL14.eglCreateWindowSurface(display, config, codecSurface, surfaceAttribs, 0);
            checkEgl("eglCreateWindowSurface");
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                throw new IllegalStateException("eglMakeCurrent 失败: " + EGL14.eglGetError());
            }

            program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER);
            GLES20.glUseProgram(program);
            aPos = GLES20.glGetAttribLocation(program, "aPos");
            aTex = GLES20.glGetAttribLocation(program, "aTex");
            uTex = GLES20.glGetUniformLocation(program, "sTex");

            float[] quadData = {
                    -1f, -1f, 0f, 1f,
                    1f, -1f, 1f, 1f,
                    -1f, 1f, 0f, 0f,
                    1f, 1f, 1f, 0f
            };
            ByteBuffer bb = ByteBuffer.allocateDirect(quadData.length * 4).order(ByteOrder.nativeOrder());
            quad = bb.asFloatBuffer();
            quad.put(quadData);
            quad.position(0);

            int[] tex = new int[1];
            GLES20.glGenTextures(1, tex, 0);
            texId = tex[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        }

        void draw(Bitmap bitmap, long ptsNanos) {
            GLES20.glViewport(0, 0, RouteVideoRenderer.WIDTH, RouteVideoRenderer.HEIGHT);
            GLES20.glDisable(GLES20.GL_BLEND);
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

            GLES20.glUseProgram(program);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
            GLES20.glUniform1i(uTex, 0);

            quad.position(0);
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glEnableVertexAttribArray(aPos);
            quad.position(2);
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glEnableVertexAttribArray(aTex);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(aPos);
            GLES20.glDisableVertexAttribArray(aTex);
            quad.position(0);

            EGLExt.eglPresentationTimeANDROID(display, surface, ptsNanos);
            if (!EGL14.eglSwapBuffers(display, surface)) {
                throw new IllegalStateException("eglSwapBuffers 失败: " + EGL14.eglGetError());
            }
        }

        void release() {
            try {
                if (display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                            EGL14.EGL_NO_CONTEXT);
                    if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
                    if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
                    EGL14.eglReleaseThread();
                    EGL14.eglTerminate(display);
                }
            } catch (Throwable ignored) {}
            display = EGL14.EGL_NO_DISPLAY;
            surface = EGL14.EGL_NO_SURFACE;
            context = EGL14.EGL_NO_CONTEXT;
        }

        private static EGLConfig chooseConfig(EGLDisplay display) {
            int[] withRecordable = {
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL_RECORDABLE_ANDROID, 1,
                    EGL14.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] num = new int[1];
            if (EGL14.eglChooseConfig(display, withRecordable, 0, configs, 0, 1, num, 0)
                    && num[0] > 0 && configs[0] != null) {
                return configs[0];
            }
            int[] plain = {
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_NONE
            };
            if (EGL14.eglChooseConfig(display, plain, 0, configs, 0, 1, num, 0)
                    && num[0] > 0 && configs[0] != null) {
                return configs[0];
            }
            throw new IllegalStateException("找不到可用的 EGL 配置");
        }

        private static int buildProgram(String vertexSource, String fragmentSource) {
            int vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource);
            int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource);
            int program = GLES20.glCreateProgram();
            if (program == 0) throw new IllegalStateException("glCreateProgram 失败");
            GLES20.glAttachShader(program, vs);
            GLES20.glAttachShader(program, fs);
            GLES20.glLinkProgram(program);
            int[] linkStatus = new int[1];
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0);
            GLES20.glDeleteShader(vs);
            GLES20.glDeleteShader(fs);
            if (linkStatus[0] == 0) {
                String log = GLES20.glGetProgramInfoLog(program);
                GLES20.glDeleteProgram(program);
                throw new IllegalStateException("着色器链接失败: " + log);
            }
            return program;
        }

        private static int compileShader(int type, String source) {
            int shader = GLES20.glCreateShader(type);
            if (shader == 0) throw new IllegalStateException("glCreateShader 失败");
            GLES20.glShaderSource(shader, source);
            GLES20.glCompileShader(shader);
            int[] status = new int[1];
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
            if (status[0] == 0) {
                String log = GLES20.glGetShaderInfoLog(shader);
                GLES20.glDeleteShader(shader);
                throw new IllegalStateException("着色器编译失败: " + log);
            }
            return shader;
        }

        private static void checkEgl(String step) {
            int error = EGL14.eglGetError();
            if (error != EGL14.EGL_SUCCESS) {
                throw new IllegalStateException(step + " 失败: 0x" + Integer.toHexString(error));
            }
        }
    }
}
