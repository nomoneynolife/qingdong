package com.qingdong.fit;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;

final class ReminderMedia {
    static final String DIR = "reminder_media";
    static final long MAX_AUDIO = 40L * 1024 * 1024;
    static final long MAX_IMAGE = 25L * 1024 * 1024;

    private ReminderMedia() {}

    static File copyToPrivate(Context context, Uri uri, String prefix, long maxBytes) throws Exception {
        String name = queryName(context, uri);
        String ext = extension(name, context.getContentResolver().getType(uri));
        File dir = new File(context.getFilesDir(), DIR);
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("无法创建媒体目录");
        File out = new File(dir, prefix + "_" + System.currentTimeMillis() + ext);
        long total = 0;
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(out)) {
            if (in == null) throw new Exception("无法读取所选文件");
            byte[] buffer = new byte[32 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) {
                total += n;
                if (total > maxBytes) throw new Exception("文件超过大小限制");
                fos.write(buffer, 0, n);
            }
            fos.flush();
        }
        if (total == 0) {
            out.delete();
            throw new Exception("所选文件为空");
        }
        return out;
    }

    static boolean exists(DbHelper db, String pathKey) {
        String path = db.prefs().getString(pathKey, "");
        return !path.isEmpty() && new File(path).isFile();
    }

    private static String queryName(Context context, Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int nameIndex = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIndex >= 0 && !c.isNull(nameIndex)) return c.getString(nameIndex);
            }
        } catch (Exception ignored) {
        }
        return "reminder_media";
    }

    private static String extension(String name, String mime) {
        String lower = name.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        if (dot > 0 && dot < lower.length() - 1) {
            String ext = lower.substring(dot + 1);
            if (ext.matches("[a-z0-9]{1,5}")) return "." + ext;
        }
        String guessed = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
        return guessed == null ? ".dat" : "." + guessed;
    }
}
