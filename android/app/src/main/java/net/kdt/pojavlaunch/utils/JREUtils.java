package net.kdt.pojavlaunch.utils;

import android.content.Context;
import android.os.Build;
import android.system.ErrnoException;
import android.system.Os;
import android.util.Log;

import androidx.annotation.Keep;

import com.oracle.dalvik.VMLauncher;

import net.kdt.pojavlaunch.ExitActivity;
import net.kdt.pojavlaunch.Logger;
import net.kdt.pojavlaunch.MainActivity;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;

@Keep
public class JREUtils {
    private static final String TAG = "JREUtils";
    private static final AtomicBoolean LOGCAT_STARTED = new AtomicBoolean(false);
    public static String LD_LIBRARY_PATH = "";
    public static String jvmLibraryPath = "";

    private JREUtils() {}

    public static String findInLdLibPath(String libName) {
        String envPath = Os.getenv("LD_LIBRARY_PATH");
        if (envPath == null || envPath.isEmpty()) {
            try {
                if (!LD_LIBRARY_PATH.isEmpty()) {
                    Os.setenv("LD_LIBRARY_PATH", LD_LIBRARY_PATH, true);
                }
            } catch (ErrnoException e) {
                Log.w(TAG, "Failed to restore LD_LIBRARY_PATH", e);
            }
            return libName;
        }
        for (String dir : envPath.split(":")) {
            File f = new File(dir, libName);
            if (f.exists() && f.isFile()) {
                return f.getAbsolutePath();
            }
        }
        return libName;
    }

    public static ArrayList<File> locateLibs(File path) {
        ArrayList<File> out = new ArrayList<>();
        File[] list = path.listFiles();
        if (list != null) {
            for (File f : list) {
                if (f.isFile() && f.getName().endsWith(".so")) {
                    out.add(f);
                } else if (f.isDirectory()) {
                    out.addAll(locateLibs(f));
                }
            }
        }
        return out;
    }

    public static String detectJreLibDir(String jreHome) {
        String[] candidates = new String[] { "lib/aarch64", "lib/arm64", "lib" };
        for (String rel : candidates) {
            File f = new File(jreHome, rel);
            if (f.isDirectory() && (new File(f, "server/libjvm.so").exists() || new File(f, "client/libjvm.so").exists())) {
                return rel;
            }
        }
        return "lib";
    }

    public static void initJavaRuntime(String jreHome, String jreLibRel, String nativeLibDir) {
        dlopen(findInLdLibPath("libjli.so"));
        if (!dlopen("libjvm.so") && !jvmLibraryPath.isEmpty()) {
            dlopen(jvmLibraryPath + "/libjvm.so");
        }
        dlopen(findInLdLibPath("libverify.so"));
        dlopen(findInLdLibPath("libjava.so"));
        dlopen(findInLdLibPath("libnet.so"));
        dlopen(findInLdLibPath("libnio.so"));
        dlopen(findInLdLibPath("libawt.so"));
        dlopen(findInLdLibPath("libawt_headless.so"));
        dlopen(findInLdLibPath("libfreetype.so"));
        dlopen(findInLdLibPath("libfontmanager.so"));
        for (File f : locateLibs(new File(jreHome, jreLibRel))) {
            dlopen(f.getAbsolutePath());
        }
        dlopen(nativeLibDir + "/libopenal.so");
    }

    public static void redirectAndPrintJRELog() {
        if (!LOGCAT_STARTED.compareAndSet(false, true)) return;
        new Thread(() -> {
            int failTime = 0;
            while (failTime <= 5) {
                try {
                    ProcessBuilder pb = new ProcessBuilder("logcat", "-v", "brief", "-s", "jrelog", "LIBGL", "NativeInput", "MobileGlues")
                            .redirectErrorStream(true);
                    java.lang.Process p = pb.start();
                    byte[] buf = new byte[1024];
                    int len;
                    while ((len = p.getInputStream().read(buf)) != -1) {
                        Logger.appendToLog(new String(buf, 0, len));
                    }
                    p.waitFor();
                    failTime++;
                } catch (Throwable e) {
                    Log.w(TAG, "logcat listener stopped", e);
                    break;
                }
            }
        }, "Quang36LogcatPipe").start();
    }

