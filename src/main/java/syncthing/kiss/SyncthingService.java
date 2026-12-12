package syncthing.kiss;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.security.SecureRandom;
import java.util.Map;

/**
 * Keeps the syncthing executable running while the service is alive.
 * Syncthing's own monitor process takes care of restarts and crashes, so the
 * process only exits for good when the user clicks Shutdown in the GUI.
 */
public class SyncthingService extends Service {
    static final String GUI_URL = "http://127.0.0.1:8384/";
    static final String GUI_USER = "syncthing";
    private static final String TAG = "SyncthingService";
    private static final String CHANNEL = "service";

    static volatile boolean running;

    private Process process;

    static void start(Context context) {
        context.startForegroundService(new Intent(context, SyncthingService.class));
    }

    /** Random GUI password, generated on first use, so other apps cannot drive the GUI. */
    static String guiPassword(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("gui", MODE_PRIVATE);
        String password = prefs.getString("password", null);
        if (password == null) {
            byte[] bytes = new byte[24];
            new SecureRandom().nextBytes(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02x", b));
            password = sb.toString();
            prefs.edit().putString("password", password).apply();
        }
        return password;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(
                CHANNEL, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Posted on every start: on first launch the notification permission is
        // granted only after the service started, and Android drops the first post.
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        startForeground(1, new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_sync)
                .setContentTitle(getString(R.string.running))
                .setContentIntent(open)
                .setOngoing(true)
                .build());
        if (!running) {
            running = true;
            new Thread(this::run, "syncthing").start();
        }
        return START_STICKY;
    }

    private void run() {
        try {
            String binary = getApplicationInfo().nativeLibraryDir + "/libsyncthing.so";
            String home = new File(getFilesDir(), "syncthing").getPath();

            // Creates keys and config on first run, and (re)applies the GUI credentials.
            int code = exec(binary, "generate", "--home", home,
                    "--gui-user", GUI_USER, "--gui-password", guiPassword(this)).waitFor();
            if (code != 0) Log.w(TAG, "syncthing generate exited with " + code);

            synchronized (this) {
                if (!running) return;
                process = exec(binary, "serve", "--home", home, "--no-browser",
                        "--log-file", logFile().getPath());
            }
            Log.i(TAG, "syncthing exited with " + process.waitFor());
        } catch (Exception e) {
            Log.e(TAG, "syncthing failed", e);
        }
        new Handler(Looper.getMainLooper()).post(this::stopSelf);
    }

    /** In Android/data/<app id>/cache, which can be reached from a PC over USB. */
    private File logFile() {
        File dir = getExternalCacheDir();
        return new File(dir != null ? dir : getCacheDir(), "syncthing.log");
    }

    private Process exec(String... command) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(new File("/dev/null"));
        Map<String, String> env = pb.environment();
        // HTTP on loopback only; the env var (not the flag) is what disables TLS.
        env.put("STGUIADDRESS", GUI_URL.substring(0, GUI_URL.length() - 1));
        env.put("STNOUPGRADE", "1");
        // So that "~" in folder paths means the shared storage root.
        env.put("HOME", Environment.getExternalStorageDirectory().getPath());
        env.put("TMPDIR", getCacheDir().getPath());
        return pb.start();
    }

    @Override
    public synchronized void onDestroy() {
        running = false;
        // SIGTERM: syncthing's monitor stops its child and exits cleanly.
        if (process != null) process.destroy();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
