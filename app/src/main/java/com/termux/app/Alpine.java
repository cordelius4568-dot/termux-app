package com.termux.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.FileObserver;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Alpine rootfs (run with proot) and the embedded X server. */
public final class Alpine {
    private static FileObserver observer;
    private static Process x11;
    private static boolean installing;

    static File rootfs(Context c) { return new File(c.getFilesDir(), "alpine"); }
    private static File bin(Context c) { return new File(c.getFilesDir(), "alpine-bin"); }
    public static File launcher(Context c) { return new File(bin(c), "start.sh"); }

    static void setupIfNeeded(Activity a, Runnable done) {
        if (launcher(a).exists()) {
            // Updating from a build that lacked this library: add it, keep the rootfs as it is.
            if (!new File(bin(a), "libandroid-shmem.so").exists()) {
                try { copyAsset(a, "libandroid-shmem.so"); }
                catch (IOException e) { Toast.makeText(a, e.toString(), Toast.LENGTH_LONG).show(); return; }
            }
            writeMotd(a); watch(a); done.run(); return;
        }
        if (installing) return;
        installing = true;
        Toast.makeText(a, "Alpine kuruluyor...", Toast.LENGTH_LONG).show();
        new Thread(() -> {
            String error = null;
            try { install(a.getApplicationContext()); } catch (Exception e) { error = e.toString(); }
            String result = error;
            a.runOnUiThread(() -> {
                installing = false;
                if (result != null) { Toast.makeText(a, "Alpine kurulamadı: " + result, Toast.LENGTH_LONG).show(); return; }
                watch(a);
                if (!a.isFinishing()) done.run();
            });
        }).start();
    }

    private static void install(Context c) throws Exception {
        File root = rootfs(c), bin = bin(c), tmp = new File(c.getFilesDir(), "alpine-tmp");
        root.mkdirs(); bin.mkdirs(); tmp.mkdirs();
        for (String name : new String[]{"proot", "loader", "libtalloc.so.2", "libandroid-shmem.so", "rootfs.bin"})
            copyAsset(c, name);
        File archive = new File(bin, "rootfs.bin");
        int code = new ProcessBuilder("/system/bin/tar", "-xzf", archive.getPath(), "-C", root.getPath())
            .inheritIO().start().waitFor();
        if (code != 0) throw new IOException("tar çıkış kodu " + code);
        archive.delete();
        new File(root, "etc/resolv.conf").delete();
        write(new File(root, "etc/resolv.conf"), "nameserver 1.1.1.1\nnameserver 8.8.8.8\n");
        new File(root, "usr/local/bin").mkdirs();
        File cmd = new File(root, "usr/local/bin/x11");
        write(cmd, "#!/bin/sh\n"
            + "# x11 [komut]  |  x11 stop\n"
            + "if [ \"$1\" = stop ]; then echo stop > /tmp/.x11-request; exit; fi\n"
            + "echo start > /tmp/.x11-request\n"
            + "i=0\n"
            + "while [ ! -S /tmp/.X11-unix/X0 ] && [ $i -lt 100 ]; do sleep 0.1; i=$((i+1)); done\n"
            + "[ -S /tmp/.X11-unix/X0 ] || { echo 'X11 acilamadi, /tmp/x11.log dosyasina bak'; exit 1; }\n"
            + "[ $# -eq 0 ] && exit 0\n"
            + "export DISPLAY=:0\n"
            + "exec \"$@\"\n");
        cmd.setExecutable(true, false);
        String b = bin.getPath(), r = root.getPath();
        writeMotd(c);
        // Written last: its existence marks a finished installation.
        write(launcher(c), "#!/system/bin/sh\n"
            + "unset LD_PRELOAD\n"
            + "export LD_LIBRARY_PATH='" + b + "' PROOT_LOADER='" + b + "/loader' PROOT_TMP_DIR='" + tmp.getPath() + "'\n"
            + "S=''\n"
            + "[ -r /storage/emulated/0 ] && S='-b /storage/emulated/0:/sdcard'\n"
            + "exec '" + b + "/proot' --kill-on-exit --link2symlink --sysvipc -0 -r '" + r + "'"
            + " -b /dev -b /proc -b /sys -b /dev/urandom:/dev/random -b /proc/self/fd:/dev/fd -b '" + r + "/tmp:/dev/shm' $S -w /root"
            + " /usr/bin/env -i HOME=/root TERM=xterm-256color LANG=C.UTF-8 DISPLAY=:0"
            + " PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin /bin/sh -l\n");
    }

