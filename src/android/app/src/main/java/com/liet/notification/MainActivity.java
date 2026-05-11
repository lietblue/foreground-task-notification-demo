package com.liet.notification;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends AppCompatActivity {
    private EditText urlInput;
    private TextView stateView;
    private LinearLayout listContainer;
    private ScrollView listScroll;
    private final Map<String, View> rowViews = new HashMap<>();
    private String selectedMessageId;

    private final BroadcastReceiver messageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            renderMessages();
        }
    };

    private final ActivityResultLauncher<String> notificationPermissionLauncher = registerForActivityResult(
        new ActivityResultContracts.RequestPermission(),
        granted -> {
            if (granted) {
                connectService();
            } else {
                setState("Notification permission denied. Messages still sync in app.");
                connectService();
            }
        }
    );

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        selectedMessageId = readSelectedMessageId(getIntent());
        setContentView(createContentView());
        renderMessages();
        if (selectedMessageId != null && !selectedMessageId.isEmpty()) {
            notifySelectedMessage(selectedMessageId);
        }
        requestNotificationsThenConnect();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        selectedMessageId = readSelectedMessageId(intent);
        renderMessages();
        if (selectedMessageId != null) {
            setState("Selected message from notification");
            notifySelectedMessage(selectedMessageId);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(WsForegroundService.ACTION_MESSAGE_RECEIVED);
        ContextCompat.registerReceiver(this, messageReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
        renderMessages();
    }

    @Override
    protected void onPause() {
        unregisterReceiver(messageReceiver);
        super.onPause();
    }

    private View createContentView() {
        int side = dp(16);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(side, dp(16), side, dp(16));
        root.setBackgroundColor(0xfff4f6f8);

        TextView title = new TextView(this);
        title.setText(R.string.messages_title);
        title.setTextColor(0xff1b1f24);
        title.setTextSize(26);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        urlInput = new EditText(this);
        urlInput.setSingleLine(true);
        urlInput.setText(WsForegroundService.getLastUrl(this));
        urlInput.setHint(WsForegroundService.DEFAULT_WS_URL);
        urlInput.setTextSize(14);
        styleInput(urlInput);
        LinearLayout.LayoutParams urlParams = new LinearLayout.LayoutParams(-1, dp(48));
        urlParams.setMargins(0, dp(14), 0, 0);
        root.addView(urlInput, urlParams);

        LinearLayout serviceRow = new LinearLayout(this);
        serviceRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams serviceRowParams = new LinearLayout.LayoutParams(-1, dp(44));
        serviceRowParams.setMargins(0, dp(10), 0, 0);
        root.addView(serviceRow, serviceRowParams);

        Button connectButton = new Button(this);
        connectButton.setText(R.string.start_service);
        connectButton.setAllCaps(false);
        connectButton.setOnClickListener(view -> connectService());
        serviceRow.addView(connectButton, new LinearLayout.LayoutParams(0, -1, 1));

        Button stopButton = new Button(this);
        stopButton.setText(R.string.stop_service);
        stopButton.setAllCaps(false);
        stopButton.setOnClickListener(view -> stopService());
        LinearLayout.LayoutParams stopParams = new LinearLayout.LayoutParams(0, -1, 1);
        stopParams.setMargins(dp(8), 0, 0, 0);
        serviceRow.addView(stopButton, stopParams);

        Button settingsButton = new Button(this);
        settingsButton.setText(R.string.notification_settings);
        settingsButton.setAllCaps(false);
        settingsButton.setOnClickListener(view -> openNotificationSettings());
        LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(-1, dp(44));
        settingsParams.setMargins(0, dp(8), 0, 0);
        root.addView(settingsButton, settingsParams);

        stateView = new TextView(this);
        stateView.setTextColor(0xff1b1f24);
        stateView.setTextSize(14);
        stateView.setText(R.string.ready);
        LinearLayout.LayoutParams stateParams = new LinearLayout.LayoutParams(-1, -2);
        stateParams.setMargins(0, dp(12), 0, dp(8));
        root.addView(stateView, stateParams);

        listScroll = new ScrollView(this);
        listScroll.setFillViewport(false);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listScroll.addView(listContainer, new ScrollView.LayoutParams(-1, -2));
        root.addView(listScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        return root;
    }

    private void requestNotificationsThenConnect() {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            setState("Requesting notification permission");
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            return;
        }

        connectService();
    }

    private void connectService() {
        String url = urlInput.getText().toString().trim();
        if (url.isEmpty()) {
            url = WsForegroundService.DEFAULT_WS_URL;
            urlInput.setText(url);
        }
        WsForegroundService.setLastUrl(this, url);

        Intent intent = new Intent(this, WsForegroundService.class);
        intent.setAction(WsForegroundService.ACTION_CONNECT);
        intent.putExtra(WsForegroundService.EXTRA_URL, url);
        ContextCompat.startForegroundService(this, intent);
        setState("Service started: " + url);
    }

    private void stopService() {
        Intent intent = new Intent(this, WsForegroundService.class);
        intent.setAction(WsForegroundService.ACTION_STOP);
        startService(intent);
        setState("Service stopped");
    }

    private void openNotificationSettings() {
        Intent intent;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            intent.putExtra(Settings.EXTRA_CHANNEL_ID, WsForegroundService.MESSAGE_CHANNEL_ID);
        } else {
            intent = buildAppDetailsSettingsIntent();
        }

        try {
            startActivity(intent);
        } catch (Exception ignored) {
            startActivity(buildAppDetailsSettingsIntent());
        }
    }

    private Intent buildAppDetailsSettingsIntent() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + getPackageName()));
        return intent;
    }

    private void notifySelectedMessage(String messageId) {
        String url = urlInput.getText().toString().trim();
        if (url.isEmpty()) {
            url = WsForegroundService.DEFAULT_WS_URL;
            urlInput.setText(url);
        }
        WsForegroundService.setLastUrl(this, url);
        WsForegroundService.setSelectedMessageId(this, messageId);

        Intent intent = new Intent(this, WsForegroundService.class);
        intent.setAction(WsForegroundService.ACTION_SELECT);
        intent.putExtra(WsForegroundService.EXTRA_URL, url);
        intent.putExtra(WsForegroundService.EXTRA_MESSAGE_ID, messageId);
        ContextCompat.startForegroundService(this, intent);
        setState("Selected message reported to web");
    }

    private void renderMessages() {
        if (listContainer == null) {
            return;
        }

        listContainer.removeAllViews();
        rowViews.clear();
        JSONArray messages;
        try {
            messages = new JSONArray(WsForegroundService.readMessagesJson(this));
        } catch (Exception ignored) {
            messages = new JSONArray();
        }

        if (messages.length() == 0) {
            TextView empty = new TextView(this);
            empty.setText(R.string.no_messages);
            empty.setTextColor(0xff57606a);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(32), 0, 0);
            listContainer.addView(empty, new LinearLayout.LayoutParams(-1, -2));
            return;
        }

        for (int i = messages.length() - 1; i >= 0; i--) {
            JSONObject message = messages.optJSONObject(i);
            if (message == null) {
                continue;
            }
            View row = createMessageRow(message);
            listContainer.addView(row);
            String id = message.optString("id", "");
            rowViews.put(id, row);
        }

        highlightSelectedMessage();
    }

    private View createMessageRow(JSONObject message) {
        String id = message.optString("id", "");
        String text = message.optString("text", "");
        String createdAt = formatCreatedAt(message.optString("createdAt", ""));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setBackgroundColor(id.equals(selectedMessageId) ? 0xffdbeafe : 0xffffffff);
        row.setOnClickListener(view -> {
            selectedMessageId = id;
            highlightSelectedMessage();
            notifySelectedMessage(id);
        });

        TextView body = new TextView(this);
        body.setText(text);
        body.setTextColor(0xff1b1f24);
        body.setTextSize(16);
        row.addView(body, new LinearLayout.LayoutParams(-1, -2));

        TextView meta = new TextView(this);
        meta.setText(getString(R.string.message_meta, createdAt, id));
        meta.setTextColor(0xff6b7280);
        meta.setTextSize(12);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
        metaParams.setMargins(0, dp(4), 0, 0);
        row.addView(meta, metaParams);

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.setMargins(0, 0, 0, dp(8));
        row.setLayoutParams(rowParams);
        return row;
    }

    private void highlightSelectedMessage() {
        for (Map.Entry<String, View> entry : rowViews.entrySet()) {
            boolean selected = entry.getKey().equals(selectedMessageId);
            entry.getValue().setBackgroundColor(selected ? 0xffdbeafe : 0xffffffff);
        }

        View selected = rowViews.get(selectedMessageId);
        if (selected != null) {
            selected.post(() -> listScroll.smoothScrollTo(0, selected.getTop()));
        }
    }

    private String formatCreatedAt(String value) {
        try {
            Date date = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).parse(value);
            return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(date);
        } catch (ParseException ignored) {
            return value;
        }
    }

    private String readSelectedMessageId(Intent intent) {
        String fromIntent = intent == null ? null : intent.getStringExtra(WsForegroundService.EXTRA_MESSAGE_ID);
        if (fromIntent != null && !fromIntent.isEmpty()) {
            return fromIntent;
        }
        String stored = WsForegroundService.readSelectedMessageId(this);
        return stored == null || stored.isEmpty() ? null : stored;
    }

    private void setState(String state) {
        stateView.setText(getString(R.string.status_format, state));
    }

    private void styleInput(EditText input) {
        input.setTextColor(0xff1b1f24);
        input.setHintTextColor(0xff7b8794);
        input.setBackgroundColor(0xffffffff);
        input.setPadding(dp(10), 0, dp(10), 0);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