    public static String loadGraphicsLibrary(String rendererMode, String nativeLibDir) {
        String renderLib;
        switch (rendererMode) {
            case "vulkan_zink":
                renderLib = "libOSMesa.so";
                break;
            case "opengles3_mobileglues":
            case "mobileglues":
                renderLib = "libmobileglues.so";
                break;
            default:
                renderLib = "libgl4es_114.so";
                break;
        }
        if (!dlopen(renderLib) && !dlopen(nativeLibDir + "/" + renderLib) && !dlopen(findInLdLibPath(renderLib))) {
            Log.e(TAG, "Failed to load renderer " + renderLib + ", falling back to GL4ES 1.1.4");
            try {
                Os.setenv("POJAV_RENDERER", "opengles2", true);
                Os.unsetenv("POJAVEXEC_EGL");
                Os.unsetenv("LIBGL_EGL");
            } catch (ErrnoException ignored) {}
            renderLib = "libgl4es_114.so";
            dlopen(nativeLibDir + "/" + renderLib);
        }
        return renderLib;
    }

    private static void appendCacioArgs(
            List<String> args,
            boolean isJava8,
            File dataDir,
            int width,
            int height
    ) {
        args.add("-Djava.awt.headless=false");
        args.add("-Dcacio.managed.screensize=" + Math.max(width, 640) + "x" + Math.max(height, 360));
        args.add("-Dcacio.font.fontmanager=sun.awt.X11FontManager");
        args.add("-Dcacio.font.fontscaler=sun.font.FreetypeFontScaler");
        args.add("-Dswing.defaultlaf=javax.swing.plaf.metal.MetalLookAndFeel");

        if (isJava8) {
            args.add("-Dawt.toolkit=net.java.openjdk.cacio.ctc.CTCToolkit");
            args.add("-Djava.awt.graphicsenv=net.java.openjdk.cacio.ctc.CTCGraphicsEnvironment");
        } else {
            args.add("-Dawt.toolkit=com.github.caciocavallosilano.cacio.ctc.CTCToolkit");
            args.add("-Djava.awt.graphicsenv=com.github.caciocavallosilano.cacio.ctc.CTCGraphicsEnvironment");
            args.add("-Djava.system.class.loader=com.github.caciocavallosilano.cacio.ctc.CTCPreloadClassLoader");

            Collections.addAll(args,
                    "--add-exports=java.desktop/java.awt=ALL-UNNAMED",
                    "--add-exports=java.desktop/java.awt.peer=ALL-UNNAMED",
                    "--add-exports=java.desktop/sun.awt.image=ALL-UNNAMED",
                    "--add-exports=java.desktop/sun.java2d=ALL-UNNAMED",
                    "--add-exports=java.desktop/java.awt.dnd.peer=ALL-UNNAMED",
                    "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
                    "--add-exports=java.desktop/sun.awt.event=ALL-UNNAMED",
                    "--add-exports=java.desktop/sun.awt.datatransfer=ALL-UNNAMED",
                    "--add-exports=java.desktop/sun.font=ALL-UNNAMED",
                    "--add-exports=java.base/sun.security.action=ALL-UNNAMED",
                    "--add-opens=java.base/java.util=ALL-UNNAMED",
                    "--add-opens=java.base/java.lang=ALL-UNNAMED",
                    "--add-opens=java.desktop/java.awt=ALL-UNNAMED",
                    "--add-opens=java.desktop/sun.font=ALL-UNNAMED",
                    "--add-opens=java.desktop/sun.java2d=ALL-UNNAMED",
                    "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
                    "--add-opens=java.base/java.net=ALL-UNNAMED"
            );
        }

        File cacioDir = new File(dataDir, isJava8 ? "components/caciocavallo" : "components/caciocavallo17");
        File[] jars = cacioDir.listFiles();
        StringBuilder bootCp = new StringBuilder();
        bootCp.append(isJava8 ? "-Xbootclasspath/p" : "-Xbootclasspath/a");
        if (jars != null) {
            for (File jar : jars) {
                if (jar.isFile() && jar.getName().endsWith(".jar")) {
                    bootCp.append(":").append(jar.getAbsolutePath());
                }
            }
        }
        args.add(bootCp.toString());
    }

    private static String resolveRendererMode(String rendererId) {
        if (rendererId == null) return "opengles3_mobileglues";
        switch (rendererId) {
            case "turnip_zink":
            case "system_vulkan_zink":
            case "vulkan_zink":
                return "vulkan_zink";
            case "mobileglues":
            case "mobile_glues":
            case "opengles3_mobileglues":
                return "opengles3_mobileglues";
            case "gl4es":
            case "angle":
            case "opengles2":
            default:
                return "opengles2";
        }
    }

