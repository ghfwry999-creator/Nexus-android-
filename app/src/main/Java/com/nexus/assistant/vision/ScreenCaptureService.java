package com.nexus.assistant.vision;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.WindowManager;

import com.nexus.assistant.MainActivity;
import com.nexus.assistant.R;
import com.nexus.assistant.agent.AgentEngine;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

public class ScreenCaptureService extends Service {
    public static final String ACTION_START = "com.nexus.assistant.START_CAPTURE";
    public static final String ACTION_STOP = "com.nexus.assistant.STOP_CAPTURE";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";
    public static final String EXTRA_GOAL = "goal";
    private static final String CHANNEL_ID = "nexus_screen_session";
    private static final int NOTIFICATION_ID = 7101;
    private static final String TAG = "NEXUS-Capture";
    private static volatile ScreenCaptureService instance;
    private static volatile byte[] latestJpeg;

    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private HandlerThread captureThread;
    private Handler captureHandler;
    private AgentEngine engine;
    private Thread agentThread;
    private final Object imageLock = new Object();

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        createNotificationChannel();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        if (ACTION_STOP.equals(intent.getAction())) {
            stopAgentAndCapture();
            return START_NOT_STICKY;
        }
        if (!ACTION_START.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (projection != null) {
            Intent status = new Intent(AgentEngine.ACTION_STATUS).setPackage(getPackageName());
            status.putExtra(AgentEngine.EXTRA_STATUS, "A NEXUS task is already active. Stop it before starting another.");
            sendBroadcast(status);
            return START_NOT_STICKY;
        }
        try {
            latestJpeg = null;
            startAsForeground();
            int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
            Intent resultData = getIntentExtra(intent, EXTRA_RESULT_DATA);
            String goal = intent.getStringExtra(EXTRA_GOAL);
            MediaProjectionManager manager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            projection = manager.getMediaProjection(resultCode, resultData);
            if (projection == null) throw new IllegalStateException("Android did not create a screen-capture session.");
            setupVirtualDisplay();
            engine = new AgentEngine(this, goal == null ? "" : goal);
            agentThread = new Thread(engine, "NEXUS-Agent");
            agentThread.start();
        } catch (Exception e) {
            Log.e(TAG, "Could not start screen session", e);
            Intent status = new Intent(AgentEngine.ACTION_STATUS).setPackage(getPackageName());
            status.putExtra(AgentEngine.EXTRA_STATUS, "Could not start screen session: " + e.getMessage());
            sendBroadcast(status);
            stopAgentAndCapture();
        }
        return START_NOT_STICKY;
    }

    private Intent getIntentExtra(Intent source, String key) {
        if (Build.VERSION.SDK_INT >= 33) return source.getParcelableExtra(key, Intent.class);
        //noinspection deprecation
        return source.getParcelableExtra(key);
    }

    private void startAsForeground() {
        Notification notification = buildNotification("NEXUS screen session is active");
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void setupVirtualDisplay() {
        DisplayMetrics metrics = new DisplayMetrics();
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        //noinspection deprecation
        wm.getDefaultDisplay().getRealMetrics(metrics);
        int width = metrics.widthPixels;
        int height = metrics.heightPixels;
        int density = metrics.densityDpi;
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
        captureThread = new HandlerThread("NEXUS-ScreenCapture");
        captureThread.start();
        captureHandler = new Handler(captureThread.getLooper());
        imageReader.setOnImageAvailableListener(reader -> {
            synchronized (imageLock) { imageLock.notifyAll(); }
        }, captureHandler);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { stopAgentAndCapture(); }
        }, captureHandler);
        virtualDisplay = projection.createVirtualDisplay("NEXUS-Mobile-Capture", width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader.getSurface(), null, captureHandler);
    }

    public static byte[] captureJpeg(long timeoutMs) throws Exception {
        ScreenCaptureService service = instance;
        if (service == null || service.imageReader == null) return null;
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (SystemClock.elapsedRealtime() < deadline) {
            Image image = null;
            try {
                image = service.imageReader.acquireLatestImage();
                if (image != null) {
                    byte[] jpeg = imageToJpeg(image);
                    latestJpeg = jpeg;
                    return jpeg;
                }
            } finally { if (image != null) image.close(); }
            synchronized (service.imageLock) { service.imageLock.wait(120); }
        }
        return null;
    }

    public static byte[] getLatestJpeg() { return latestJpeg; }

    public static void stopSession() {
        ScreenCaptureService service = instance;
        if (service != null) service.stopAgentAndCapture();
    }

    private static byte[] imageToJpeg(Image image) throws Exception {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer();
        int pixelStride = plane.getPixelStride();
        int rowStride = plane.getRowStride();
        int width = image.getWidth();
        int height = image.getHeight();
        int rowPadding = rowStride - pixelStride * width;
        int paddedWidth = width + rowPadding / pixelStride;
        Bitmap padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888);
        buffer.rewind();
        padded.copyPixelsFromBuffer(buffer);
        Bitmap cropped = Bitmap.createBitmap(padded, 0, 0, width, height);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        cropped.compress(Bitmap.CompressFormat.JPEG, 72, output);
        padded.recycle();
        cropped.recycle();
        return output.toByteArray();
    }

    private synchronized void stopAgentAndCapture() {
        if (engine != null) engine.stop();
        if (projection != null) {
            MediaProjection oldProjection = projection;
            projection = null;
            try { oldProjection.stop(); } catch (Exception ignored) { }
        }
        if (virtualDisplay != null) { virtualDisplay.release(); virtualDisplay = null; }
        if (imageReader != null) { imageReader.close(); imageReader = null; }
        if (captureThread != null) { captureThread.quitSafely(); captureThread = null; }
        try { stopForeground(true); } catch (Exception ignored) { }
        stopSelf();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "NEXUS screen session", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Visible notification while NEXUS is capturing your screen and performing a task.");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPending = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, ScreenCaptureService.class).setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(this, 2, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        return builder.setSmallIcon(R.drawable.ic_nexus_notification)
                .setContentTitle("NEXUS Mobile")
                .setContentText(text)
                .setContentIntent(openPending)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
                .build();
    }

    @Override public void onDestroy() {
        if (instance == this) instance = null;
        if (engine != null) engine.stop();
        if (projection != null) {
            MediaProjection oldProjection = projection;
            projection = null;
            try { oldProjection.stop(); } catch (Exception ignored) { }
        }
        if (virtualDisplay != null) virtualDisplay.release();
        if (imageReader != null) imageReader.close();
        if (captureThread != null) captureThread.quitSafely();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
