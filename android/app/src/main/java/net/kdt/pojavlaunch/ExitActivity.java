package net.kdt.pojavlaunch;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Keep;
import androidx.annotation.Nullable;

import java.io.File;

@Keep
public class ExitActivity extends Activity {
    public static volatile String sLatestLogPath = "";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int code = -1;
        boolean isSignal = false;
        Bundle extras = getIntent().getExtras();
        if (extras != null) {
            code = extras.getInt("code", -1);
            isSignal = extras.getBoolean("isSignal", false);
        }

        String title = isSignal
                ? "JVM terminated by signal (" + code + ")"
                : "Minecraft exited with code " + code;

        String tail = readLogTail();
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(tail.isEmpty() ? "Không có chi tiết log." : tail)
                .setNegativeButton("Đóng", (dialog, which) -> finish())
                .setOnDismissListener(dialog -> finish());

        if (!tail.isEmpty()) {
            builder.setPositiveButton("Chia sẻ log", (dialog, which) -> {
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, tail);
                startActivity(Intent.createChooser(share, "Chia sẻ latestlog.txt"));
            });
        }
        builder.show();
    }

    private String readLogTail() {
        try {
            if (sLatestLogPath == null || sLatestLogPath.isEmpty()) return "";
            File f = new File(sLatestLogPath);
            if (!f.exists()) return "";
            String content = new String(java.nio.file.Files.readAllBytes(f.toPath()));
            if (content.length() > 3500) {
                return "...\n" + content.substring(content.length() - 3500);
            }
            return content;
        } catch (Throwable ignored) {
            return "";
        }
    }

    @Keep
    public static void showExitMessage(Context ctx, int code, boolean isSignal) {
        Intent i = new Intent(ctx, ExitActivity.class);
        i.putExtra("code", code);
        i.putExtra("isSignal", isSignal);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
    }
}