    private static void writeMotd(Context c) {
        File motd = new File(rootfs(c), "etc/profile.d/motd.sh");
        if (motd.exists()) {
            try (BufferedReader r = new BufferedReader(new FileReader(motd))) {
                boolean previous = false;
                for (String line; (line = r.readLine()) != null; )
                    previous |= line.contains("First Setup:${RESET} apk add ");
                if (!previous) return;
            } catch (IOException e) { return; }
        }
        motd.getParentFile().mkdirs();
        try { write(motd, "BLUE='\\033[1;34m'\n"
        + "RESET='\\033[0m'\n"
        + "\n"
        + "printf \"${BLUE}Welcome to Alpine Linux!  Enjoy!${RESET}\\n\"\n"
        + "printf \"\\n\"\n"
        + "printf \"${BLUE}Install a package:${RESET} apk add <package>\\n\"\n"
        + "printf \"${BLUE}More information:${RESET}  apk --help\\n\"\n"
        + "printf \"${BLUE}Search packages:${RESET}   apk search <query>\\n\"\n"
        + "printf \"${BLUE}Upgrade packages:${RESET}  apk upgrade\\n\"\n"
        + "printf \"${BLUE}First Setup:${RESET} apk update && apk add xkeyboard-config font-dejavu feh\\n\"\n"
        + "unset BLUE RESET\n"); }
        catch (IOException e) { e.printStackTrace(); }
    }

    private static void copyAsset(Context c, String name) throws IOException {
        File out = new File(bin(c), name), part = new File(bin(c), name + ".part");
        try (InputStream in = c.getAssets().open("alpine/" + name); OutputStream os = new FileOutputStream(part)) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) os.write(buf, 0, n);
        }
        part.setExecutable(true, true);
        if (!part.renameTo(out)) throw new IOException("Kopyalanamadı: " + name);
    }

    private static void write(File f, String s) throws IOException {
        try (OutputStream os = new FileOutputStream(f)) { os.write(s.getBytes(StandardCharsets.UTF_8)); }
    }

    /** The "x11" shell command writes a request file which is picked up here. */
    static synchronized void watch(Context context) {
        Context c = context.getApplicationContext();
        File tmp = new File(rootfs(c), "tmp");
        if (observer != null || !launcher(c).exists()) return;
        observer = new FileObserver(tmp.getPath(), FileObserver.CLOSE_WRITE) {
            @Override public void onEvent(int event, String path) {
                if (!".x11-request".equals(path)) return;
                try (BufferedReader r = new BufferedReader(new FileReader(new File(tmp, path)))) {
                    if ("stop".equals(r.readLine())) stopX11(c); else startX11(c);
                } catch (IOException e) { e.printStackTrace(); }
            }
        };
        observer.startWatching();
    }

    private static boolean running() {
        if (x11 == null) return false;
        try { x11.exitValue(); return false; } catch (IllegalThreadStateException e) { return true; }
    }

    private static synchronized void startX11(Context c) throws IOException {
        File tmp = new File(rootfs(c), "tmp");
        if (!running()) {
            cleanSockets(tmp);
            ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", "-c",
                "exec /system/bin/app_process / com.termux.x11.CmdEntryPoint :0 > \"$TMPDIR/x11.log\" 2>&1");
            pb.environment().put("CLASSPATH", c.getPackageCodePath());
            pb.environment().put("TMPDIR", tmp.getPath());
            pb.environment().remove("LD_PRELOAD");
            pb.environment().remove("LD_LIBRARY_PATH");
            x11 = pb.start();
        }
        c.startActivity(new Intent().setClassName(c, "com.termux.x11.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private static synchronized void stopX11(Context c) {
        if (x11 != null) x11.destroy();
        x11 = null;
        cleanSockets(new File(rootfs(c), "tmp"));
        c.sendBroadcast(new Intent("com.termux.x11.ACTION_STOP").setPackage(c.getPackageName()));
    }

    private static void cleanSockets(File tmp) {
        new File(tmp, ".X11-unix/X0").delete();
        new File(tmp, ".X0-lock").delete();
    }
}
