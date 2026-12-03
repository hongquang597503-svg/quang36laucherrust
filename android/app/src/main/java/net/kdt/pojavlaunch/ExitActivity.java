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
        String logPathArg = null;
        Bundle extras = getIntent().getExtras();
        if (extras != null) {
            code = extras.getInt("code", -1);
            isSignal = extras.getBoolean("isSignal", false);
            logPathArg = extras.getString("logPath", null);
        }

        String title = isSignal
                ? "JVM terminated by signal (" + code + ")"
                : "Minecraft exited with code " + code;

        String tail = readLogTail(logPathArg);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(tail.isEmpty() ? "Không có chi tiết log." : tail)
                .setNegativeButton("Quay lại Launcher", (dialog, which) -> finish())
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

    private String readLogTail(@Nullable String logPathArg) {
        try {
            String chosen = (logPathArg != null && !logPathArg.isEmpty()) ? logPathArg : sLatestLogPath;
            File f = (chosen != null && !chosen.isEmpty())
                    ? new File(chosen)
                    : new File(getFilesDir(), "quang36_data/logs/latestlog.txt");
            if (!f.exists()) {
                f = new File(getFilesDir(), "quang36_data/logs/latestlog.txt");
            }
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
        i.putExtra("logPath", sLatestLogPath);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        ctx.startActivity(i);
    }
}
