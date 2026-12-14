package com.qingdong.fit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Movie;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;

final class ReminderBackgroundView extends View {
    private Movie movie;
    private Bitmap bitmap;
    private long startTime;
    private boolean attached;
    private final Matrix matrix = new Matrix();

    ReminderBackgroundView(Context context) { super(context); }

    void showDefault() {
        release();
        try (InputStream in = getResources().openRawResource(R.raw.reminder_default)) {
            movie = Movie.decodeStream(in);
        } catch (Exception ignored) {
        }
        invalidate();
    }

    void showFile(String path) {
        release();
        if (path == null || path.isEmpty()) { showDefault(); return; }
        File file = new File(path);
        if (!file.isFile()) { showDefault(); return; }
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] header = new byte[6];
            int count = in.read(header);
            in.getChannel().position(0);
            if (count >= 6 && header[0] == 'G' && header[1] == 'I' && header[2] == 'F') {
                movie = Movie.decodeStream(in);
            } else {
                bitmap = decodeSampled(file);
            }
        } catch (Exception ignored) {
            showDefault();
        }
        invalidate();
    }

    private Bitmap decodeSampled(File file) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        startTime = SystemClock.uptimeMillis();
        if (movie != null) invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && movie != null) invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (movie != null) {
            int duration = movie.duration();
            int elapsed = (int) ((SystemClock.uptimeMillis() - startTime) % (duration > 0 ? duration : 1000));
            movie.setTime(elapsed);
            configureMatrix(w, h, movie.width(), movie.height());
            canvas.save();
            canvas.concat(matrix);
            movie.draw(canvas, 0, 0, null);
            canvas.restore();
            if (attached && getVisibility() == VISIBLE) postInvalidateOnAnimation();
        } else if (bitmap != null) {
            configureMatrix(w, h, bitmap.getWidth(), bitmap.getHeight());
            canvas.drawBitmap(bitmap, matrix, null);
        }
    }

    private void configureMatrix(int w, int h, int sourceW, int sourceH) {
        float scale = Math.max((float) w / sourceW, (float) h / sourceH);
        matrix.setScale(scale, scale);
        matrix.postTranslate((w - sourceW * scale) / 2f, (h - sourceH * scale) / 2f);
    }

    private void release() {
        movie = null;
        if (bitmap != null) { bitmap.recycle(); bitmap = null; }
    }
}
