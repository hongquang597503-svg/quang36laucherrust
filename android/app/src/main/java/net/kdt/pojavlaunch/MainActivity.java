package net.kdt.pojavlaunch;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.Keep;

import java.lang.ref.WeakReference;

/**
 * Lightweight JNI static callback holder expected by PojavLauncher's C bridges
 * (awt_bridge.c and CallbackBridge.java).
 */
@Keep
public class MainActivity {
    public static ClipboardManager GLOBAL_CLIPBOARD;
    private static WeakReference<Context> sAppContext = new WeakReference<>(null);

    public static void initContext(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        sAppContext = new WeakReference<>(appCtx);
        GLOBAL_CLIPBOARD = (ClipboardManager) appCtx.getSystemService(Context.CLIPBOARD_SERVICE);
    }

    @Keep
    public static void openLink(String link) {
        Context ctx = sAppContext.get();
        if (ctx == null || link == null || link.isEmpty()) return;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(link));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
        } catch (Throwable t) {
            Log.w("PojavMainBridge", "Failed to open link: " + link, t);
        }
    }

    @Keep
    public static void querySystemClipboard() {
        try {
            if (GLOBAL_CLIPBOARD != null && GLOBAL_CLIPBOARD.hasPrimaryClip()) {
                ClipData data = GLOBAL_CLIPBOARD.getPrimaryClip();
                ClipDescription desc = GLOBAL_CLIPBOARD.getPrimaryClipDescription();
                if (data != null && data.getItemCount() > 0 && desc != null && desc.getMimeTypeCount() > 0) {
                    CharSequence text = data.getItemAt(0).getText();
                    String mime = desc.getMimeType(0);
                    String subMime = mime != null && mime.contains("/") ? mime.substring(mime.indexOf('/') + 1) : "plain";
                    if (text != null) {
                        AWTInputBridge.nativeClipboardReceived(text.toString(), subMime);
                    }
                }
            }
        } catch (Throwable t) {
            Log.w("PojavMainBridge", "querySystemClipboard failed", t);
        }
    }

    @Keep
    public static void putClipboardData(String data, String mimeType) {
        try {
            if (GLOBAL_CLIPBOARD != null && data != null) {
                GLOBAL_CLIPBOARD.setPrimaryClip(ClipData.newPlainText("Minecraft", data));
            }
        } catch (Throwable t) {
            Log.w("PojavMainBridge", "putClipboardData failed", t);
        }
    }
}