    public static int launchJvmWithSpec(
            Context context,
            File dataDir,
            File jreDir,
            String rendererId,
            boolean useCustomTurnip,
            int javaMajorVersion,
            String mainClass,
            List<String> classpath,
            List<String> jvmArgs,
            List<String> gameArgs,
            Map<String, String> envVars,
            File gameDir,
            int windowWidth,
            int windowHeight,
            Logger.eventLogListener logListener
    ) throws IOException {
        MainActivity.initContext(context);
        File logsDir = new File(dataDir, "logs");
        if (!logsDir.exists()) logsDir.mkdirs();
        File latestLog = new File(logsDir, "latestlog.txt");
        if (!latestLog.exists()) latestLog.createNewFile();
        ExitActivity.sLatestLogPath = latestLog.getAbsolutePath();

        if (logListener != null) {
            Logger.setLogListener(logListener);
        }
        Logger.begin(latestLog.getAbsolutePath());
        redirectAndPrintJRELog();

        File cacheDir = new File(dataDir, "cache");
        if (!cacheDir.exists()) cacheDir.mkdirs();
        File mgDir = new File(dataDir, "mobileglues");
        if (!mgDir.exists()) mgDir.mkdirs();
        if (!gameDir.exists()) gameDir.mkdirs();

        String jreHome = jreDir.getAbsolutePath();
        String nativeLibDir = context.getApplicationInfo().nativeLibraryDir;
        String jreLibRel = detectJreLibDir(jreHome);
        File serverDir = new File(jreHome, jreLibRel + "/server/libjvm.so");
        jvmLibraryPath = jreHome + "/" + jreLibRel + "/" + (serverDir.exists() ? "server" : "client");

        StringBuilder ldBuilder = new StringBuilder()
                .append(jreHome).append("/").append(jreLibRel).append("/jli:")
                .append(jreHome).append("/").append(jreLibRel).append(":")
                .append(jvmLibraryPath).append(":")
                .append(nativeLibDir).append(":")
                .append("/system/lib64:/vendor/lib64:/vendor/lib64/hw");
        LD_LIBRARY_PATH = ldBuilder.toString();

        String rendererMode = resolveRendererMode(rendererId);
        int safeWidth = Math.max(windowWidth, 854);
        int safeHeight = Math.max(windowHeight, 480);

        // Apply base environment variables required by Pojav C bridges (never leave FORCE_VSYNC/POJAV_RENDERER null)
        Map<String, String> mergedEnv = new java.util.LinkedHashMap<>();
        mergedEnv.put("POJAV_NATIVEDIR", nativeLibDir);
        mergedEnv.put("JAVA_HOME", jreHome);
        mergedEnv.put("HOME", dataDir.getAbsolutePath());
        mergedEnv.put("TMPDIR", cacheDir.getAbsolutePath());
        mergedEnv.put("LD_LIBRARY_PATH", jvmLibraryPath + ":" + LD_LIBRARY_PATH);
        mergedEnv.put("PATH", jreHome + "/bin:" + (Os.getenv("PATH") != null ? Os.getenv("PATH") : "/system/bin"));
        mergedEnv.put("LIBGL_MIPMAP", "3");
        mergedEnv.put("LIBGL_NOERROR", "1");
        mergedEnv.put("LIBGL_NOINTOVLHACK", "1");
        mergedEnv.put("LIBGL_NORMALIZE", "1");
        mergedEnv.put("LIBGL_ES", "3");
        mergedEnv.put("FORCE_VSYNC", "false");
        mergedEnv.put("POJAV_RENDERER", rendererMode);
        mergedEnv.put("MESA_GLSL_CACHE_DIR", cacheDir.getAbsolutePath());
        mergedEnv.put("MG_DIR_PATH", mgDir.getAbsolutePath());
        mergedEnv.put("AWTSTUB_WIDTH", Integer.toString(safeWidth));
        mergedEnv.put("AWTSTUB_HEIGHT", Integer.toString(safeHeight));

        if (envVars != null) {
            mergedEnv.putAll(envVars);
        }

        // Enforce exact C-bridge compatibility overrides on top of generic profile env
        mergedEnv.put("POJAV_NATIVEDIR", nativeLibDir);
        mergedEnv.put("POJAV_RENDERER", rendererMode);
        if (!mergedEnv.containsKey("FORCE_VSYNC") || mergedEnv.get("FORCE_VSYNC").isEmpty()) {
            mergedEnv.put("FORCE_VSYNC", "false");
        }
        if ("opengles3_mobileglues".equals(rendererMode)) {
            mergedEnv.put("POJAVEXEC_EGL", "libmobileglues.so");
            mergedEnv.put("LIBGL_EGL", "libmobileglues.so");
            mergedEnv.put("LIBGL_ES", "3");
        }
        if (useCustomTurnip && "vulkan_zink".equals(rendererMode) && GLInfoUtils.getGlInfo().isAdreno()) {
            mergedEnv.put("POJAV_LOAD_TURNIP", "1");
        } else {
            mergedEnv.remove("POJAV_LOAD_TURNIP");
        }

        for (Map.Entry<String, String> e : mergedEnv.entrySet()) {
            if (e.getKey() != null && e.getValue() != null) {
                try {
                    Os.setenv(e.getKey(), e.getValue(), true);
                } catch (ErrnoException ex) {
                    Log.w(TAG, "Failed setenv " + e.getKey(), ex);
                }
            }
        }
        setLdLibraryPath(jvmLibraryPath + ":" + LD_LIBRARY_PATH);

        String graphicsLib = loadGraphicsLibrary(rendererMode, nativeLibDir);
        Logger.appendToLog("Quang36 JVM Launch | rendererMode=" + rendererMode + " graphicsLib=" + graphicsLib + " jre=" + jreHome);

        List<String> fullArgs = new ArrayList<>();
        fullArgs.add("java");

        if (jvmArgs != null) {
            for (String a : jvmArgs) {
                if (a != null && !a.isEmpty() && !a.startsWith("-Dorg.lwjgl.opengl.libname")) {
                    fullArgs.add(a);
                }
            }
        }

        appendCacioArgs(fullArgs, javaMajorVersion <= 8, dataDir, safeWidth, safeHeight);

        File resolvFile = new File(dataDir, "resolv.conf");
        Collections.addAll(fullArgs,
                "-Djava.home=" + jreHome,
                "-Djava.io.tmpdir=" + cacheDir.getAbsolutePath(),
                "-Djna.boot.library.path=" + nativeLibDir,
                "-Djna.nounpack=true",
                "-Djava.library.path=" + nativeLibDir,
                "-Duser.home=" + dataDir.getAbsolutePath(),
                "-Duser.language=" + System.getProperty("user.language", "en"),
                "-Dos.name=Linux",
                "-Dos.version=Android-" + Build.VERSION.RELEASE,
                "-Duser.timezone=" + TimeZone.getDefault().getID(),
                "-Dorg.lwjgl.vulkan.libname=libvulkan.so",
                "-Dorg.lwjgl.freetype.libname=" + nativeLibDir + "/libfreetype.so",
                "-Dorg.lwjgl.opengl.libname=" + graphicsLib,
                "-Dglfwstub.windowWidth=" + safeWidth,
                "-Dglfwstub.windowHeight=" + safeHeight,
                "-Dglfwstub.initEgl=false",
                "-Dext.net.resolvPath=" + resolvFile.getAbsolutePath(),
                "-Dlog4j2.formatMsgNoLookups=true",
                "-Dnet.minecraft.clientmodname=quang36laucherrust",
                "-Dfml.earlyprogresswindow=false",
                "-Dloader.disable_forked_guis=true",
                "-Djdk.lang.Process.launchMechanism=FORK"
        );

        StringBuilder cp = new StringBuilder();
        File lwjglDir = new File(dataDir, "components/lwjgl3");
        File[] lwjglFiles = lwjglDir.listFiles();
        boolean hasBundledLwjgl = false;
        if (lwjglFiles != null) {
            Arrays.sort(lwjglFiles);
            for (File f : lwjglFiles) {
                if (f.isFile() && f.getName().endsWith(".jar")) {
                    hasBundledLwjgl = true;
                    if (cp.length() > 0) cp.append(":");
                    cp.append(f.getAbsolutePath());
                }
            }
        }
        if (classpath != null) {
            for (String entry : classpath) {
                if (entry == null || entry.isEmpty()) continue;
                String normalized = entry.replace('\\', '/');
                if (hasBundledLwjgl && normalized.contains("/org/lwjgl/")) {
                    continue;
                }
                if (new File(entry).exists()) {
                    if (cp.length() > 0) cp.append(":");
                    cp.append(entry);
                }
            }
        }
        if (cp.length() > 0) {
            fullArgs.add("-cp");
            fullArgs.add(cp.toString());
        }

        fullArgs.add(mainClass);
        if (gameArgs != null) {
            fullArgs.addAll(gameArgs);
        }

        initJavaRuntime(jreHome, jreLibRel, nativeLibDir);
        setupExitMethod(context);
        initializeHooks();
        chdir(gameDir.getAbsolutePath());

        return VMLauncher.launchJVM(fullArgs.toArray(new String[0]));
    }

    public static native int chdir(String path);
    public static native boolean dlopen(String libPath);
    public static native void setLdLibraryPath(String ldLibraryPath);
    public static native void setupBridgeWindow(Object surface);
    public static native void releaseBridgeWindow();
    public static native void initializeHooks();
    public static native void setupExitMethod(Context context);
    public static native void setupBridgeSurfaceAWT(long surface);
    public static native int[] renderAWTScreenFrame();

    static {
        System.loadLibrary("exithook");
        System.loadLibrary("pojavexec");
        System.loadLibrary("pojavexec_awt");
    }
}
