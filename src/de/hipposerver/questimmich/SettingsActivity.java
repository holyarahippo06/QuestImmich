package de.hipposerver.questimmich;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;

public class SettingsActivity extends Activity {
    private EditText extUrlInput;
    private EditText lanIpInput;
    private EditText apiKeyInput;
    private EditText albumInput;
    private TextView statusText;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        boolean worldReadableOk = true;
        try {
            prefs = getSharedPreferences(ImmichClient.PREF_FILE, 1); // Context.MODE_WORLD_READABLE
        } catch (SecurityException e) {
            worldReadableOk = false;
            prefs = getSharedPreferences(ImmichClient.PREF_FILE, MODE_PRIVATE);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#14161B"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 40, 48, 40);
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Quest Immich");
        title.setTextSize(26);
        title.setTextColor(Color.WHITE);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Native MetaCam -> Immich Sync");
        sub.setTextSize(14);
        sub.setTextColor(Color.parseColor("#9AA4B2"));
        sub.setPadding(0, 4, 0, 28);
        root.addView(sub);

        extUrlInput = addField(root, "External Immich URL", "https://immich.example.com",
            prefs.getString(ImmichClient.KEY_EXTERNAL_URL, ""), false);
        lanIpInput = addField(root, "Local LAN IP (optional, bypasses hairpin/split-DNS)", "192.168.1.100",
            prefs.getString(ImmichClient.KEY_LAN_IP, ""), false);
        apiKeyInput = addField(root, "Immich API Key", "Scopes: asset.upload, album.read, album.create, albumAsset.create",
            prefs.getString(ImmichClient.KEY_API_KEY, ""), true);
        albumInput = addField(root, "Target Album Name (blank = no album)", "Quest",
            prefs.getString(ImmichClient.KEY_ALBUM_NAME, "Quest"), false);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, 16, 0, 20);
        root.addView(btnRow);

        Button saveBtn = new Button(this);
        saveBtn.setText("Save Settings");
        btnRow.addView(saveBtn);

        View spacer = new View(this);
        btnRow.addView(spacer, new LinearLayout.LayoutParams(24, 1));

        Button testBtn = new Button(this);
        testBtn.setText("Test Connection");
        btnRow.addView(testBtn);

        statusText = new TextView(this);
        statusText.setTextSize(14);
        statusText.setTextColor(worldReadableOk ? Color.parseColor("#A5F3FC") : Color.parseColor("#FCA5A5"));
        statusText.setText(worldReadableOk
            ? "Module prefs active! Configure and tap Save."
            : "Enable 'Quest Immich' in Vector Manager first so MetaCam can read saved settings.");
        root.addView(statusText);

        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    ImmichClient.Config cfg = new ImmichClient.Config(
                        extUrlInput.getText().toString(),
                        lanIpInput.getText().toString(),
                        apiKeyInput.getText().toString(),
                        albumInput.getText().toString()
                    );
                    prefs.edit()
                        .putString(ImmichClient.KEY_EXTERNAL_URL, cfg.externalUrl)
                        .putString(ImmichClient.KEY_LAN_IP, lanIpInput.getText().toString().trim())
                        .putString(ImmichClient.KEY_API_KEY, cfg.apiKey)
                        .putString(ImmichClient.KEY_ALBUM_NAME, cfg.albumName)
                        .commit();
                    statusText.setTextColor(Color.parseColor("#86EFAC"));
                    statusText.setText("Saved! Your next VR screenshot/video will use these settings.");
                } catch (Exception e) {
                    statusText.setTextColor(Color.parseColor("#FCA5A5"));
                    statusText.setText("Error: " + e.getMessage());
                }
            }
        });

        testBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String ext = extUrlInput.getText().toString();
                final String lan = lanIpInput.getText().toString();
                final String key = apiKeyInput.getText().toString();
                final String alb = albumInput.getText().toString();
                statusText.setTextColor(Color.parseColor("#FDE68A"));
                statusText.setText("Testing connection...");

                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            ImmichClient.Config cfg = new ImmichClient.Config(ext, lan, key, alb);
                            if (cfg.externalUrl.isEmpty() || cfg.apiKey.isEmpty()) {
                                throw new IllegalArgumentException("External URL and API Key are required.");
                            }
                            boolean useLan = ImmichClient.isLanDirectReachable(cfg);
                            ImmichClient.HttpResponse me = ImmichClient.jsonRequest(cfg, useLan, "GET", "/api/users/me", null);
                            if (me.code < 200 || me.code >= 300) {
                                throw new RuntimeException("HTTP " + me.code + ": " + me.body);
                            }
                            String email = new JSONObject(me.body).optString("email", "authenticated");
                            String albumMsg = "";
                            if (!cfg.albumName.isEmpty()) {
                                String albumId = ImmichClient.findOrCreateAlbum(cfg, useLan, cfg.albumName);
                                albumMsg = "\nAlbum '" + cfg.albumName + "' ready (" + albumId.substring(0, 8) + "...)";
                            }
                            final String ok = "Connected via " + (useLan ? "LAN (" + cfg.lanHost + ")" : "External")
                                + " as " + email + "!" + albumMsg;
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    statusText.setTextColor(Color.parseColor("#86EFAC"));
                                    statusText.setText(ok);
                                }
                            });
                        } catch (final Throwable t) {
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    statusText.setTextColor(Color.parseColor("#FCA5A5"));
                                    statusText.setText("Error: " + t.getMessage());
                                }
                            });
                        }
                    }
                }).start();
            }
        });

        setContentView(scroll);
    }

    private EditText addField(LinearLayout parent, String label, String hint, String value, boolean secret) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(14);
        tv.setTextColor(Color.parseColor("#E2E8F0"));
        tv.setPadding(0, 12, 0, 6);
        parent.addView(tv);

        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(value);
        et.setSingleLine(true);
        et.setTextColor(Color.WHITE);
        et.setHintTextColor(Color.parseColor("#64748B"));
        et.setBackgroundColor(Color.parseColor("#232732"));
        et.setPadding(24, 18, 24, 18);
        if (secret) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        parent.addView(et);
        return et;
    }
}
