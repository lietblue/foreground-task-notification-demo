package com.liet.notification;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class WsForegroundService extends Service {
    public static final String ACTION_CONNECT = "com.liet.notification.CONNECT_WS";
    public static final String ACTION_SELECT = "com.liet.notification.SELECT_MESSAGE";
    public static final String ACTION_STOP = "com.liet.notification.STOP_WS";
    public static final String ACTION_MESSAGE_RECEIVED = "com.liet.notification.MESSAGE_RECEIVED";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_MESSAGE_ID = "message_id";
    public static final String DEFAULT_WS_URL = "ws://127.0.0.1:8787/ws";

    private static final String PREFS = "ws_messages";
    private static final String KEY_MESSAGES = "messages";
    private static final String KEY_LAST_URL = "last_url";
    private static final String KEY_SELECTED_ID = "selected_id";
    private static final String SERVICE_CHANNEL_ID = "ws_service";
    public static final String MESSAGE_CHANNEL_ID = "incoming_messages_v2";
    private static final int SERVICE_NOTIFICATION_ID = 1001;
    private static final int MESSAGE_NOTIFICATION_ID = 2002;

    private OkHttpClient client;
    private WebSocket webSocket;
    private String currentUrl = "";
    private boolean connected;
    private String pendingSelectionId;

    @Override
    public void onCreate() {
        super.onCreate();
        client = new OkHttpClient.Builder().build();
        createNotificationChannels();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopWebSocket();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        String url = intent.getStringExtra(EXTRA_URL);
        if (url == null || url.trim().isEmpty()) {
            url = getLastUrl(this);
        }
        if (url == null || url.trim().isEmpty()) {
            url = DEFAULT_WS_URL;
        }
        url = url.trim();

        if (ACTION_CONNECT.equals(action)) {
            startAsForeground("Connecting to " + url);
            connect(url);
            return START_STICKY;
        }

        if (ACTION_SELECT.equals(action)) {
            String messageId = intent.getStringExtra(EXTRA_MESSAGE_ID);
            startAsForeground("Selecting message");
            connect(url);
            sendSelection(messageId);
            return START_STICKY;
        }

        stopSelf(startId);
        return START_NOT_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        stopWebSocket();
        if (client != null) {
            client.dispatcher().executorService().shutdown();
        }
        super.onDestroy();
    }

    public static String getLastUrl(Context context) {
        String url = context.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_LAST_URL, DEFAULT_WS_URL);
        if (url == null || url.trim().isEmpty()) {
            return DEFAULT_WS_URL;
        }
        return url.trim();
    }

    public static void setLastUrl(Context context, String url) {
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_LAST_URL, url).apply();
    }

    public static String readMessagesJson(Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_MESSAGES, "[]");
    }

    public static String readSelectedMessageId(Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_SELECTED_ID, "");
    }

    public static void setSelectedMessageId(Context context, String messageId) {
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_SELECTED_ID, messageId == null ? "" : messageId).apply();
    }

    private static JSONArray readMessages(Context context) {
        try {
            return new JSONArray(readMessagesJson(context));
        } catch (JSONException ignored) {
            return new JSONArray();
        }
    }

    private void connect(String url) {
        setLastUrl(this, url);
        if (connected && webSocket != null && url.equals(currentUrl)) {
            return;
        }

        connected = false;
        currentUrl = url;
        if (webSocket != null) {
            webSocket.cancel();
        }

        Request request = new Request.Builder().url(url).build();
        webSocket = client.newWebSocket(
            request,
            new WebSocketListener() {
                @Override
                public void onOpen(WebSocket socket, Response response) {
                    connected = true;
                    updateServiceNotification("Connected to " + currentUrl);
                    sendHello();
                    flushPendingSelection();
                }

                @Override
                public void onMessage(WebSocket socket, String text) {
                    handleIncomingPayload(text);
                }

                @Override
                public void onMessage(WebSocket socket, ByteString bytes) {
                    handleIncomingPayload(bytes.utf8());
                }

                @Override
                public void onFailure(WebSocket socket, Throwable t, Response response) {
                    connected = false;
                    updateServiceNotification("WebSocket failed: " + t.getMessage());
                }

                @Override
                public void onClosed(WebSocket socket, int code, String reason) {
                    connected = false;
                    updateServiceNotification("WebSocket closed");
                }
            }
        );
    }

    private void stopWebSocket() {
        connected = false;
        currentUrl = "";
        pendingSelectionId = null;
        if (webSocket != null) {
            webSocket.close(1000, "service stopped");
            webSocket = null;
        }
    }

    private void sendHello() {
        try {
            JSONObject payload = new JSONObject();
            payload.put("type", "hello");
            payload.put("role", "android");
            webSocket.send(payload.toString());
        } catch (JSONException ignored) {
        }
    }

    private void sendSelection(String messageId) {
        if (messageId == null || messageId.trim().isEmpty()) {
            return;
        }
        setSelectedMessageId(this, messageId);

        if (!connected || webSocket == null) {
            pendingSelectionId = messageId;
            return;
        }

        try {
            JSONObject payload = new JSONObject();
            payload.put("type", "select");
            payload.put("messageId", messageId);
            webSocket.send(payload.toString());
        } catch (JSONException ignored) {
        }
    }

    private void flushPendingSelection() {
        if (pendingSelectionId == null || pendingSelectionId.isEmpty()) {
            return;
        }
        String messageId = pendingSelectionId;
        pendingSelectionId = null;
        sendSelection(messageId);
    }

    private void handleIncomingPayload(String payload) {
        try {
            JSONObject json = new JSONObject(payload);
            String type = json.optString("type");
            if ("snapshot".equals(type)) {
                JSONArray messages = json.optJSONArray("messages");
                if (messages != null) {
                    saveSnapshot(messages);
                    broadcastMessageUpdate(null);
                }
                return;
            }

            if ("message".equals(type)) {
                JSONObject message = json.optJSONObject("message");
                if (message != null) {
                    saveMessage(message);
                    String id = message.optString("id", "");
                    String text = message.optString("text", "");
                    broadcastMessageUpdate(id);
                    showMessageNotification(id, text);
                }
            }
        } catch (JSONException ignored) {
        }
    }

    private void saveSnapshot(JSONArray snapshot) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_MESSAGES, snapshot.toString()).apply();
    }

    private void saveMessage(JSONObject message) {
        JSONArray messages = readMessages(this);
        String id = message.optString("id", "");
        for (int i = 0; i < messages.length(); i++) {
            if (id.equals(messages.optJSONObject(i).optString("id", ""))) {
                return;
            }
        }

        messages.put(message);
        while (messages.length() > 100) {
            JSONArray trimmed = new JSONArray();
            for (int i = 1; i < messages.length(); i++) {
                trimmed.put(messages.optJSONObject(i));
            }
            messages = trimmed;
        }

        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_MESSAGES, messages.toString()).apply();
    }

    private void broadcastMessageUpdate(@Nullable String id) {
        Intent intent = new Intent(ACTION_MESSAGE_RECEIVED);
        if (id != null) {
            intent.putExtra(EXTRA_MESSAGE_ID, id);
        }
        intent.setPackage(getPackageName());
        sendBroadcast(intent);
    }

    private void startAsForeground(String status) {
        int foregroundType = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            foregroundType = ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING;
        }

        ServiceCompat.startForeground(this, SERVICE_NOTIFICATION_ID, buildServiceNotification(status), foregroundType);
    }

    private void updateServiceNotification(String status) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.notify(SERVICE_NOTIFICATION_ID, buildServiceNotification(status));
    }

    private Notification buildServiceNotification(String status) {
        return new NotificationCompat.Builder(this, SERVICE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Message service")
            .setContentText(status)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(buildOpenAppIntent(null))
            .build();
    }

    private boolean showMessageNotification(String id, String text) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }

        PendingIntent openIntent = buildOpenAppIntent(id);
        Notification notification = new NotificationCompat.Builder(this, MESSAGE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("New message")
            .setContentText(text)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setOnlyAlertOnce(false)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setTicker(text)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setVibrate(new long[] { 0, 180, 80, 180 })
            .setContentIntent(openIntent)
            .build();

        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.notify(MESSAGE_NOTIFICATION_ID, notification);
        return true;
    }

    private PendingIntent buildOpenAppIntent(@Nullable String id) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (id != null) {
            intent.putExtra(EXTRA_MESSAGE_ID, id);
        }

        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

        int requestCode = id == null ? 0 : id.hashCode();
        return PendingIntent.getActivity(this, requestCode, intent, flags);
    }

    private void createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }

        NotificationChannel serviceChannel = new NotificationChannel(
            SERVICE_CHANNEL_ID,
            "Message service",
            NotificationManager.IMPORTANCE_LOW
        );
        serviceChannel.setDescription("Shows WebSocket foreground service status");

        NotificationChannel messageChannel = new NotificationChannel(
            MESSAGE_CHANNEL_ID,
            "Messages",
            NotificationManager.IMPORTANCE_HIGH
        );
        messageChannel.setDescription("Shows a notification for each incoming message");
        messageChannel.enableVibration(true);
        messageChannel.enableLights(true);
        messageChannel.setVibrationPattern(new long[] { 0, 180, 80, 180 });
        messageChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);

        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.deleteNotificationChannel("urgent_messages_v3");
        manager.createNotificationChannel(serviceChannel);
        manager.createNotificationChannel(messageChannel);
    }
}
